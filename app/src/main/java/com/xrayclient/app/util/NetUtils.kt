package com.xrayclient.app.util

import android.content.Context
import android.content.Intent
import androidx.core.net.toUri
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.Socket
import java.net.URL

private const val TAG = "Ping"
private const val DEFAULT_TIMEOUT_MS = 1500
private const val SOCKS_HOST = "127.0.0.1"
private const val SOCKS_PORT = 10808

/**
 * Проверка доступности узла: TCP-connect до address:port.
 * Для TLS/xhttp/grpc этого достаточно, чтобы отличить живой узел от мёртвого.
 */
object NetPing {

    /**
     * Латентность в миллисекундах или null, если соединение не установилось.
     * viaTunnel=true — connect идёт через SOCKS xray (127.0.0.1:socksPort), т.е. через активный туннель.
     * userAgent задан (настройка routing-ua) — сначала HTTP HEAD через прокси, при неудаче TCP-connect.
     */
    suspend fun tcpLatency(
        host: String,
        port: Int,
        timeoutMs: Int = DEFAULT_TIMEOUT_MS,
        viaTunnel: Boolean = false,
        socksPort: Int = SOCKS_PORT,
        userAgent: String? = null,
        testUrl: String? = null
    ): Long? =
        withContext(Dispatchers.IO) {
            if (viaTunnel && !testUrl.isNullOrBlank()) {
                // URL теста из настроек: HEAD через SOCKS, UA из настроек или xray по умолчанию.
                headUrlLatency(
                    testUrl,
                    timeoutMs,
                    socksPort,
                    userAgent?.takeIf { it.isNotBlank() } ?: "xray"
                )?.let { ms ->
                    AppLog.d(TAG, "HEAD $testUrl -> ${ms}мс (через туннель)")
                    return@withContext ms
                }
                AppLog.d(TAG, "HEAD $testUrl не ответил, откат на TCP connect")
            } else if (viaTunnel && !userAgent.isNullOrBlank()) {
                headLatency(host, port, timeoutMs, socksPort, userAgent)?.let { ms ->
                    AppLog.d(TAG, "HEAD $host:$port -> ${ms}мс (через туннель, UA=$userAgent)")
                    return@withContext ms
                }
                AppLog.d(TAG, "HEAD $host:$port не ответил, откат на TCP connect")
            }
            val started = System.currentTimeMillis()
            val proxy = if (viaTunnel) {
                Proxy(Proxy.Type.SOCKS, InetSocketAddress(SOCKS_HOST, socksPort))
            } else {
                Proxy.NO_PROXY
            }
            runCatching {
                Socket(proxy).use { socket ->
                    socket.connect(InetSocketAddress(host, port), timeoutMs)
                }
            }.fold(
                onSuccess = {
                    val ms = System.currentTimeMillis() - started
                    AppLog.d(TAG, "ping $host:$port -> ${ms}мс${if (viaTunnel) " (через туннель)" else " (напрямую)"}")
                    ms
                },
                onFailure = { e ->
                    AppLog.d(
                        TAG,
                        "ping $host:$port -> недоступен${if (viaTunnel) " (через туннель)" else ""} " +
                            "(${e.javaClass.simpleName}: ${e.message})"
                    )
                    null
                }
            )
        }

    /**
     * Полный HTTP GET/HEAD через SOCKS (socksPort != null) или напрямую/через активный VPN.
     * Возвращает время от начала запроса до получения ответа сайта (мс) или null при ошибке.
     * mode: "double" — два независимых замера и минимум; "keepalive" — второй запрос по
     * переиспользуемому соединению; иначе один запрос.
     */
    suspend fun httpProbe(
        url: String,
        method: String = "GET",
        socksPort: Int? = null,
        timeoutMs: Int = 5000,
        mode: String = "double",
        label: String = if (socksPort != null) "через SOCKS $socksPort" else "через VPN"
    ): Long? = httpProbeOn(Dispatchers.IO, url, method, socksPort, timeoutMs, mode, label)

    /** Запросы занимают потоки только на время блокирующего ввода-вывода; ожидание «double» поток не удерживает. */
    internal suspend fun httpProbeOn(
        dispatcher: CoroutineDispatcher,
        url: String,
        method: String,
        socksPort: Int?,
        timeoutMs: Int,
        mode: String,
        label: String,
    ): Long? {
        val m = if (method.equals("HEAD", ignoreCase = true)) "HEAD" else "GET"
        val ms = when (mode) {
            "keepalive" -> withContext(dispatcher) {
                val first = requestOnceBlocking(url, m, socksPort, timeoutMs, keepAlive = true)
                if (first == null) null
                else requestOnceBlocking(url, m, socksPort, timeoutMs, keepAlive = true) ?: first
            }
            "double" -> coroutineScope {
                listOf(
                    async { requestOnce(url, m, socksPort, timeoutMs, keepAlive = false, dispatcher = dispatcher) },
                    async { requestOnce(url, m, socksPort, timeoutMs, keepAlive = false, dispatcher = dispatcher) }
                ).awaitAll().filterNotNull().minOrNull()
            }
            else -> requestOnce(url, m, socksPort, timeoutMs, keepAlive = false, dispatcher = dispatcher)
        }
        if (ms != null) {
            AppLog.d(TAG, "$m $url -> ${ms}мс ($label)")
        } else {
            AppLog.d(TAG, "$m $url -> недоступен ($label)")
        }
        return ms
    }

    private suspend fun requestOnce(
        url: String,
        method: String,
        socksPort: Int?,
        timeoutMs: Int,
        keepAlive: Boolean,
        dispatcher: CoroutineDispatcher,
    ): Long? = withContext(dispatcher) {
        requestOnceBlocking(url, method, socksPort, timeoutMs, keepAlive)
    }

    private fun requestOnceBlocking(
        url: String,
        method: String,
        socksPort: Int?,
        timeoutMs: Int,
        keepAlive: Boolean
    ): Long? {
        var connection: HttpURLConnection? = null
        return try {
            val started = System.currentTimeMillis()
            val proxy = socksPort?.let {
                Proxy(Proxy.Type.SOCKS, InetSocketAddress(SOCKS_HOST, it))
            } ?: Proxy.NO_PROXY
            val conn = URL(url).openConnection(proxy) as? HttpURLConnection ?: return null
            connection = conn
            conn.requestMethod = method
            conn.connectTimeout = timeoutMs
            conn.readTimeout = timeoutMs
            conn.instanceFollowRedirects = false
            conn.useCaches = false
            conn.setRequestProperty("User-Agent", "xray")
            conn.setRequestProperty("Accept", "*/*")
            conn.setRequestProperty("Connection", if (keepAlive) "keep-alive" else "close")
            val code = conn.responseCode
            if (code <= 0) return null
            if (method == "GET") {
                val stream = if (code in 200..299) conn.inputStream else conn.errorStream
                stream?.use { input ->
                    val buf = ByteArray(4096)
                    var total = 0
                    while (total < 65_536) {
                        val n = input.read(buf)
                        if (n <= 0) break
                        total += n
                    }
                }
            }
            System.currentTimeMillis() - started
        } catch (t: Throwable) {
            AppLog.d(TAG, "$method $url ошибка: ${t.javaClass.simpleName}: ${t.message}")
            null
        } finally {
            if (!keepAlive) connection?.disconnect()
        }
    }

    /** HTTP HEAD напрямую (без прокси): латентность в мс или null, если запрос не прошёл. */
    suspend fun httpHeadLatency(url: String, timeoutMs: Int = 5000): Long? =
        withContext(Dispatchers.IO) {
            val started = System.currentTimeMillis()
            var connection: HttpURLConnection? = null
            try {
                val conn = URL(url).openConnection() as? HttpURLConnection ?: return@withContext null
                connection = conn
                conn.requestMethod = "HEAD"
                conn.connectTimeout = timeoutMs
                conn.readTimeout = timeoutMs
                conn.instanceFollowRedirects = false
                conn.responseCode
                System.currentTimeMillis() - started
            } catch (t: Throwable) {
                AppLog.d(TAG, "HEAD $url (напрямую) ошибка: ${t.javaClass.simpleName}: ${t.message}")
                null
            } finally {
                connection?.disconnect()
            }
        }

    /** HTTP HEAD на произвольный URL через локальный SOCKS; null — запрос не прошёл. */
    private fun headUrlLatency(
        url: String,
        timeoutMs: Int,
        socksPort: Int,
        userAgent: String
    ): Long? {
        val started = System.currentTimeMillis()
        var connection: HttpURLConnection? = null
        return try {
            val proxy = Proxy(Proxy.Type.SOCKS, InetSocketAddress(SOCKS_HOST, socksPort))
            val conn = URL(url).openConnection(proxy) as? HttpURLConnection ?: return null
            connection = conn
            conn.requestMethod = "HEAD"
            conn.connectTimeout = timeoutMs
            conn.readTimeout = timeoutMs
            conn.instanceFollowRedirects = false
            conn.setRequestProperty("User-Agent", userAgent)
            conn.responseCode
            System.currentTimeMillis() - started
        } catch (t: Throwable) {
            AppLog.d(TAG, "HEAD $url ошибка: ${t.javaClass.simpleName}: ${t.message}")
            null
        } finally {
            connection?.disconnect()
        }
    }

    /** HTTP HEAD через локальный SOCKS с User-Agent из настроек; null — запрос не прошёл. */
    private fun headLatency(
        host: String,
        port: Int,
        timeoutMs: Int,
        socksPort: Int,
        userAgent: String
    ): Long? {
        val started = System.currentTimeMillis()
        var connection: HttpURLConnection? = null
        return try {
            val scheme = if (port == 443 || port == 8443) "https" else "http"
            val hostPart = if (host.contains(':') && !host.startsWith("[")) "[$host]" else host
            val proxy = Proxy(Proxy.Type.SOCKS, InetSocketAddress(SOCKS_HOST, socksPort))
            val conn = URL(scheme, hostPart, port, "/").openConnection(proxy) as? HttpURLConnection
                ?: return null
            connection = conn
            conn.requestMethod = "HEAD"
            conn.connectTimeout = timeoutMs
            conn.readTimeout = timeoutMs
            conn.instanceFollowRedirects = false
            conn.setRequestProperty("User-Agent", userAgent)
            conn.responseCode
            System.currentTimeMillis() - started
        } catch (t: Throwable) {
            AppLog.d(TAG, "HEAD $host:$port ошибка: ${t.javaClass.simpleName}: ${t.message}")
            null
        } finally {
            connection?.disconnect()
        }
    }
}

/** Открывает ссылку из подписки (Telegram, поддержка, страница провайдера). */
fun openUrl(context: Context, url: String) {
    if (url.isBlank()) return
    val intent = Intent(Intent.ACTION_VIEW, url.toUri()).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    runCatching { context.startActivity(intent) }
        .onFailure { AppLog.w("Links", "не удалось открыть $url: ${it.message}") }
}
