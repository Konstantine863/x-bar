package com.xrayclient.app.tv

import android.content.Context
import com.xrayclient.app.core.AwgConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.BufferedReader
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.Inet4Address
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketTimeoutException
import java.net.URI
import java.security.SecureRandom
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

/**
 * QR-передача подписки с телефона на TV по локальной сети.
 *
 * TV-сторона: генерирует QR с IP, портом и одноразовым токеном (15 минут),
 * принимает подписку по TCP и валидирует токен.
 *
 * Телефонная сторона: сканирует QR и отправляет подписку на TV по TCP
 * или создаёт JSON-файл только со ссылкой подписки.
 */
object TvSubscriptionShare {

    private const val TAG = "TvSubscriptionShare"
    private const val TOKEN_VALIDITY_MINUTES = 15L
    private const val CONNECTION_TIMEOUT_MS = 5000L
    private const val MAX_WIRE_BYTES = 64 * 1024
    private const val MAX_SUBSCRIPTION_CHARS = 48 * 1024
    private const val RESPONSE_OK = "{\"status\":\"ok\"}\n"
    private const val RESPONSE_ERROR = "{\"status\":\"error\"}\n"

    /** Итог отправки подписки на TV. */
    enum class TransferResult { SUCCESS, UNREACHABLE, REJECTED, ERROR }

    private val json = Json { ignoreUnknownKeys = false }
    private val secureRandom = SecureRandom()
    /** Один TCP-приёмник на QR: повторный запуск не должен занять уже используемый порт. */
    private val receiverMutex = Mutex()
    private var deliveredPayload: QrPayload? = null

    /**
     * Данные для QR-кода: IP-адрес TV, порт, токен.
     */
    @Serializable
    data class QrPayload(
        val ip: String,
        val port: Int,
        val token: String,
        val timestamp: Long
    ) {
        fun isExpired(): Boolean {
            val elapsed = System.currentTimeMillis() - timestamp
            return elapsed > TimeUnit.MINUTES.toMillis(TOKEN_VALIDITY_MINUTES)
        }
    }

    /**
     * JSON для передачи подписки: ссылка подписки (URL) и токен QR-кода.
     */
    @Serializable
    data class SubscriptionPayload(
        val subscriptionUrl: String,
        val token: String = ""
    )

    private enum class ShareKind { HTTP_SUBSCRIPTION, AMNEZIA_KEY, AWG_CONFIG }

    private fun classifySubscription(value: String): ShareKind? {
        if (value.isBlank() || value.length > MAX_SUBSCRIPTION_CHARS || value != value.trim()) return null
        if (value.any { it.isISOControl() && it != '\n' && it != '\r' && it != '\t' }) return null
        val singleLine = !value.contains('\n') && !value.contains('\r')
        if (singleLine && (value.startsWith("https://", true) || value.startsWith("http://", true))) {
            if (value.any { it.isWhitespace() }) return null
            val uri = runCatching { URI(value) }.getOrNull() ?: return null
            val scheme = uri.scheme?.lowercase()
            if ((scheme != "http" && scheme != "https") || uri.isOpaque || uri.host.isNullOrBlank()) return null
            return ShareKind.HTTP_SUBSCRIPTION
        }
        if (singleLine && value.startsWith("vpn://")) {
            if (!value.removePrefix("vpn://").matches(Regex("[A-Za-z0-9+/_=-]+"))) return null
            return if (AwgConfig.parse(value) != null) ShareKind.AMNEZIA_KEY else null
        }
        return if (isValidAwgConfigText(value)) ShareKind.AWG_CONFIG else null
    }

    /**
     * Пропускает только настоящую ссылку подписки, ключ AmneziaVPN или текст WireGuard/AmneziaWG
     * без посторонних строк и неизвестных серверу полей.
     */
    internal fun isShareableSubscription(value: String): Boolean =
        runCatching { classifySubscription(value) != null }.getOrDefault(false)

    private fun isValidAwgConfigText(value: String): Boolean {
        val normalized = value.replace("\r\n", "\n").replace('\r', '\n').trim()
        if (!normalized.startsWith("[Interface]", ignoreCase = true)) return false
        val blocks = Regex("\\n[ \\t]*\\n(?=\\[Interface\\])", RegexOption.IGNORE_CASE)
            .split(normalized).filter { it.isNotBlank() }
        if (blocks.isEmpty() || blocks.size > 32) return false
        return blocks.all { block ->
            val cfg = block.trim()
            if (AwgConfig.parse(cfg) == null) return@all false
            var section = ""
            var interfaceCount = 0
            var peerCount = 0
            for (rawLine in cfg.lines()) {
                val line = rawLine.trim()
                if (line.isEmpty() || line.startsWith("#") || line.startsWith(";")) continue
                if (line.startsWith("[")) {
                    when (line.trim('[', ']').trim().lowercase()) {
                        "interface" -> { section = "interface"; interfaceCount++ }
                        "peer" -> { section = "peer"; peerCount++ }
                        else -> return@all false
                    }
                    continue
                }
                val separator = line.indexOf('=')
                if (separator <= 0 || section.isEmpty()) return@all false
                val key = line.substring(0, separator).trim().lowercase().replace("_", "").replace("-", "")
                val allowed = when (section) {
                    "interface" -> key in AWG_INTERFACE_KEYS
                    "peer" -> key in AWG_PEER_KEYS
                    else -> false
                }
                if (!allowed || line.substring(separator + 1).isBlank()) return@all false
            }
            interfaceCount == 1 && peerCount == 1
        }
    }

    private val AWG_INTERFACE_KEYS = setOf(
        "privatekey", "address", "dns", "mtu", "jc", "jmin", "jmax", "s1", "s2", "s3", "s4",
        "h1", "h2", "h3", "h4", "i1", "i2", "i3", "i4", "i5", "headerprotectionkey",
        "rekeyaftertime", "rekeytimeout", "rejectaftertime", "keepalivetimeout", "maxhandshakeattempts",
        "contentpaddingaddition", "randomtrailers", "disablecookies"
    )
    private val AWG_PEER_KEYS = setOf("publickey", "presharedkey", "allowedips", "endpoint", "persistentkeepalive")

    /**
     * Генерирует QR-код для TV.
     * Возвращает null если не удалось получить IP-адрес.
     */
    suspend fun generateQrPayload(): QrPayload? = withContext(Dispatchers.IO) {
        try {
            val ip = resolveLocalIp()
            if (ip.isNullOrEmpty()) {
                android.util.Log.w(TAG, "Не удалось получить IP-адрес TV")
                return@withContext null
            }

            val port = 49152 + secureRandom.nextInt(65535 - 49152)
            val token = generateToken()

            android.util.Log.d(TAG, "QR-код сгенерирован: IP=$ip, порт=$port")

            QrPayload(
                ip = ip,
                port = port,
                token = token,
                timestamp = System.currentTimeMillis()
            )
        } catch (e: Exception) {
            android.util.Log.e(TAG, "Ошибка генерации QR-кода", e)
            null
        }
    }

    /**
     * Локальный IPv4-адрес активного интерфейса (Wi-Fi, Ethernet) без запроса прав.
     * Предпочитает приватные адреса, чтобы не выбрать сотовый интерфейс.
     */
    private fun resolveLocalIp(): String? {
        return try {
            val interfaces = NetworkInterface.getNetworkInterfaces() ?: return null
            val candidates = interfaces.toList()
                .filter { it.isUp && !it.isLoopback }
                .flatMap { it.inetAddresses.toList() }
                .filterIsInstance<Inet4Address>()
                .filter { !it.isLoopbackAddress }
            (candidates.firstOrNull { it.isSiteLocalAddress } ?: candidates.firstOrNull())?.hostAddress
        } catch (e: Exception) {
            android.util.Log.w(TAG, "Не удалось определить локальный IP", e)
            null
        }
    }

    /**
     * Генерирует токен для аутентификации.
     */
    private fun generateToken(): String {
        val bytes = ByteArray(32)
        secureRandom.nextBytes(bytes)
        return bytes.joinToString("") { "%02x".format(it) }
    }


    /**
     * Запускает TCP-сервер и принимает подписку от телефона.
     * Сервер работает до истечения срока действия токена QR-кода.
     */
    suspend fun startServerAndReceiveSubscription(
        payload: QrPayload,
        onSubscriptionReceived: (String) -> Unit,
        onError: (String) -> Unit
    ) {
        // Повторный вызов для уже обслуженного QR просто ждёт завершения владельца.
        receiverMutex.withLock {
            if (deliveredPayload == payload) return@withLock
            receiveSubscription(payload, onSubscriptionReceived, onError)
        }
    }

    private suspend fun receiveSubscription(
        payload: QrPayload,
        onSubscriptionReceived: (String) -> Unit,
        onError: (String) -> Unit
    ) = withContext(Dispatchers.IO) {
        var serverSocket: ServerSocket? = null
        try {
            android.util.Log.d(TAG, "Запуск TCP-сервера на порту ${payload.port}")
            serverSocket = ServerSocket(payload.port)
            serverSocket.reuseAddress = true

            while (!payload.isExpired()) {
                ensureActive()
                serverSocket.soTimeout = 1000
                val socket = try {
                    serverSocket.accept()
                } catch (e: SocketTimeoutException) {
                    ensureActive()
                    continue
                }
                android.util.Log.d(TAG, "Подключение от ${socket.inetAddress.hostAddress}")

                socket.use { client ->
                    val writer = OutputStreamWriter(client.getOutputStream(), Charsets.UTF_8)
                    val jsonLine = runCatching { readRequestLine(client) }.getOrNull()
                    val received = if (jsonLine == null) null else try {
                        json.decodeFromString<SubscriptionPayload>(jsonLine)
                    } catch (e: Exception) {
                        null
                    }
                    if (received == null || !tokenMatches(payload.token, received.token) ||
                        payload.isExpired() || !isShareableSubscription(received.subscriptionUrl)) {
                        runCatching { writer.write(RESPONSE_ERROR); writer.flush() }
                        android.util.Log.w(TAG, "Отклонены данные: неверный токен или формат подписки")
                        return@use
                    }
                    if (!runCatching { writer.write(RESPONSE_OK); writer.flush() }.isSuccess) return@use
                    android.util.Log.d(TAG, "Подписка принята по QR")
                    onSubscriptionReceived(received.subscriptionUrl)
                    deliveredPayload = payload
                    return@withContext
                }
            }
            ensureActive()
            onError("Срок действия кода истёк")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            android.util.Log.e(TAG, "Ошибка сервера", e)
            onError("Ошибка сервера: ${e.message}")
        } finally {
            runCatching { serverSocket?.close() }
        }
    }

    /** Читает один JSON-пакет с жёстким лимитом размера и общим дедлайном на весь запрос. */
    private fun readRequestLine(socket: Socket): String? {
        val input: InputStream = socket.getInputStream()
        val buffer = ByteArrayOutputStream()
        val deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(CONNECTION_TIMEOUT_MS)
        while (true) {
            val remaining = deadline - System.nanoTime()
            if (remaining <= 0) return null
            socket.soTimeout = ((remaining + 999_999L) / 1_000_000L).toInt().coerceAtLeast(1)
            val next = input.read()
            if (next == -1) return null
            if (next == '\n'.code) return String(buffer.toByteArray(), Charsets.UTF_8).removeSuffix("\r")
            if (buffer.size() >= MAX_WIRE_BYTES) return null
            buffer.write(next)
        }
    }

    private fun tokenMatches(expected: String, received: String): Boolean =
        MessageDigest.isEqual(expected.toByteArray(Charsets.UTF_8), received.toByteArray(Charsets.UTF_8))

    /**
     * Отправляет подписку на TV по TCP.
     */
    suspend fun sendSubscriptionToTv(
        ip: String,
        port: Int,
        subscriptionUrl: String,
        token: String
    ): TransferResult = withContext(Dispatchers.IO) {
        var socket: Socket? = null
        try {
            android.util.Log.d(TAG, "Отправка подписки на $ip:$port")
            val client = Socket()
            socket = client
            client.tcpNoDelay = true
            try {
                client.connect(InetSocketAddress(ip, port), CONNECTION_TIMEOUT_MS.toInt())
            } catch (e: Exception) {
                android.util.Log.w(TAG, "TV недостижим: $ip:$port", e)
                return@withContext TransferResult.UNREACHABLE
            }
            client.soTimeout = CONNECTION_TIMEOUT_MS.toInt()

            val writer = OutputStreamWriter(client.getOutputStream())
            val reader = BufferedReader(InputStreamReader(client.getInputStream()))
            val jsonLine = json.encodeToString(SubscriptionPayload(subscriptionUrl, token))
            writer.write(jsonLine + "\n")
            writer.flush()

            val response = reader.readLine()
            android.util.Log.d(TAG, "Ответ от TV: $response")
            val status = runCatching {
                json.decodeFromString<Map<String, String>>(response ?: "{}")["status"]
            }.getOrNull()
            when (status) {
                "ok" -> TransferResult.SUCCESS
                "error" -> TransferResult.REJECTED
                else -> TransferResult.ERROR
            }
        } catch (e: Exception) {
            android.util.Log.e(TAG, "Ошибка отправки подписки", e)
            TransferResult.ERROR
        } finally {
            runCatching { socket?.close() }
        }
    }

    /**
     * Создаёт JSON-файл со ссылкой подписки в cache/share для отправки через системное меню.
     */
    fun createSubscriptionJsonFile(context: Context, subscriptionUrl: String): File {
        val dir = File(context.cacheDir, "share").apply { mkdirs() }
        val file = File(dir, "xbar-subscription.json")
        file.writeText(generateSubscriptionJson(subscriptionUrl))
        return file
    }

    /**
     * Генерирует JSON со ссылкой подписки (только URL, без конфига подключений).
     */
    fun generateSubscriptionJson(subscriptionUrl: String): String {
        val payload = SubscriptionPayload(subscriptionUrl)
        return json.encodeToString(payload)
    }

    /**
     * Извлекает QR-код из строки (формат: xbar-share://IP:PORT?token=TOKEN&ts=TIMESTAMP).
     */
    fun parseQrString(qrString: String): QrPayload? {
        return try {
            val uri = java.net.URI(qrString)

            if (uri.scheme != "xbar-share") {
                android.util.Log.w(TAG, "Неверная схема QR-кода: ${uri.scheme}")
                return null
            }

            val ip = uri.host ?: return null
            val port = uri.port.takeIf { it > 0 } ?: return null
            val params = (uri.rawQuery ?: "")
                .split("&")
                .mapNotNull { part ->
                    val idx = part.indexOf('=')
                    if (idx <= 0) null
                    else java.net.URLDecoder.decode(part.substring(0, idx), "UTF-8") to
                        java.net.URLDecoder.decode(part.substring(idx + 1), "UTF-8")
                }
                .toMap()
            val token = params["token"]?.takeIf { it.isNotBlank() } ?: return null
            val timestamp = params["ts"]?.toLongOrNull() ?: System.currentTimeMillis()

            android.util.Log.d(TAG, "QR-код распознан: IP=$ip, порт=$port")

            QrPayload(
                ip = ip,
                port = port,
                token = token,
                timestamp = timestamp
            )
        } catch (e: Exception) {
            android.util.Log.e(TAG, "Ошибка парсинга QR-кода", e)
            null
        }
    }

    /**
     * Проверяет, истёк ли токен QR-кода.
     */
    fun isTokenExpired(payload: QrPayload): Boolean = payload.isExpired()
}
