package com.xrayclient.app.tv

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.Inet4Address
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketTimeoutException
import java.security.SecureRandom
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

    /** Итог отправки подписки на TV. */
    enum class TransferResult { SUCCESS, UNREACHABLE, REJECTED, ERROR }

    private val json = Json { ignoreUnknownKeys = true }
    private val secureRandom = SecureRandom()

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

            android.util.Log.d(TAG, "QR-код сгенерирован: IP=$ip, порт=$port, токен=${token.take(8)}...")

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
    ) = withContext(Dispatchers.IO) {
        var serverSocket: ServerSocket? = null
        try {
            android.util.Log.d(TAG, "Запуск TCP-сервера на порту ${payload.port}")
            serverSocket = ServerSocket(payload.port)
            serverSocket.reuseAddress = true

            while (!payload.isExpired()) {
                serverSocket.soTimeout = 1000
                val socket = try {
                    serverSocket.accept()
                } catch (e: SocketTimeoutException) {
                    continue
                }
                android.util.Log.d(TAG, "Подключение от ${socket.inetAddress.hostAddress}")

                socket.use { client ->
                    client.soTimeout = CONNECTION_TIMEOUT_MS.toInt()
                    val reader = BufferedReader(InputStreamReader(client.getInputStream()))
                    val writer = OutputStreamWriter(client.getOutputStream())
                    val jsonLine = try {
                        reader.readLine()
                    } catch (e: Exception) {
                        android.util.Log.w(TAG, "Не удалось прочитать данные от телефона", e)
                        return@use
                    }
                    if (jsonLine.isNullOrBlank()) return@use

                    try {
                        val received = json.decodeFromString<SubscriptionPayload>(jsonLine)
                        if (received.token != payload.token || payload.isExpired()) {
                        runCatching {
                            writer.write("{\"status\":\"error\"}\n")
                            writer.flush()
                        }
                        android.util.Log.w(TAG, "Отклонена подписка: неверный или истёкший токен")
                            return@use
                        }
                        if (received.subscriptionUrl.isBlank()) {
                        runCatching {
                            writer.write("{\"status\":\"error\"}\n")
                            writer.flush()
                        }
                        return@use
                    }
                    writer.write("{\"status\":\"ok\"}\n")
                    writer.flush()
                        android.util.Log.d(TAG, "Подписка получена: ${received.subscriptionUrl}")
                        onSubscriptionReceived(received.subscriptionUrl)
                        return@withContext
                    } catch (e: Exception) {
                        android.util.Log.e(TAG, "Ошибка валидации подписки", e)
                        runCatching {
                            writer.write("{\"status\":\"error\"}\n")
                            writer.flush()
                        }
                    }
                }
            }
            onError("Срок действия кода истёк")
        } catch (e: Exception) {
            android.util.Log.e(TAG, "Ошибка сервера", e)
            onError("Ошибка сервера: ${e.message}")
        } finally {
            runCatching { serverSocket?.close() }
        }
    }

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

            android.util.Log.d(TAG, "QR-код распознан: IP=$ip, порт=$port, токен=${token.take(8)}...")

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
