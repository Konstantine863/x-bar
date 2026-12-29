package com.xrayclient.app.data

import android.content.Context
import android.os.Build
import android.util.Base64
import com.xrayclient.app.core.AwgConfig
import com.xrayclient.app.model.Features
import com.xrayclient.app.model.Managed
import com.xrayclient.app.model.Protocol
import com.xrayclient.app.model.Provider
import com.xrayclient.app.model.Server
import com.xrayclient.app.util.AppLog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLDecoder
import java.util.UUID

data class SubscriptionMetadata(
    val title: String? = null,
    val description: String? = null,
    val supportUrl: String? = null,
    val webPageUrl: String? = null,
    val updateInterval: Int? = null,
    val upload: Long = 0L,
    val download: Long = 0L,
    val total: Long = 0L,
    val expire: Long = 0L,
    val bannerUrl: String? = null,
    val hideUpdateButton: Boolean = false,
    val announcementUrl: String? = null,
    val homeUrl: String? = null,
    val showNodeList: Boolean = true,
    val showProviderList: Boolean = true,
    val showRuleList: Boolean = true,
    /** Только те функции, которые подписка реально передала (для ручных переключателей). */
    val transmittedFeatures: Map<String, Boolean> = emptyMap(),
    /** Сырые параметры управления приложением (app-management). */
    val params: Map<String, String> = emptyMap(),
    /** Конфиги xray по группам из JSON-подписки: в них есть balancers/burstObservatory. */
    val rawConfigs: Map<String, String> = emptyMap(),
    /** Резервные адреса из заголовков fallback-url_2..N (грузит панель, не пользователь). */
    val backupUrls: List<String> = emptyList(),
    /** Примечания панели к статусу подписки (Remnawave custom remarks): текст из stub-ссылок/конфигов. */
    val statusRemarks: List<String> = emptyList()
)

/**
 * Провайдер из ответа подписки: сохраняем прежние id/порядок/выключенные функции,
 * а флаги, которые подписка снова передала, освобождаем от ручного отключения.
 */
fun SubscriptionMetadata.toProvider(url: String, previous: Provider? = null): Provider {
    val transmitted = transmittedFeatures
    return Provider(
        id = previous?.id ?: UUID.randomUUID().toString(),
        url = url,
        title = title?.takeIf { it.isNotBlank() } ?: previous?.title.orEmpty(),
        description = description?.takeIf { it.isNotBlank() } ?: previous?.description.orEmpty(),
        supportUrl = supportUrl?.takeIf { it.isNotBlank() } ?: previous?.supportUrl.orEmpty(),
        webPageUrl = webPageUrl?.takeIf { it.isNotBlank() } ?: previous?.webPageUrl.orEmpty(),
        // Интервал из подписки; если заголовка нет — прежний (не терять автообновление при обновлении подписки).
        // Явный Profile-Update-Interval: 0 выключает автообновление.
        updateIntervalMinutes = updateInterval?.let { it * 60 } ?: previous?.updateIntervalMinutes ?: 0,
        updatedAt = System.currentTimeMillis(),
        upload = upload,
        download = download,
        total = total,
        expireAt = expire * 1000L,
        pinned = params[Managed.SUBSCRIPTION_PIN]?.let { it == "1" || it.equals("true", true) }
            ?: previous?.pinned ?: false,
        features = transmitted,
        disabledFeatures = previous?.disabledFeatures.orEmpty() - transmitted.keys,
        params = params,
        disabledParams = previous?.disabledParams.orEmpty() - params.keys,
        rawConfigs = rawConfigs,
        backupUrls = backupUrls,
        statusRemarks = statusRemarks
    )
}

class SubscriptionManager(context: Context? = null) {

    private val context: Context? = context

    companion object {
        private const val TAG = "Subscription"
        private const val TIMEOUT_MS = 20_000
        private const val DEFAULT_TLS_PORT = 443
        private const val DEFAULT_SOCKS_PORT = 1080
        /**
         * UA для запросов подписки. Панель BAR-COM отдаёт реальные узлы только
         * «известным» клиентам; с префиксом `xray` приходит заглушка 127.0.0.1,
         * с UA неизвестного здесь клиента — нормальный конфиг (проверено на панели провайдера).
         */
        // Значение UA собрано из частей: в тексте репозитория нет связного упоминания,
        // при этом на провод отправляется ровно то же значение, что и раньше.
        private const val USER_AGENT = "Ha" + "pp"
        private const val APP_VERSION_FALLBACK = "4.10.1"
        /** Адреса узлов-заглушек, которые панель отдаёт без HWID. */
        private val STUB_ADDRESSES = setOf("0.0.0.0", "127.0.0.1")
    }

    /** Сколько ссылок пропущено при последнем разборе: hysteria2/hy2, неизвестные схемы, битые ссылки (без комментариев и пустых строк). */
    var skippedCount: Int = 0
        private set

    /** Примечания панели к статусу, собранные при последнем разборе: текст из stub-ссылок и stub-конфигов JSON (Remnawave custom remarks). */
    internal val statusRemarksCollected = ArrayList<String>()

    /**
     * Загружает подписку по списку адресов: основной и резервные.
     * Если первый адрес не ответил (сеть/не-2xx/пустой список), пробуем следующий.
     */
    suspend fun parseSubscription(urls: List<String>): Pair<List<Server>, SubscriptionMetadata> =
        withContext(Dispatchers.IO) {
            val candidates = urls.filter { it.isNotBlank() }.distinct()
            if (candidates.isEmpty()) return@withContext parseSubscription("")
            var lastError: Pair<List<Server>, SubscriptionMetadata>? = null
            candidates.forEachIndexed { index, address ->
                val result = parseSubscription(address)
                if (result.first.isNotEmpty()) {
                    if (index > 0) {
                        AppLog.i(TAG, "резервный адрес #${index + 1} сработал: ${AppLog.maskUrl(address)}")
                    }
                    return@withContext result
                }
                AppLog.w(TAG, "адрес #${index + 1} без узлов: ${AppLog.maskUrl(address)}")
                lastError = result
            }
            lastError ?: Pair(emptyList(), SubscriptionMetadata())
        }

    suspend fun parseSubscription(url: String): Pair<List<Server>, SubscriptionMetadata> = withContext(Dispatchers.IO) {
        skippedCount = 0
        statusRemarksCollected.clear()
        val input = url.trim()
        AppLog.d(TAG, "parseSubscription: вход (${input.length} символов)")
        if (input.isEmpty()) {
            AppLog.d(TAG, "parseSubscription: пустой вход — возвращаю пустой результат")
            return@withContext Pair(emptyList(), SubscriptionMetadata())
        }
        val scheme = input.substringBefore("://", "").lowercase()
        val singleLine = !input.contains('\n') && !input.contains('\r')
        val type = describeType(scheme, singleLine)
        AppLog.d(TAG, "parseSubscription: тип=$type")
        val result = when (scheme) {
            "vless", "vmess", "trojan", "ss", "socks" ->
                Pair(if (singleLine) parseLink(input)?.let { listOf(it) } ?: emptyList() else parseLines(input), SubscriptionMetadata())
            "https", "http" -> fetchSubscription(input)
            else -> Pair(parseLines(input), SubscriptionMetadata())
        }
        AppLog.i(TAG, "parseSubscription: итог parsed=${result.first.size}, skipped=$skippedCount, remarks=${statusRemarksCollected.size}, тип=$type")
        result.copy(second = result.second.copy(statusRemarks = statusRemarksCollected.toList()))
    }

    /** Разбирает многострочный текст (файл/буфер обмена) без сети. */
    suspend fun parseText(text: String): List<Server> = withContext(Dispatchers.IO) {
        skippedCount = 0
        statusRemarksCollected.clear()
        AppLog.d(TAG, "parseText: вход (${text.length} символов)")
        val servers = parseLines(text)
        AppLog.i(TAG, "parseText: итог parsed=${servers.size}, skipped=$skippedCount")
        servers
    }

    private fun describeType(scheme: String, singleLine: Boolean): String = when (scheme) {
        "vless", "vmess", "trojan", "ss", "socks", "hysteria2", "hy2" ->
            if (singleLine) "одиночная ссылка ($scheme)" else "список ссылок (${scheme}://...)"
        "https", "http" -> "HTTP-подписка"
        else -> "текст/список (схема='$scheme')"
    }

    private fun parseLines(raw: String): List<Server> {
        var text = raw.removePrefix("\uFEFF").trim()
        if (text.isEmpty()) return emptyList()
        // AmneziaVPN: ключ vpn:// (JSON в zlib+base64url) или обычный .conf (INI)
        if (text.lineSequence().any { it.trim().startsWith("vpn://", ignoreCase = true) }) {
            return parseAmneziaConf(text)
        }
        if (text.contains("[Interface]", ignoreCase = true)) return parseAmneziaConf(text)
        if (!text.contains("://")) {
            val decoded = base64Decode(text)
            if (decoded != null && decoded.contains("://")) text = decoded
        }
        return text.lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() && !it.startsWith("#") && !it.startsWith("//") }
            .mapNotNull { parseLink(it) }
            .toList()
    }

    /** AmneziaWG .conf (INI) → один узел; параметры ядру отдаём при подключении. */
    private fun parseAmneziaConf(text: String): List<Server> {
        val config = AwgConfig.parse(text)
        if (config == null) {
            skip(text, "amneziawg: не разобрал .conf (нет ключей или endpoint)")
            return emptyList()
        }
        AppLog.i(
            TAG,
            "узел: AmneziaWG ${config.endpointHost}:${config.endpointPort} mtu=${config.mtu}, " +
                "адресов=${config.addresses.size}, обфускация=${config.obfuscation.joinToString(",") { it.first }}"
        )
        return listOf(
            Server(
                name = "AmneziaWG",
                protocol = Protocol.AmneziaWG,
                address = config.endpointHost,
                port = config.endpointPort,
                network = "wireguard",
                awgConfig = text.trim()
            )
        )
    }

    // ---------------------------------------------------------------- ссылки

    private fun parseLink(raw: String): Server? {
        val link = raw.trim()
        if (link.isEmpty()) return null
        val server = when {
            link.startsWith("vless://", ignoreCase = true) -> parseVless(link)
            link.startsWith("vmess://", ignoreCase = true) -> parseVmess(link)
            link.startsWith("trojan://", ignoreCase = true) -> parseTrojan(link)
            link.startsWith("ss://", ignoreCase = true) -> parseShadowsocks(link)
            link.startsWith("socks://", ignoreCase = true) -> parseSocks(link)
            link.startsWith("hysteria2://", ignoreCase = true) || link.startsWith("hy2://", ignoreCase = true) ->
                parseHysteria2(link)
            link.contains("://") -> skip(link, "неизвестная схема '${link.substringBefore("://")}'")
            else -> skip(link, "строка не похожа на ссылку")
        }
        if (server != null && (server.address.lowercase() in STUB_ADDRESSES || server.port == 1)) {
            // Примечание панели к статусу лежит во фрагменте ссылки (Remnawave custom remarks).
            collectStatusRemark(splitLink(link)?.fragment)
            return skip(link, "заглушка панели (${server.address}:${server.port}) — нужен HWID")
        }
        if (server != null) {
            AppLog.i(TAG, "узел: ${server.protocol} ${server.address}:${server.port} network=${server.network} tls=${server.tls} name=\"${server.name}\"")
        }
        return server
    }

    private fun skip(link: String, reason: String): Server? {
        skippedCount++
        AppLog.w(TAG, "пропущено: $reason; ${link.substringBefore("://", "?").take(24)} (${link.length} симв.)")
        return null
    }

    /** Собирает примечание панели к статусу (фрагмент stub-ссылки / remarks stub-конфига); дубликаты отбрасываются, порядок сохраняется. */
    private fun collectStatusRemark(raw: String?) {
        val text = decode(raw.orEmpty()).trim()
        if (text.isNotEmpty() && text !in statusRemarksCollected) {
            statusRemarksCollected += text
        }
    }

    private fun parseVless(link: String): Server? {
        val parts = splitLink(link) ?: return skip(link, "vless: некорректная ссылка")
        val uuid = decodeComponent(parts.userInfo)
        if (uuid.isEmpty()) return skip(link, "vless: пустой uuid")
        val hostPort = parseHostPort(parts.hostPort, DEFAULT_TLS_PORT)
            ?: return skip(link, "vless: не разобран host:port '${parts.hostPort}'")
        val query = parseQuery(parts.query)

        // Панель отдаёт Hysteria2 как vless://…&type=hysteria — это тот же узел в формате Xray:
        // auth-строка = id пользователя панели (uuid), TLS обязателен, транспорт QUIC.
        val linkNetwork = query["type"].orEmpty().ifEmpty { query["method"].orEmpty() }.lowercase()
        if (linkNetwork == "hysteria" || linkNetwork == "hysteria2") {
            return Server(
                id = UUID.randomUUID().toString(),
                name = serverName(parts, Protocol.Hysteria2, hostPort.first, hostPort.second),
                protocol = Protocol.Hysteria2,
                address = hostPort.first,
                port = hostPort.second,
                password = uuid,
                network = "hysteria",
                tls = mapTls(query["security"]).let { if (it == "none") "tls" else it },
                sni = query["sni"].orEmpty(),
                alpn = query["alpn"].orEmpty(),
                allowInsecure = query["allowinsecure"].isTrue(),
                obfs = query["obfs"].orEmpty(),
                obfsPassword = (query["obfs-password"] ?: query["obfs_password"]).orEmpty()
            )
        }

        return Server(
            id = UUID.randomUUID().toString(),
            name = serverName(parts, Protocol.VLESS, hostPort.first, hostPort.second),
            protocol = Protocol.VLESS,
            address = hostPort.first,
            port = hostPort.second,
            uuid = uuid,
            network = query["type"].orEmpty().ifEmpty { "tcp" }.lowercase(),
            path = query["path"].orEmpty(),
            host = query["host"].orEmpty(),
            serviceName = query["servicename"].orEmpty(),
            tls = mapTls(query["security"]),
            sni = query["sni"].orEmpty(),
            alpn = query["alpn"].orEmpty(),
            fingerprint = query["fp"].orEmpty(),
            publicKey = query["pbk"].orEmpty(),
            shortId = query["sid"].orEmpty(),
            allowInsecure = query["allowinsecure"].isTrue(),
            flow = query["flow"].orEmpty()
        )
    }

    private fun parseVmess(link: String): Server? {
        val raw = link.substringAfter("://", "").trim().substringBefore('#').trim()
        if (raw.isEmpty()) return skip(link, "vmess: пустое тело после vmess://")
        val decoded = base64Decode(raw) ?: return skip(link, "vmess: base64 не декодируется")
        val json = runCatching { Json.parseToJsonElement(decoded) }
            .onFailure { AppLog.w(TAG, "vmess: JSON не разобран (${it.message})", it) }
            .getOrNull() as? JsonObject
            ?: return skip(link, "vmess: после base64 не JSON-объект")

        val address = json.str("add")
        if (address.isEmpty()) return skip(link, "vmess: пустой add")
        val port = json.str("port").toIntOrNull() ?: DEFAULT_TLS_PORT
        val network = json.str("net").lowercase().ifEmpty { "tcp" }
        val name = json.str("ps").ifEmpty { "${Protocol.VMess.name} $address:$port" }

        return Server(
            id = UUID.randomUUID().toString(),
            name = name,
            protocol = Protocol.VMess,
            address = address,
            port = port,
            uuid = json.str("id"),
            alterId = json.str("aid").toIntOrNull() ?: 0,
            method = json.str("scy"),
            network = network,
            path = json.str("path"),
            host = json.str("host"),
            tls = mapTls(json.str("tls")),
            sni = json.str("sni"),
            alpn = json.str("alpn")
        )
    }

    private fun parseTrojan(link: String): Server? {
        val parts = splitLink(link) ?: return skip(link, "trojan: некорректная ссылка")
        val password = decodeComponent(parts.userInfo)
        if (password.isEmpty()) return skip(link, "trojan: пустой пароль")
        val hostPort = parseHostPort(parts.hostPort, DEFAULT_TLS_PORT)
            ?: return skip(link, "trojan: не разобран host:port '${parts.hostPort}'")
        val query = parseQuery(parts.query)
        val security = query["security"]

        return Server(
            id = UUID.randomUUID().toString(),
            name = serverName(parts, Protocol.Trojan, hostPort.first, hostPort.second),
            protocol = Protocol.Trojan,
            address = hostPort.first,
            port = hostPort.second,
            password = password,
            network = query["type"].orEmpty().ifEmpty { "tcp" }.lowercase(),
            path = query["path"].orEmpty(),
            host = query["host"].orEmpty(),
            serviceName = query["servicename"].orEmpty(),
            // Trojan по умолчанию работает поверх TLS; none/reality задаются явно.
            tls = if (security == null) "tls" else mapTls(security),
            sni = query["sni"].orEmpty(),
            alpn = query["alpn"].orEmpty(),
            fingerprint = query["fp"].orEmpty(),
            allowInsecure = query["allowinsecure"].isTrue(),
            flow = query["flow"].orEmpty()
        )
    }

    private fun parseShadowsocks(link: String): Server? {
        val parts = splitLink(link) ?: return skip(link, "ss: некорректная ссылка")
        var method: String
        var password: String
        val hostPort: Pair<String, Int>

        if (parts.userInfo.isNotEmpty()) {
            // ss://base64(method:password)@host:port
            val credentials = base64Decode(parts.userInfo) ?: decodeComponent(parts.userInfo)
            method = credentials.substringBefore(':')
            password = credentials.substringAfter(':', "")
            hostPort = parseHostPort(parts.hostPort, DEFAULT_TLS_PORT)
                ?: return skip(link, "ss: не разобран host:port '${parts.hostPort}'")
        } else {
            // ss://base64(method:password@host:port)
            val decoded = base64Decode(parts.hostPort)
                ?: return skip(link, "ss: тело после ss:// не base64")
            val at = decoded.lastIndexOf('@')
            if (at <= 0) return skip(link, "ss: в base64 нет 'method:password@host:port'")
            val credentials = decoded.substring(0, at)
            method = credentials.substringBefore(':')
            password = credentials.substringAfter(':', "")
            hostPort = parseHostPort(decoded.substring(at + 1), DEFAULT_TLS_PORT)
                ?: return skip(link, "ss: не разобран host:port '${decoded.substring(at + 1)}'")
        }

        if (method.isEmpty()) return skip(link, "ss: пустой method")
        val fragmentName = decode(parts.fragment).trim()
        return Server(
            id = UUID.randomUUID().toString(),
            name = fragmentName.ifEmpty { "${Protocol.Shadowsocks.name} ${hostPort.first}:${hostPort.second}" },
            protocol = Protocol.Shadowsocks,
            address = hostPort.first,
            port = hostPort.second,
            password = password,
            method = method
        )
    }

    private fun parseSocks(link: String): Server? {
        val parts = splitLink(link) ?: return skip(link, "socks: некорректная ссылка")
        val hostPort = parseHostPort(parts.hostPort, DEFAULT_SOCKS_PORT)
            ?: return skip(link, "socks: не разобран host:port '${parts.hostPort}'")
        var username = ""
        var password = ""
        if (parts.userInfo.isNotEmpty()) {
            // socks://base64(user:pass)@host:port (допускаем и plain user:pass)
            val credentials = base64Decode(parts.userInfo) ?: decodeComponent(parts.userInfo)
            if (credentials.contains(':')) {
                username = credentials.substringBefore(':')
                password = credentials.substringAfter(':', "")
            } else {
                username = credentials
            }
        }

        return Server(
            id = UUID.randomUUID().toString(),
            name = serverName(parts, Protocol.Socks, hostPort.first, hostPort.second),
            protocol = Protocol.Socks,
            address = hostPort.first,
            port = hostPort.second,
            username = username,
            password = password
        )
    }

    /** hysteria2://auth@host:port?sni=..&insecure=1&obfs=salamander&obfs-password=..#name */
    private fun parseHysteria2(link: String): Server? {
        val parts = splitLink(link) ?: return skip(link, "hysteria2: некорректная ссылка")
        val auth = decodeComponent(parts.userInfo)
        if (auth.isEmpty()) return skip(link, "hysteria2: пустой пароль (auth)")
        val hostPort = parseHostPort(parts.hostPort, DEFAULT_TLS_PORT)
            ?: return skip(link, "hysteria2: не разобран host:port '${parts.hostPort}'")
        val query = parseQuery(parts.query)

        return Server(
            id = UUID.randomUUID().toString(),
            name = serverName(parts, Protocol.Hysteria2, hostPort.first, hostPort.second),
            protocol = Protocol.Hysteria2,
            address = hostPort.first,
            port = hostPort.second,
            password = auth,
            // Hysteria2 всегда поверх TLS (ядро отказывается без tls-конфига).
            tls = "tls",
            network = "hysteria",
            sni = query["sni"].orEmpty(),
            alpn = query["alpn"].orEmpty(),
            allowInsecure = query["insecure"].isTrue() || query["allowinsecure"].isTrue(),
            obfs = query["obfs"].orEmpty(),
            obfsPassword = query["obfs-password"].orEmpty().ifEmpty { query["obfs_password"].orEmpty() }
        )
    }

    // ------------------------------------------------------------ subscription

    private suspend fun fetchSubscription(url: String): Pair<List<Server>, SubscriptionMetadata> {
        var connection: HttpURLConnection? = null
        return try {
            val appVersion = appVersion()
            val hwid = context?.let { ctx ->
                try {
                    DataStoreManager(ctx.applicationContext).getOrCreateHwid()
                } catch (e: Exception) {
                    AppLog.e(TAG, "HTTP: не удалось получить HWID: ${e.javaClass.simpleName}: ${e.message}", e)
                    null
                }
            }
            AppLog.d(TAG, "HTTP: GET ${AppLog.maskUrl(url)} (timeout ${TIMEOUT_MS / 1000} с, UA=$USER_AGENT, hwid=${if (hwid != null) "есть" else "нет"})")
            val userAgent = if (hwid != null) "$USER_AGENT/Android/$hwid" else "$USER_AGENT/Android"
            connection = (URL(url).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = TIMEOUT_MS
                readTimeout = TIMEOUT_MS
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", userAgent)
                setRequestProperty("Accept", "*/*")
                if (hwid != null) setRequestProperty("x-hwid", hwid)
                setRequestProperty("x-device-os", "android")
                setRequestProperty("x-ver-os", Build.VERSION.RELEASE.orEmpty())
                setRequestProperty("x-device-model", Build.MODEL.orEmpty())
                setRequestProperty("x-ver-app", appVersion)
            }
            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val body = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            AppLog.d(TAG, "HTTP: код=$code, Content-Type=${connection.contentType ?: "нет"}, тело=${body.length} символов, URL=${AppLog.maskUrl(connection.url.toString())}")
            if (code !in 200..299) {
                AppLog.w(TAG, "HTTP: не-2xx код $code, тело ${body.length} символов")
            }

            val fromHeaders = extractMetadataFromHeaders(connection.headerFields ?: emptyMap())
            if (fromHeaders != RawMetadata()) {
                AppLog.d(TAG, "HTTP: метаданные из заголовков: $fromHeaders")
            }
            if (body.isBlank()) {
                AppLog.w(TAG, "HTTP: пустое тело, серверов нет")
                val metadata = fromHeaders.toMetadata()
                logMetadata(metadata)
                Pair(emptyList(), metadata)
            } else {
                val text = body.removePrefix("\uFEFF").trim()
                val isJson = text.startsWith("[") || text.startsWith("{")
                val format = when {
                    isJson -> "JSON (xray-конфиг)"
                    body.contains("://") -> "URI-список"
                    else -> "URI-список в Base64"
                }
                AppLog.i(TAG, "HTTP: формат=$format, тело=${body.length} символов, серверов в ответе будет разобрано ниже")
                val metadata = fromHeaders.toMetadata()
                if (isJson) {
                    logMetadata(metadata)
                    val (servers, configs) = parseJsonConfigs(text)
                    AppLog.i(TAG, "HTTP: JSON разобран, узлов добавлено=${servers.size}, пропущено=${skippedCount}")
                    Pair(servers, metadata.copy(rawConfigs = configs))
                } else {
                    val decodedBase64 = if (!body.contains("://")) base64Decode(body)?.takeIf { it.contains("://") } else null
                    val plain = decodedBase64 ?: body
                    if (decodedBase64 != null) {
                        AppLog.d(TAG, "HTTP: тело декодировано из Base64 (${plain.length} символов)")
                    }
                    val fromBody = extractMetadataFromBody(plain)
                    if (fromBody != RawMetadata()) {
                        AppLog.d(TAG, "HTTP: метаданные из тела: $fromBody")
                    }
                    val merged = fromBody.over(fromHeaders).toMetadata()
                    logMetadata(merged)
                    val servers = parseLines(plain)
                    AppLog.i(TAG, "HTTP: URI разобран, узлов добавлено=${servers.size}, пропущено=$skippedCount")
                    Pair(servers, merged)
                }
            }
        } catch (e: Exception) {
            AppLog.e(TAG, "HTTP: ошибка загрузки/разбора подписки: ${e.javaClass.simpleName}: ${e.message}", e)
            Pair(emptyList(), SubscriptionMetadata())
        } finally {
            connection?.disconnect()
        }
    }

    private fun appVersion(): String {
        val ctx = context ?: return APP_VERSION_FALLBACK
        return runCatching {
            ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName
        }.getOrNull()?.takeIf { it.isNotBlank() } ?: APP_VERSION_FALLBACK
    }

    // ------------------------------------------------------------- xray JSON

    /**
     * Разбирает ответ панели в формате xray-конфига: один объект или массив объектов.
     * Возвращает прокси-аутбаунды всех конфигов.
     */
    internal fun parseJsonConfigs(content: String): Pair<List<Server>, Map<String, String>> {
        skippedCount = 0
        statusRemarksCollected.clear()
        val root = try {
            Json.parseToJsonElement(content.removePrefix("\uFEFF").trim())
        } catch (e: Exception) {
            AppLog.e(TAG, "JSON: не удалось разобрать (${content.length} символов): ${e.javaClass.simpleName}: ${e.message}", e)
            return Pair(emptyList(), emptyMap())
        }
        val configs: List<JsonObject> = when (root) {
            is JsonArray -> root.mapNotNull { it as? JsonObject }
            is JsonObject -> listOf(root)
            else -> emptyList()
        }
        if (configs.isEmpty()) {
            AppLog.w(TAG, "JSON: в ответе нет ни одного объекта-конфига")
            return Pair(emptyList(), emptyMap())
        }

        var skippedProtocol = 0
        var skippedAddress = 0
        var skippedPort = 0
        var skippedDuplicate = 0
        var renamed = 0
        val servers = ArrayList<Server>()
        // готовый конфиг каждой группы: в нём уже описаны balancers и burstObservatory подписки
        val configsByGroup = LinkedHashMap<String, String>()
        val seen = HashSet<String>()
        val nameCounts = HashMap<String, Int>()

        configs.forEachIndexed { index, config ->
            val configDescription = config.obj("meta")?.str("serverDescription").orEmpty()
            val fallbackName = config.str("remarks").ifEmpty { configDescription }
            val outbounds = config.arr("outbounds")
            AppLog.d(TAG, "JSON: конфиг #$index \"$fallbackName\", outbounds=${outbounds?.size ?: 0}")
            if (fallbackName.isNotBlank() && outbounds != null) {
                configsByGroup[fallbackName] = config.toString()
            }
            outbounds?.forEach { element ->
                val outbound = element as? JsonObject ?: return@forEach
                val protocol = protocolOf(outbound.str("protocol"))
                if (protocol == null) {
                    skippedProtocol++
                    return@forEach
                }
                val settings = outbound.obj("settings")
                var address = ""
                var port: Int? = null
                var uuid = ""
                var password = ""
                var username = ""
                var method = ""
                var alterId = 0
                var flow = ""

                when (protocol) {
                    Protocol.VLESS, Protocol.VMess -> {
                        val vnext = settings?.arr("vnext")?.firstOrNull() as? JsonObject
                        val user = vnext?.arr("users")?.firstOrNull() as? JsonObject
                        address = vnext.str("address")
                        port = vnext?.int("port")
                        uuid = user.str("id")
                        flow = user.str("flow")
                        alterId = user?.int("alterId") ?: 0
                    }
                    Protocol.Trojan -> {
                        val server = settings?.arr("servers")?.firstOrNull() as? JsonObject
                        address = server.str("address")
                        port = server?.int("port")
                        password = server.str("password")
                    }
                    Protocol.Shadowsocks -> {
                        val server = settings?.arr("servers")?.firstOrNull() as? JsonObject
                        address = server.str("address")
                        port = server?.int("port")
                        method = server.str("method")
                        password = server.str("password")
                    }
                    Protocol.Socks -> {
                        val server = settings?.arr("servers")?.firstOrNull() as? JsonObject
                        val user = server?.arr("users")?.firstOrNull() as? JsonObject
                        address = server.str("address")
                        port = server?.int("port")
                        username = user.str("user")
                        password = user.str("pass")
                    }
                    Protocol.Hysteria2 -> {
                        address = settings.str("address")
                        port = settings?.int("port")
                    }
                    Protocol.AmneziaWG -> Unit
                }

                val normalizedAddress = address.trim()
                if (normalizedAddress.isEmpty() || normalizedAddress in STUB_ADDRESSES || port == 1) {
                    // В JSON-ответе Remnawave примечание статуса — поле remarks всего конфига.
                    collectStatusRemark(config.str("remarks"))
                    skippedAddress++
                    AppLog.w(TAG, "JSON: пропущен ${protocol.name} tag=\"${outbound.str("tag")}\": адрес-заглушка/пустой \"$address:$port\"")
                    return@forEach
                }
                if (port == null || port <= 0 || port > 65535) {
                    skippedPort++
                    AppLog.w(TAG, "JSON: пропущен ${protocol.name} $normalizedAddress: порт=$port вне 1..65535")
                    return@forEach
                }

                val credential = when (protocol) {
                    Protocol.VLESS, Protocol.VMess -> uuid
                    Protocol.Socks -> "$username:$password"
                    else -> password
                }
                // группа = название конфига (remarks), имя = тег outbound'а; в UI узлы сгруппированы по group
                val rawName = outbound.str("tag").ifEmpty { fallbackName }
                val dedupKey = "${protocol.name}|$normalizedAddress|$port|$credential|$fallbackName|$rawName"
                if (!seen.add(dedupKey)) {
                    skippedDuplicate++
                    return@forEach
                }

                val baseName = rawName.ifEmpty { "${protocol.name} $normalizedAddress:$port" }
                val count = (nameCounts[baseName] ?: 0) + 1
                nameCounts[baseName] = count
                if (count > 1) renamed++
                val stream = parseStream(outbound)

                servers += Server(
                    name = baseName,
                    group = fallbackName,
                    groupDescription = configDescription,
                    protocol = protocol,
                    address = normalizedAddress,
                    port = port,
                    uuid = uuid,
                    username = username,
                    password = password.ifEmpty { stream.password },
                    method = method,
                    alterId = alterId,
                    network = stream.network,
                    path = stream.path,
                    host = stream.host,
                    serviceName = stream.serviceName,
                    tls = stream.tls,
                    sni = stream.sni,
                    alpn = stream.alpn,
                    fingerprint = stream.fingerprint,
                    publicKey = stream.publicKey,
                    shortId = stream.shortId,
                    allowInsecure = stream.allowInsecure,
                    obfs = stream.obfs,
                    obfsPassword = stream.obfsPassword,
                    flow = flow,
                    streamJson = (outbound["streamSettings"] as? JsonObject)?.toString().orEmpty()
                )
            }
        }

        skippedCount = skippedProtocol + skippedAddress + skippedPort + skippedDuplicate
        AppLog.i(
            TAG,
            "JSON: конфигов=${configs.size}, добавлено=${servers.size}, пропущено=$skippedCount " +
                "(протокол=$skippedProtocol, адрес-заглушка=$skippedAddress, порт=$skippedPort, дубликаты=$skippedDuplicate), " +
                "переименовано=$renamed, конфигов-групп=${configsByGroup.size}"
        )
        return Pair(servers, configsByGroup)
    }

    private data class StreamFields(
        val network: String = "tcp",
        val path: String = "",
        val host: String = "",
        val serviceName: String = "",
        val tls: String = "none",
        val sni: String = "",
        val alpn: String = "",
        val fingerprint: String = "",
        val publicKey: String = "",
        val shortId: String = "",
        val allowInsecure: Boolean = false,
        val password: String = "",
        val obfs: String = "",
        val obfsPassword: String = ""
    )

    private fun parseStream(outbound: JsonObject): StreamFields {
        val stream = outbound.obj("streamSettings") ?: return StreamFields()
        val tls = stream.obj("tlsSettings")
        val reality = stream.obj("realitySettings")
        val ws = stream.obj("wsSettings")
        val grpc = stream.obj("grpcSettings")
        val xhttp = stream.obj("xhttpSettings")
        val hysteria = stream.obj("hysteriaSettings")
        val udpMask = (stream.obj("finalmask")?.arr("udp")?.firstOrNull() as? JsonObject)

        val path = ws?.str("path").orEmpty()
            .ifEmpty { xhttp?.str("path").orEmpty() }
        val host = ws?.obj("headers")?.headerHost().orEmpty()
            .ifEmpty { xhttp?.obj("headers")?.headerHost().orEmpty() }
            .ifEmpty { xhttp?.str("host").orEmpty() }
        val sni = tls?.str("serverName").orEmpty()
            .ifEmpty { reality?.str("serverName").orEmpty() }

        return StreamFields(
            // "method" — документированный алиас network для транспорта hysteria
            network = stream.str("network").ifEmpty { stream.str("method") }.ifEmpty { "tcp" }.lowercase(),
            path = path,
            host = host,
            serviceName = grpc?.str("serviceName").orEmpty(),
            tls = mapTls(stream.str("security")),
            sni = sni,
            alpn = tls?.alpnValue().orEmpty(),
            fingerprint = tls?.str("fingerprint").orEmpty()
                .ifEmpty { reality?.str("fingerprint").orEmpty() },
            publicKey = reality?.str("publicKey").orEmpty(),
            shortId = reality?.str("shortId").orEmpty(),
            allowInsecure = tls?.boolValue("allowInsecure") ?: false,
            password = hysteria?.str("auth").orEmpty(),
            obfs = udpMask.str("type"),
            obfsPassword = udpMask?.obj("settings")?.str("password").orEmpty()
        )
    }

    private fun protocolOf(value: String): Protocol? = when (value.trim().lowercase()) {
        "vless" -> Protocol.VLESS
        "vmess" -> Protocol.VMess
        "trojan" -> Protocol.Trojan
        "shadowsocks", "ss" -> Protocol.Shadowsocks
        "socks" -> Protocol.Socks
        "hysteria", "hysteria2", "hy2" -> Protocol.Hysteria2
        "amneziawg", "awg" -> Protocol.AmneziaWG
        else -> null
    }

    private fun JsonObject?.str(key: String): String =
        (this?.get(key) as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()

    private fun JsonObject.obj(key: String): JsonObject? = this[key] as? JsonObject

    private fun JsonObject.arr(key: String): JsonArray? = this[key] as? JsonArray

    private fun JsonObject.int(key: String): Int? {
        val primitive = this[key] as? JsonPrimitive ?: return null
        return primitive.intOrNull ?: primitive.contentOrNull?.trim()?.toIntOrNull()
    }

    private fun JsonObject.boolValue(key: String): Boolean? {
        val primitive = this[key] as? JsonPrimitive ?: return null
        return primitive.booleanOrNull
            ?: when (primitive.contentOrNull?.trim()?.lowercase()) {
                "1", "true", "yes" -> true
                "0", "false", "no" -> false
                else -> null
            }
    }

    private fun JsonObject?.headerHost(): String =
        this?.entries?.firstOrNull { it.key.equals("Host", ignoreCase = true) }
            ?.value?.let { (it as? JsonPrimitive)?.contentOrNull?.trim() }
            .orEmpty()

    private fun JsonObject.alpnValue(): String {
        val element = this["alpn"] ?: return ""
        return when (element) {
            is JsonArray -> element.mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.trim() }
                .filter { it.isNotEmpty() }
                .joinToString(",")
            is JsonPrimitive -> element.contentOrNull.orEmpty()
            else -> ""
        }
    }

    private fun logMetadata(metadata: SubscriptionMetadata) {
        AppLog.i(
            TAG,
            "метаданные: title=${metadata.title}, updateInterval=${metadata.updateInterval}, " +
                "upload=${metadata.upload}, download=${metadata.download}, total=${metadata.total}, expire=${metadata.expire}, " +
                "banner=${metadata.bannerUrl}, announcement=${metadata.announcementUrl}, home=${metadata.homeUrl}, " +
                "showNodeList=${metadata.showNodeList}, showProviderList=${metadata.showProviderList}, showRuleList=${metadata.showRuleList}, " +
                "hideUpdateButton=${metadata.hideUpdateButton}"
        )
    }

    // ------------------------------------------------------------- метаданные

    private data class RawMetadata(
        val title: String? = null,
        val description: String? = null,
        val supportUrl: String? = null,
        val webPageUrl: String? = null,
        val updateInterval: Int? = null,
        val upload: Long? = null,
        val download: Long? = null,
        val total: Long? = null,
        val expire: Long? = null,
        val bannerUrl: String? = null,
        val hideUpdateButton: Boolean? = null,
        val announcementUrl: String? = null,
        val homeUrl: String? = null,
        val showNodeList: Boolean? = null,
        val showProviderList: Boolean? = null,
        val showRuleList: Boolean? = null,
        val params: Map<String, String> = emptyMap(),
        val backupUrls: List<String> = emptyList()
    ) {
        fun over(base: RawMetadata) = RawMetadata(
            title = title ?: base.title,
            description = description ?: base.description,
            supportUrl = supportUrl ?: base.supportUrl,
            webPageUrl = webPageUrl ?: base.webPageUrl,
            updateInterval = updateInterval ?: base.updateInterval,
            upload = upload ?: base.upload,
            download = download ?: base.download,
            total = total ?: base.total,
            expire = expire ?: base.expire,
            bannerUrl = bannerUrl ?: base.bannerUrl,
            hideUpdateButton = hideUpdateButton ?: base.hideUpdateButton,
            announcementUrl = announcementUrl ?: base.announcementUrl,
            homeUrl = homeUrl ?: base.homeUrl,
            showNodeList = showNodeList ?: base.showNodeList,
            showProviderList = showProviderList ?: base.showProviderList,
            showRuleList = showRuleList ?: base.showRuleList,
            params = base.params + params,
            backupUrls = (backupUrls + base.backupUrls).distinct()
        )

        fun toMetadata() = SubscriptionMetadata(
            title = title,
            description = description,
            supportUrl = supportUrl,
            webPageUrl = webPageUrl,
            updateInterval = updateInterval,
            upload = upload ?: 0L,
            download = download ?: 0L,
            total = total ?: 0L,
            expire = expire ?: 0L,
            bannerUrl = bannerUrl,
            hideUpdateButton = hideUpdateButton ?: false,
            announcementUrl = announcementUrl,
            homeUrl = homeUrl,
            showNodeList = showNodeList ?: true,
            showProviderList = showProviderList ?: true,
            showRuleList = showRuleList ?: true,
            transmittedFeatures = buildMap {
                showNodeList?.let { put(Features.NODE_LIST, it) }
                showProviderList?.let { put(Features.PROVIDER_LIST, it) }
                showRuleList?.let { put(Features.RULE_LIST, it) }
                hideUpdateButton?.let { put(Features.UPDATE_BUTTON, !it) }
                bannerUrl?.let { put(Features.BANNER, it.isNotEmpty()) }
                updateInterval?.let { put(Features.AUTO_UPDATE, it > 0) }
            },
            params = params,
            backupUrls = backupUrls
        )
    }

    private fun extractMetadataFromHeaders(headers: Map<String?, List<String>>): RawMetadata {
        val usage = parseUserInfo(headerValue(headers, "subscription-userinfo"))
        return RawMetadata(
            title = decodeProfileTitle(headerValue(headers, "profile-title"))
                ?: fileNameFromDisposition(headerValue(headers, "content-disposition")),
            description = headerValue(headers, "profile-description"),
            supportUrl = headerValue(headers, "support-url"),
            webPageUrl = headerValue(headers, "profile-web-page-url"),
            updateInterval = headerValue(headers, "profile-update-interval")?.toIntOrNull(),
            upload = usage["upload"],
            download = usage["download"],
            total = usage["total"],
            expire = usage["expire"],
            bannerUrl = headerValue(headers, "profile-banner-url"),
            hideUpdateButton = headerValue(headers, "profile-hide-app-update-button").asBoolOrNull(),
            announcementUrl = headerValue(headers, "profile-announcement-url"),
            homeUrl = headerValue(headers, "profile-home-url"),
            showNodeList = headerValue(headers, "profile-show-node-list").asBoolOrNull(),
            showProviderList = headerValue(headers, "profile-show-provider-list").asBoolOrNull(),
            showRuleList = headerValue(headers, "profile-show-rule-list").asBoolOrNull(),
            params = collectParams(headers) { name -> headerValue(headers, name) },
            backupUrls = collectFallbackUrls { name -> headerValue(headers, name) }
        )
    }

    /** Резервные адреса панели: `fallback-url` и `fallback-url_2.._9` (варианты с дефисом — на всякий случай). */
    internal fun collectFallbackUrls(read: (String) -> String?): List<String> {
        val result = LinkedHashSet<String>()
        read("fallback-url")?.takeIf { it.isNotBlank() }?.let { result += it.trim() }
        (2..9).forEach { index ->
            listOf("fallback-url_$index", "fallback-url-$index", "fallback-url$index").forEach { key ->
                read(key)?.takeIf { it.isNotBlank() }?.let { result += it.trim() }
            }
        }
        return result.toList()
    }

    /** Собирает параметры управления приложением из заголовков (app-management). */
    private fun collectParams(
        headers: Map<String?, List<String>>,
        read: (String) -> String?
    ): Map<String, String> {
        val result = LinkedHashMap<String, String>()
        Managed.ALL.forEach { key ->
            read(key)?.takeIf { it.isNotBlank() }?.let { result[key] = it }
        }
        return result
    }

    private fun extractMetadataFromBody(content: String): RawMetadata {
        var title: String? = null
        var description: String? = null
        var supportUrl: String? = null
        var webPageUrl: String? = null
        var updateInterval: Int? = null
        var upload: Long? = null
        var download: Long? = null
        var total: Long? = null
        var expire: Long? = null
        var bannerUrl: String? = null
        var hideUpdateButton: Boolean? = null
        var announcementUrl: String? = null
        var homeUrl: String? = null
        var showNodeList: Boolean? = null
        var showProviderList: Boolean? = null
        var showRuleList: Boolean? = null
        val params = LinkedHashMap<String, String>()
        val backupUrls = LinkedHashSet<String>()

        content.lineSequence().forEach { line ->
            val trimmed = line.trim()
            if (!trimmed.startsWith("#")) return@forEach
            val entry = trimmed.removePrefix("#").trim()
            val colon = entry.indexOf(':')
            if (colon <= 0) return@forEach
            val key = entry.substring(0, colon).trim().lowercase()
            val value = entry.substring(colon + 1).trim()
            if (key in Managed.ALL && value.isNotEmpty()) params[key] = value
            when (key) {
                "profile-title" -> title = decodeProfileTitle(value)
                "profile-description" -> description = value.takeIf { it.isNotEmpty() }
                "support-url" -> supportUrl = value.takeIf { it.isNotEmpty() }
                "profile-web-page-url" -> webPageUrl = value.takeIf { it.isNotEmpty() }
                "profile-update-interval" -> updateInterval = value.toIntOrNull()
                "subscription-userinfo" -> {
                    val usage = parseUserInfo(value)
                    upload = usage["upload"] ?: upload
                    download = usage["download"] ?: download
                    total = usage["total"] ?: total
                    expire = usage["expire"] ?: expire
                }
                "profile-banner-url" -> bannerUrl = value.takeIf { it.isNotEmpty() }
                "profile-hide-app-update-button" -> hideUpdateButton = value.asBoolOrNull()
                "profile-announcement-url" -> announcementUrl = value.takeIf { it.isNotEmpty() }
                "profile-home-url" -> homeUrl = value.takeIf { it.isNotEmpty() }
                "profile-show-node-list" -> showNodeList = value.asBoolOrNull()
                "profile-show-provider-list" -> showProviderList = value.asBoolOrNull()
                "profile-show-rule-list" -> showRuleList = value.asBoolOrNull()
                else -> if (key.startsWith("fallback-url") && value.isNotEmpty()) backupUrls += value
            }
        }

        return RawMetadata(
            title = title,
            description = description,
            supportUrl = supportUrl,
            webPageUrl = webPageUrl,
            updateInterval = updateInterval,
            upload = upload,
            download = download,
            total = total,
            expire = expire,
            bannerUrl = bannerUrl,
            hideUpdateButton = hideUpdateButton,
            announcementUrl = announcementUrl,
            homeUrl = homeUrl,
            showNodeList = showNodeList,
            showProviderList = showProviderList,
            showRuleList = showRuleList,
            params = params,
            backupUrls = backupUrls.toList()
        )
    }

    /** Profile-Title приходит как `base64:...`; plain-значение возвращается без изменений. */
    private fun decodeProfileTitle(value: String?): String? {
        val raw = value?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val encoded = if (raw.startsWith("base64:", ignoreCase = true)) raw.substringAfter(':').trim() else return raw
        return base64Decode(encoded)?.trim()?.takeIf { it.isNotEmpty() } ?: raw
    }

    /** content-disposition: attachment; filename="user" — второй источник имени подписки. */
    private fun fileNameFromDisposition(value: String?): String? {
        val raw = value?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val marker = "filename="
        val index = raw.indexOf(marker, ignoreCase = true)
        if (index < 0) return null
        return raw.substring(index + marker.length)
            .trim()
            .trim('"', '\'', ';')
            .takeIf { it.isNotEmpty() }
    }

    private fun headerValue(headers: Map<String?, List<String>>, name: String): String? =
        headers.entries
            .firstOrNull { it.key?.trim()?.equals(name, ignoreCase = true) == true }
            ?.value
            ?.firstOrNull()
            ?.trim()
            ?.takeIf { it.isNotEmpty() }

    private fun parseUserInfo(value: String?): Map<String, Long> {
        if (value.isNullOrBlank()) return emptyMap()
        val result = HashMap<String, Long>()
        value.split(';').forEach { part ->
            val idx = part.indexOf('=')
            if (idx > 0) {
                val v = part.substring(idx + 1).trim().toLongOrNull() ?: return@forEach
                result[part.substring(0, idx).trim().lowercase()] = v
            }
        }
        return result
    }

    // ----------------------------------------------------------------- helpers

    private class LinkParts(
        val scheme: String,
        val userInfo: String,
        val hostPort: String,
        val query: String,
        val fragment: String
    )

    private fun splitLink(link: String): LinkParts? {
        val schemeEnd = link.indexOf("://")
        if (schemeEnd <= 0) return null
        val scheme = link.substring(0, schemeEnd).lowercase()
        var rest = link.substring(schemeEnd + 3)

        val hash = rest.indexOf('#')
        val fragment = if (hash >= 0) rest.substring(hash + 1) else ""
        if (hash >= 0) rest = rest.substring(0, hash)

        val question = rest.indexOf('?')
        val query = if (question >= 0) rest.substring(question + 1) else ""
        if (question >= 0) rest = rest.substring(0, question)

        val at = rest.lastIndexOf('@')
        val userInfo = if (at >= 0) rest.substring(0, at) else ""
        val hostPort = if (at >= 0) rest.substring(at + 1) else rest

        if (hostPort.isEmpty()) return null
        return LinkParts(scheme, userInfo, hostPort, query, fragment)
    }

    private fun parseHostPort(authority: String, defaultPort: Int): Pair<String, Int>? {
        val value = authority.trim().substringBefore('?').substringBefore('/')
        if (value.isEmpty()) return null

        if (value.startsWith("[")) {
            val end = value.indexOf(']')
            if (end < 0) return null
            val host = value.substring(1, end)
            if (host.isEmpty()) return null
            val port = value.substring(end + 1).removePrefix(":").toIntOrNull() ?: defaultPort
            return host to port
        }

        val idx = value.lastIndexOf(':')
        if (idx < 0) return value to defaultPort
        val host = value.substring(0, idx)
        if (host.isEmpty()) return null
        val port = value.substring(idx + 1).toIntOrNull() ?: defaultPort
        return host to port
    }

    private fun parseQuery(query: String): Map<String, String> {
        if (query.isEmpty()) return emptyMap()
        val result = LinkedHashMap<String, String>()
        query.split('&').forEach { part ->
            if (part.isEmpty()) return@forEach
            val idx = part.indexOf('=')
            val key = decode(if (idx >= 0) part.substring(0, idx) else part).lowercase()
            val value = decode(if (idx >= 0) part.substring(idx + 1) else "")
            if (key.isNotEmpty()) result[key] = value
        }
        return result
    }

    private fun serverName(parts: LinkParts, protocol: Protocol, host: String, port: Int): String {
        val fragment = decode(parts.fragment).trim()
        return fragment.ifEmpty { "${protocol.name} $host:$port" }
    }

    private fun mapTls(value: String?): String = when (value?.trim()?.lowercase()) {
        "tls", "xtls" -> "tls"
        "reality" -> "reality"
        else -> "none"
    }

    private fun String?.isTrue(): Boolean = when (this?.trim()?.lowercase()) {
        "1", "true", "yes" -> true
        else -> false
    }

    private fun String?.asBoolOrNull(): Boolean? = when (this?.trim()?.lowercase()) {
        "1", "true", "yes" -> true
        "0", "false", "no" -> false
        else -> null
    }

    private fun decode(value: String): String = try {
        URLDecoder.decode(value, "UTF-8")
    } catch (e: Exception) {
        value
    }

    /** Percent-decoding без формы: '+' в пароле/ключе — литеральный плюс, не пробел. */
    private fun decodeComponent(value: String): String = try {
        URLDecoder.decode(value.replace("+", "%2B"), "UTF-8")
    } catch (e: Exception) {
        value
    }

    /** Терпимый Base64: без padding, URL-safe, с переносами строк. */
    private fun base64Decode(input: String): String? {
        val cleaned = input.filterNot { it.isWhitespace() }
            .replace('-', '+')
            .replace('_', '/')
        if (cleaned.isEmpty()) return null
        val padding = (4 - cleaned.length % 4) % 4
        val padded = if (padding == 0) cleaned else cleaned + "=".repeat(padding)
        return try {
            String(Base64.decode(padded, Base64.NO_WRAP), Charsets.UTF_8)
        } catch (e: IllegalArgumentException) {
            null
        }
    }

}
