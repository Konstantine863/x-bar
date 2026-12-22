package com.xrayclient.app.core

import com.xrayclient.app.model.Managed
import com.xrayclient.app.model.Protocol
import com.xrayclient.app.model.Provider
import com.xrayclient.app.model.Server
import com.xrayclient.app.util.AppLog
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

private const val DEFAULT_SOCKS_PORT = 10808
private const val DEFAULT_HTTP_PORT = 10809
private const val TAG = "XrayConfig"

/** Параметры подписки, которые теперь поддерживаются локальными настройками. */
private const val PARAM_SNIFFING = "sniffing-enable"
private const val PARAM_DNS_JSON = "dns-from-json-enable"

/** Значения фрагментирования по умолчанию (совпадают с локальными настройками). */
private const val DEFAULT_FRAGMENT_PACKETS = "tlshello"
private const val DEFAULT_FRAGMENT_LENGTH = "100-200"
private const val DEFAULT_FRAGMENT_INTERVAL = "10-20"

/** Допустимые значения из подписки: числа/диапазоны и спецрежимы packets. */
private val FRAGMENT_RANGE = Regex("""^\d{1,4}(?:-\d{1,4})?$""")
private val FRAGMENT_PACKETS_VALUE = Regex("""^(?:\d{1,3}(?:-\d{1,3})?|tlshello|all)$""")

/** Тег outbound'а с фрагментацией TLS-handshake (XRAY client). */
private const val FRAGMENT_TAG = "fragment"

/** Протоколы, к outbound'ам которых имеет смысл применять mux подписки. */
private val MUX_PROTOCOLS = setOf("vless", "vmess", "trojan", "shadowsocks", "socks")

/** Аутбаунды без проксирования: к ним fragment/dialerProxy не применяем. */
private val NON_PROXY_PROTOCOLS = setOf("freedom", "blackhole", "dns")
private val MUX_QUIC_VALUES = setOf("reject", "allow", "skip")

/**
 * Локальные настройки туннеля (DataStore). Применяются как значения по умолчанию:
 * если подписка передала тот же параметр, выигрывает подписка.
 */
data class XraySettings(
    val socksPort: Int = DEFAULT_SOCKS_PORT,
    val httpInbound: Boolean = false,
    val httpPort: Int = DEFAULT_HTTP_PORT,
    val sniffing: Boolean = true,
    val fragment: Boolean = false,
    val dnsLocal: Boolean = false,
    val dnsJson: Boolean = true,
    val dnsIp: String = "8.8.8.8",
    val dnsPort: Int = 10853,
    val dnsDoh: String = "https://dns.google/dns-query",
    val mux: Boolean = true,
    val muxTcp: Int = 8,
    val muxXudp: Int = 8,
    val muxQuic: String = "skip",
    val lan: Boolean = false,
    val perAppMode: String = "off",
    val perAppList: Set<String> = emptySet(),
    val perAppVpnList: Set<String> = emptySet(),
    val perAppDirectList: Set<String> = emptySet(),
    val socksAuth: Boolean = false,
    val socksUser: String = "",
    val socksPass: String = "",
    val routingUa: String = "chrome-android",
    val fragmentPackets: String = DEFAULT_FRAGMENT_PACKETS,
    val fragmentLength: String = DEFAULT_FRAGMENT_LENGTH,
    val fragmentInterval: String = DEFAULT_FRAGMENT_INTERVAL
)

/** Итоговые параметры fragment-аутбаунда (подписка приоритетнее локальных). */
data class FragmentConfig(
    val packets: String = DEFAULT_FRAGMENT_PACKETS,
    val length: String = DEFAULT_FRAGMENT_LENGTH,
    val interval: String = DEFAULT_FRAGMENT_INTERVAL
)

/**
 * Собирает JSON-конфигурацию для xray-core.
 */
object XrayCore {

    /**
     * Переписывает порт socks-inbound в готовом конфиге подписки:
     * нужно, когда рядом с основным туннелем поднимается замерочный экземпляр ядра.
     */
    fun withSocksPort(config: String, port: Int): String = try {
        val root = Json.parseToJsonElement(config) as? JsonObject ?: return config
        val inbounds = root["inbounds"] as? kotlinx.serialization.json.JsonArray ?: return config
        val rewritten = inbounds.map { element ->
            val inbound = element as? JsonObject ?: return@map element
            if ((inbound["protocol"] as? kotlinx.serialization.json.JsonPrimitive)?.content != "socks") {
                return@map element
            }
            JsonObject(inbound.toMutableMap().apply {
                put("port", kotlinx.serialization.json.JsonPrimitive(port))
            })
        }
        JsonObject(root.toMutableMap().apply {
            put("inbounds", kotlinx.serialization.json.JsonArray(rewritten))
        }).toString()
    } catch (t: Throwable) {
        AppLog.e(TAG, "[CONFIG] не удалось переписать порт socks на $port", t)
        config
    }

    /**
     * Конфиги панели часто приходят без секции stats — без неё счётчики трафика пустые.
     * Добавляем stats и policy со статистикой аутбаундов, если их нет.
     */
    fun ensureStats(json: String): String {
        return try {
            val root = Json.parseToJsonElement(json) as? JsonObject ?: return json
            val out = root.toMutableMap()
            if (out["stats"] !is JsonObject) out["stats"] = buildJsonObject { }
            val policy = (out["policy"] as? JsonObject)?.toMutableMap() ?: mutableMapOf()
            val system = (policy["system"] as? JsonObject)?.toMutableMap() ?: mutableMapOf()
            if (system["statsOutboundUplink"] !is JsonPrimitive) system["statsOutboundUplink"] = JsonPrimitive(true)
            if (system["statsOutboundDownlink"] !is JsonPrimitive) system["statsOutboundDownlink"] = JsonPrimitive(true)
            policy["system"] = JsonObject(system)
            out["policy"] = JsonObject(policy)
            AppLog.d(TAG, "[PARAM] stats/policy добавлены для подсчёта трафика")
            JsonObject(out).toString()
        } catch (e: Exception) {
            AppLog.w(TAG, "[PARAM] ensureStats: ${e.message}")
            json
        }
    }

    /**
     * Mux из параметров подписки: добавляет блок mux прокси-аутбаундам готового конфига
     * (в т.ч. кастомного и группового). Без параметра/с выключенным флагом — no-op.
     */
    fun applyMux(
        json: String,
        provider: Provider?,
        muxEnabled: Boolean = true,
        muxTcp: Int = 8,
        muxXudp: Int = 8,
        muxQuic: String = "skip"
    ): String {
        // Подписка приоритетнее; если параметра нет — настройки, затем дефолт.
        val fromSubscription = provider != null && provider.isParamEnabled(Managed.MUX_ENABLE)
        val enabled = if (fromSubscription && provider != null) {
            provider.paramBool(Managed.MUX_ENABLE)
        } else {
            muxEnabled
        }
        if (!enabled) {
            AppLog.d(TAG, "[MUX] выключен (${if (fromSubscription) "параметр подписки" else "настройки"})")
            return json
        }
        val concurrency = (provider?.param(Managed.MUX_TCP)?.toIntOrNull()?.takeIf { it > 0 }) ?: muxTcp
        val xudpConcurrency = (provider?.param(Managed.MUX_XUDP)?.toIntOrNull()?.takeIf { it > 0 }) ?: muxXudp
        val quicRaw = (provider?.param(Managed.MUX_QUIC) ?: muxQuic).trim().lowercase()
        val xudpProxyUDP443 = when (quicRaw) {
            in MUX_QUIC_VALUES -> quicRaw
            // UI может слать "accept" — в xray это "allow".
            "accept" -> "allow"
            else -> {
                AppLog.w(TAG, "[MUX] mux-quic='$quicRaw' неизвестен, использую skip")
                "skip"
            }
        }
        return try {
            val root = Json.parseToJsonElement(json) as? JsonObject ?: return json
            val outbounds = root["outbounds"] as? JsonArray ?: return json
            var applied = 0
            var skippedXhttp = 0
            val rewritten = outbounds.map { element ->
                val outbound = element as? JsonObject ?: return@map element
                val protocol = (outbound["protocol"] as? JsonPrimitive)?.content?.lowercase()
                if (protocol == null || protocol !in MUX_PROTOCOLS) return@map element
                if (outbound["mux"] is JsonObject) return@map element
                val network = ((outbound["streamSettings"] as? JsonObject)?.get("network") as? JsonPrimitive)?.content?.lowercase()
                if (network == "xhttp" || network == "splithttp") {
                    skippedXhttp++
                    return@map element
                }
                val mux = buildJsonObject {
                    put("enabled", true)
                    put("concurrency", concurrency)
                    put("xudpConcurrency", xudpConcurrency)
                    put("xudpProxyUDP443", xudpProxyUDP443)
                }
                applied++
                JsonObject(outbound.toMutableMap().apply { put("mux", mux) })
            }
            if (applied == 0) {
                if (skippedXhttp > 0) AppLog.i(TAG, "[MUX] XHTTP-аутбаунды без mux: $skippedXhttp")
                AppLog.w(TAG, "[MUX] в конфиге нет прокси-аутбаундов, пропуск")
                return json
            }
            AppLog.i(
                TAG,
                "[MUX] enabled=true, concurrency=$concurrency, xudp=$xudpConcurrency, " +
                    "quic=$xudpProxyUDP443 (аутбаундов: $applied, XHTTP без mux: $skippedXhttp)"
            )
            JsonObject(root.toMutableMap().apply {
                put("outbounds", JsonArray(rewritten))
            }).toString()
        } catch (t: Throwable) {
            AppLog.e(TAG, "[PARAM] mux не применён, конфиг оставлен как есть", t)
            json
        }
    }

    /**
     * Логин/пароль локального SOCKS: socks-auth-mode подписки приоритетнее настроек.
     * Пустая пара — inbound без авторизации (локальный SOCKS нужен tun2socks).
     */
    fun resolveSocksAuth(provider: Provider?, settings: XraySettings): Pair<String, String> {
        if (provider != null && provider.isParamEnabled(Managed.SOCKS_AUTH_MODE)) {
            val mode = provider.param(Managed.SOCKS_AUTH_MODE)?.trim()?.lowercase().orEmpty()
            if (mode == "manual") {
                val user = provider.param(Managed.SOCKS_AUTH_USER).orEmpty()
                val pass = provider.param(Managed.SOCKS_AUTH_PASSWORD).orEmpty()
                if (user.isEmpty()) {
                    AppLog.w(TAG, "[PARAM] socks-auth-mode=manual, но socks-auth-user пуст — оставляю noauth")
                } else {
                    AppLog.i(TAG, "[PARAM] socks-auth-mode=manual: SOCKS с паролем, user='$user'")
                    return user to pass
                }
            } else if (mode == "disable") {
                AppLog.i(TAG, "[PARAM] socks-auth-mode=disable игнорирован: локальный SOCKS нужен туннелю, оставляю noauth")
            } else {
                AppLog.i(TAG, "[PARAM] socks-auth-mode=$mode -> noauth")
            }
            return "" to ""
        }
        if (settings.socksAuth && settings.socksUser.isNotEmpty()) {
            AppLog.i(TAG, "[INBOUND] socks-auth из настроек: user='${settings.socksUser}'")
            return settings.socksUser to settings.socksPass
        }
        AppLog.d(TAG, "[INBOUND] socks без авторизации")
        return "" to ""
    }

    /** Применяет логин/пароль к socks-inbound; пустой user — noauth. */
    fun applySocksAuth(json: String, user: String, pass: String): String {
        val manual = user.isNotEmpty()
        return try {
            val root = Json.parseToJsonElement(json) as? JsonObject ?: return json
            val inbounds = root["inbounds"] as? JsonArray ?: return json
            var applied = 0
            val rewritten = inbounds.map { element ->
                val inbound = element as? JsonObject ?: return@map element
                if ((inbound["protocol"] as? JsonPrimitive)?.content != "socks") return@map element
                val settings = buildJsonObject {
                    if (manual) {
                        put("auth", "password")
                        put("accounts", buildJsonArray {
                            add(buildJsonObject {
                                put("user", user)
                                put("pass", pass)
                            })
                        })
                    } else {
                        put("auth", "noauth")
                    }
                    put("udp", true)
                    put("ip", "127.0.0.1")
                }
                applied++
                JsonObject(inbound.toMutableMap().apply { put("settings", settings) })
            }
            if (applied == 0) {
                AppLog.w(TAG, "[INBOUND] socks-inbound не найден, авторизация не применена")
                return json
            }
            AppLog.i(
                TAG,
                if (manual) "[INBOUND] socks auth=password, user='$user' (inbound'ов: $applied)"
                else "[INBOUND] socks auth=noauth (inbound'ов: $applied)"
            )
            JsonObject(root.toMutableMap().apply {
                put("inbounds", JsonArray(rewritten))
            }).toString()
        } catch (t: Throwable) {
            AppLog.e(TAG, "[PARAM] socks-auth не применён, конфиг оставлен как есть", t)
            json
        }
    }

    /**
     * Добавляет локальные настройки в готовый конфиг (в т.ч. подписки): socks-порт,
     * HTTP-inbound, sniffing, DNS-блок, fragment-аутбаунд. Идемпотентна.
     */
    fun applyLocalSettings(json: String, settings: XraySettings, provider: Provider? = null): String {
        // Подписка приоритетнее: её sniffing-enable / dns-from-json-enable перебивают настройки.
        val sniff = if (provider != null && provider.isParamEnabled(PARAM_SNIFFING)) {
            provider.paramBool(PARAM_SNIFFING)
        } else {
            settings.sniffing
        }
        val dnsJson = if (provider != null && provider.isParamEnabled(PARAM_DNS_JSON)) {
            provider.paramBool(PARAM_DNS_JSON)
        } else {
            settings.dnsJson
        }
        return try {
            var root = Json.parseToJsonElement(json) as? JsonObject ?: return json
            root = rewriteSocksInbound(root, settings.socksPort)
            // Один порт на два inbound'а — xray не поднимется; HTTP-inbound в этом случае пропускаем.
            val httpInbound = settings.httpInbound && settings.httpPort != settings.socksPort
            if (settings.httpInbound && !httpInbound) {
                AppLog.w(TAG, "[INBOUND] http-порт совпал с socks-портом ${settings.socksPort}, HTTP-inbound пропущен")
            }
            root = withHttpInbound(root, httpInbound, settings.httpPort, sniff)
            if (sniff) root = withSniffing(root)
            if (!dnsJson && settings.dnsLocal) root = withDns(root, settings)
            val fragment = resolveFragmentConfig(settings, provider)
            if (fragment != null) root = withFragment(root, fragment)
            root.toString()
        } catch (t: Throwable) {
            AppLog.e(TAG, "[PARAM] локальные настройки не применены, конфиг оставлен как есть", t)
            json
        }
    }

    /** Порт socks-inbound должен совпадать с hev.yaml, иначе туннель не поднимется. */
    private fun rewriteSocksInbound(root: JsonObject, port: Int): JsonObject {
        val inbounds = root["inbounds"] as? JsonArray ?: return root
        var found = false
        val rewritten = inbounds.map { element ->
            val inbound = element as? JsonObject ?: return@map element
            if ((inbound["protocol"] as? JsonPrimitive)?.content != "socks") return@map element
            found = true
            JsonObject(inbound.toMutableMap().apply { put("port", JsonPrimitive(port)) })
        }
        return if (found) {
            AppLog.i(TAG, "[INBOUND] socks-inbound 127.0.0.1:$port")
            JsonObject(root.toMutableMap().apply { put("inbounds", JsonArray(rewritten)) })
        } else {
            AppLog.w(TAG, "[INBOUND] socks-inbound не найден в конфиге, добавляю 127.0.0.1:$port")
            val socks = buildJsonObject {
                put("tag", "socks-in")
                put("listen", "127.0.0.1")
                put("port", port)
                put("protocol", "socks")
                put("settings", buildJsonObject {
                    put("auth", "noauth")
                    put("udp", true)
                    put("ip", "127.0.0.1")
                })
            }
            JsonObject(root.toMutableMap().apply { put("inbounds", JsonArray(rewritten + socks)) })
        }
    }

    private fun withHttpInbound(root: JsonObject, enabled: Boolean, port: Int, sniff: Boolean): JsonObject {
        val inbounds = root["inbounds"] as? JsonArray ?: return root
        val withoutHttp = inbounds.filterNot { tagOf(it) == "http-in" }
        var result = root
        if (withoutHttp.size != inbounds.size) {
            result = JsonObject(root.toMutableMap().apply { put("inbounds", JsonArray(withoutHttp)) })
            if (!enabled) AppLog.i(TAG, "[INBOUND] http-inbound убран из конфига")
        }
        if (!enabled) return result
        val httpIn = buildJsonObject {
            put("tag", "http-in")
            put("listen", "127.0.0.1")
            put("port", port)
            put("protocol", "http")
            put("settings", buildJsonObject { put("allowTransparent", false) })
            if (sniff) put("sniffing", sniffingObject())
        }
        AppLog.i(TAG, "[INBOUND] http-inbound 127.0.0.1:$port")
        val list = (result["inbounds"] as? JsonArray ?: JsonArray(emptyList())) + httpIn
        return JsonObject(result.toMutableMap().apply { put("inbounds", JsonArray(list)) })
    }

    private fun withSniffing(root: JsonObject): JsonObject {
        val inbounds = root["inbounds"] as? JsonArray ?: return root
        var changed = 0
        val rewritten = inbounds.map { element ->
            val inbound = element as? JsonObject ?: return@map element
            // sniffing из подписки не перетираем
            if (inbound["sniffing"] is JsonObject) return@map element
            changed++
            JsonObject(inbound.toMutableMap().apply { put("sniffing", sniffingObject()) })
        }
        if (changed > 0) {
            AppLog.i(TAG, "[SNIFF] sniffing включён для $changed inbound'ов (http/tls/quic, routeOnly)")
            return JsonObject(root.toMutableMap().apply { put("inbounds", JsonArray(rewritten)) })
        }
        AppLog.d(TAG, "[SNIFF] sniffing уже задан конфигом подписки")
        return root
    }

    private fun sniffingObject(): JsonObject = buildJsonObject {
        put("enabled", true)
        put("destOverride", buildJsonArray {
            add("http")
            add("tls")
            add("quic")
        })
        put("routeOnly", true)
    }

    /** Локальный DNS: dns-json выключен, dns-local включён. */
    private fun withDns(root: JsonObject, settings: XraySettings): JsonObject {
        val servers = buildJsonArray {
            add(JsonPrimitive(settings.dnsIp))
            if (settings.dnsDoh.isNotBlank()) add(JsonPrimitive(settings.dnsDoh))
        }
        AppLog.i(
            TAG,
            "[DNS] dns-local: серверы=[${settings.dnsIp}${if (settings.dnsDoh.isNotBlank()) ", doh" else ""}], " +
                "dns-port=${settings.dnsPort} (DNS-листенер не поднимается: tun2socks не перехватывает DNS)"
        )
        return JsonObject(root.toMutableMap().apply {
            put("dns", buildJsonObject { put("servers", servers) })
        })
    }

    /**
     * Фрагментирование включается локальной настройкой или приходит из подписки
     * (fragmentation-enable). Параметры подписки приоритетнее локальных; битые
     * значения подписки игнорируются, чтобы не сломать конфиг ядра.
     */
    internal fun resolveFragmentConfig(settings: XraySettings, provider: Provider?): FragmentConfig? {
        val fromSubscription = provider != null &&
            provider.isParamEnabled(Managed.FRAGMENTATION_ENABLE) &&
            provider.paramBool(Managed.FRAGMENTATION_ENABLE)
        if (!settings.fragment && !fromSubscription) return null
        return FragmentConfig(
            packets = fragmentValue(
                provider?.param(Managed.FRAGMENTATION_PACKETS),
                settings.fragmentPackets,
                FRAGMENT_PACKETS_VALUE,
                DEFAULT_FRAGMENT_PACKETS
            ),
            length = fragmentValue(
                provider?.param(Managed.FRAGMENTATION_LENGTH),
                settings.fragmentLength,
                FRAGMENT_RANGE,
                DEFAULT_FRAGMENT_LENGTH
            ),
            interval = fragmentValue(
                provider?.param(Managed.FRAGMENTATION_INTERVAL),
                settings.fragmentInterval,
                FRAGMENT_RANGE,
                DEFAULT_FRAGMENT_INTERVAL
            )
        )
    }

    /** Значение из подписки, если оно непустое и проходит проверку формата; иначе локальное. */
    private fun fragmentValue(raw: String?, local: String, allowed: Regex, fallback: String): String {
        val trimmed = raw?.trim()
        if (trimmed != null && trimmed.length <= 64 && allowed.matches(trimmed)) return trimmed
        val localValue = local.trim()
        return if (allowed.matches(localValue)) localValue else fallback
    }

    /**
     * Fragment (анти-DPI): freedom-аутбаунд с фрагментацией TLS-handshake подключается
     * как dialerProxy в streamSettings.sockopt прокси-аутбаунтов. Через routing не направляем:
     * правило inbound → fragment пустило бы трафик напрямую, мимо прокси.
     */
    internal fun withFragment(root: JsonObject, config: FragmentConfig): JsonObject {
        val outbounds = root["outbounds"] as? JsonArray ?: return root
        val kept = outbounds.filterNot { tagOf(it) == FRAGMENT_TAG }
        var chained = 0
        val rewritten = kept.map { element ->
            val outbound = element as? JsonObject ?: return@map element
            val protocol = (outbound["protocol"] as? JsonPrimitive)?.content?.lowercase()
            if (protocol == null || protocol in NON_PROXY_PROTOCOLS) return@map element
            chained++
            val stream = (outbound["streamSettings"] as? JsonObject)?.toMutableMap() ?: mutableMapOf()
            val sockopt = (stream["sockopt"] as? JsonObject)?.toMutableMap() ?: mutableMapOf()
            sockopt["dialerProxy"] = JsonPrimitive(FRAGMENT_TAG)
            stream["sockopt"] = JsonObject(sockopt)
            JsonObject(outbound.toMutableMap().apply { put("streamSettings", JsonObject(stream)) })
        }
        if (chained == 0) {
            AppLog.w(TAG, "[FRAG] в конфиге нет прокси-аутбаундов, fragment не добавлен")
            return root
        }
        val fragment = buildJsonObject {
            put("tag", FRAGMENT_TAG)
            put("protocol", "freedom")
            put("settings", buildJsonObject {
                put("fragment", buildJsonObject {
                    put("packets", config.packets)
                    put("length", config.length)
                    put("interval", config.interval)
                })
            })
        }
        AppLog.i(
            TAG,
            "[FRAG] fragment-аутбаунд включён (" +
                "${config.packets} ${config.length}/${config.interval}), dialerProxy у $chained прокси"
        )
        return JsonObject(root.toMutableMap().apply { put("outbounds", JsonArray(rewritten + fragment)) })
    }

    private fun tagOf(element: kotlinx.serialization.json.JsonElement): String? =
        ((element as? JsonObject)?.get("tag") as? JsonPrimitive)?.content


    fun buildConfig(server: Server, socksPort: Int = DEFAULT_SOCKS_PORT): String {
        AppLog.d(
            TAG,
            "[CONFIG] старт сборки: protocol=${server.protocol}, network=${server.network}, " +
                "tls=${server.tls}, ${server.address}:${server.port}, socks-port=$socksPort"
        )
        return try {
            val json = buildJsonObject {
                put("log", buildJsonObject { put("loglevel", "warning") })
                put("stats", buildJsonObject {})
                put("policy", buildJsonObject {
                    put("system", buildJsonObject {
                        put("statsOutboundUplink", true)
                        put("statsOutboundDownlink", true)
                    })
                })
                put("inbounds", buildJsonArray {
                    add(buildJsonObject {
                        put("tag", "socks-in")
                        put("listen", "127.0.0.1")
                        put("port", socksPort)
                        put("protocol", "socks")
                        put("settings", buildJsonObject {
                            put("auth", "noauth")
                            put("udp", true)
                            put("ip", "127.0.0.1")
                        })
                    })
                })
                put("outbounds", buildJsonArray { add(buildOutbound(server)) })
            }.toString()
            AppLog.d(TAG, "[CONFIG] JSON собран (${json.length} символов)")
            json
        } catch (t: Throwable) {
            AppLog.e(TAG, "[CONFIG] ошибка сборки JSON", t)
            throw t
        }
    }

    /**
     * Один временный Xray на группу: отдельный SOCKS-inbound и outbound на каждый узел.
     * Позволяет замерить все узлы группы параллельно без запуска ядра на каждый узел.
     */
    fun buildMultiConfig(servers: List<Server>, ports: List<Int>): String {
        require(servers.isNotEmpty() && servers.size == ports.size) { "Пустой список узлов или портов" }
        return buildJsonObject {
            put("log", buildJsonObject { put("loglevel", "warning") })
            put("stats", buildJsonObject {})
            put("inbounds", buildJsonArray {
                servers.forEachIndexed { index, _ ->
                    add(buildJsonObject {
                        put("tag", "ping-in-$index")
                        put("listen", "127.0.0.1")
                        put("port", ports[index])
                        put("protocol", "socks")
                        put("settings", buildJsonObject {
                            put("auth", "noauth")
                            put("udp", true)
                            put("ip", "127.0.0.1")
                        })
                    })
                }
            })
            put("outbounds", buildJsonArray {
                servers.forEachIndexed { index, server ->
                    add(buildOutbound(server, "ping-out-$index"))
                }
            })
            put("routing", buildJsonObject {
                put("rules", buildJsonArray {
                    servers.indices.forEach { index ->
                        add(buildJsonObject {
                            put("type", "field")
                            put("inboundTag", buildJsonArray { add("ping-in-$index") })
                            put("outboundTag", "ping-out-$index")
                        })
                    }
                })
            })
        }.toString()
    }

    /**
     * Короткое описание балансировки из конфига подписки — для лога и проверки каскада линий.
     */
    fun describePanelBalancing(raw: String): String = runCatching {
        val root = Json.parseToJsonElement(raw).jsonObject
        val outbounds = (root["outbounds"] as? JsonArray).orEmpty()
            .mapNotNull { (it as? JsonObject)?.get("tag")?.let { t -> (t as? JsonPrimitive)?.content } }
        val routing = root["routing"] as? JsonObject
        val balancers = (routing?.get("balancers") as? JsonArray).orEmpty().mapNotNull { item ->
            val b = item as? JsonObject ?: return@mapNotNull null
            val tag = (b["tag"] as? JsonPrimitive)?.content ?: return@mapNotNull null
            val fallback = (b["fallbackTag"] as? JsonPrimitive)?.content ?: "-"
            val selectors = (b["selector"] as? JsonArray).orEmpty()
                .mapNotNull { (it as? JsonPrimitive)?.content }
            "$tag[${selectors.joinToString(",")}]->$fallback"
        }
        "outbounds=${outbounds.size} (${outbounds.take(6).joinToString(",")}…), balancers=${balancers.joinToString("; ").ifBlank { "-" }}"
    }.getOrElse { "разбор не удался: ${it.message}" }

    /**
     * Конфиг на группу узлов: xray сам балансирует между ними по задержке (leastPing + burstObservatory).
     * Нужен, если подписка не приложила готового конфига группы.
     */
    fun buildGroupConfig(group: String, nodes: List<Server>, socksPort: Int = DEFAULT_SOCKS_PORT): String {
        require(nodes.isNotEmpty()) { "Пустая группа: $group" }
        val tags = nodes.indices.map { "node-$it" }
        // Каскад линий: stable-link → white-link → cdn-link → остальные → block.
        val lowerNames = nodes.map { it.name.lowercase() }
        fun lineTags(prefix: String) =
            nodes.indices.filter { lowerNames[it].startsWith(prefix) }.map { tags[it] }
        val chain = buildList {
            listOf(
                "balancer_stable" to lineTags("stable-link"),
                "balancer_white" to lineTags("white-link"),
                "balancer_cdn" to lineTags("cdn-link")
            ).filter { it.second.isNotEmpty() }.forEach { add(it) }
            val used = flatMap { it.second }.toSet()
            val rest = tags.filter { it !in used }
            if (rest.isNotEmpty()) add("balancer_other" to rest)
        }
        val firstBalancer = chain.first().first
        AppLog.d(
            TAG,
            "[CONFIG] группа \"$group\": узлов=${nodes.size}, линии=${chain.joinToString("→") { it.first.removePrefix("balancer_") }}→block, socks-port=$socksPort"
        )
        return buildJsonObject {
            put("log", buildJsonObject { put("loglevel", "warning") })
            put("stats", buildJsonObject {})
            put("policy", buildJsonObject {
                put("system", buildJsonObject {
                    put("statsOutboundUplink", true)
                    put("statsOutboundDownlink", true)
                })
            })
            put("inbounds", buildJsonArray {
                add(buildJsonObject {
                    put("tag", "socks-in")
                    put("listen", "127.0.0.1")
                    put("port", socksPort)
                    put("protocol", "socks")
                    put("settings", buildJsonObject {
                        put("auth", "noauth")
                        put("udp", true)
                        put("ip", "127.0.0.1")
                    })
                })
            })
            put("outbounds", buildJsonArray {
                nodes.forEachIndexed { index, node -> add(buildOutbound(node, tags[index])) }
            })
            put("burstObservatory", buildJsonObject {
                put("subjectSelector", buildJsonArray { tags.forEach { add(it) } })
                put("pingConfig", buildJsonObject {
                    put("destination", "https://cp.cloudflare.com/generate_204")
                    put("connectivity", "https://cp.cloudflare.com/generate_204")
                    put("interval", "180s")
                    put("timeout", "5s")
                })
            })
            put("routing", buildJsonObject {
                put("balancers", buildJsonArray {
                    chain.forEachIndexed { index, (tag, selectorTags) ->
                        add(buildJsonObject {
                            put("tag", tag)
                            put("selector", buildJsonArray { selectorTags.forEach { add(it) } })
                            put("strategy", buildJsonObject { put("type", "leastPing") })
                            // Линия недоступна — уходим на следующую, последняя упирается в block.
                            put("fallbackTag", chain.getOrNull(index + 1)?.first ?: "block")
                        })
                    }
                })
                put("rules", buildJsonArray {
                    add(buildJsonObject {
                        put("type", "field")
                        put("inboundTag", buildJsonArray { add("socks-in") })
                        put("balancerTag", firstBalancer)
                    })
                })
            })
        }.toString()
    }

    private fun buildOutbound(server: Server, tag: String = "proxy"): JsonObject = buildJsonObject {
        put("tag", tag)
        put("protocol", when (server.protocol) {
            Protocol.VLESS -> "vless"
            Protocol.VMess -> "vmess"
            Protocol.Trojan -> "trojan"
            Protocol.Shadowsocks -> "shadowsocks"
            Protocol.Socks -> "socks"
            Protocol.Hysteria2 -> "hysteria"
            // AmneziaWG крутится нативным движком (amneziawg-go), в xray-конфиг не попадает.
            Protocol.AmneziaWG -> throw IllegalStateException("AmneziaWG собирается нативным движком, а не xray-core")
        })
        put("settings", when (server.protocol) {
            Protocol.VLESS, Protocol.VMess -> buildJsonObject {
                put("vnext", buildJsonArray {
                    add(buildJsonObject {
                        put("address", server.address)
                        put("port", server.port)
                        put("users", buildJsonArray {
                            add(buildJsonObject {
                                put("id", server.uuid)
                                if (server.protocol == Protocol.VMess) {
                                    put("alterId", server.alterId)
                                    put("security", "auto")
                                } else {
                                    put("encryption", "none")
                                    if (server.flow.isNotBlank()) put("flow", server.flow)
                                }
                            })
                        })
                    })
                })
            }

            Protocol.Trojan -> buildJsonObject {
                put("servers", buildJsonArray {
                    add(buildJsonObject {
                        put("address", server.address)
                        put("port", server.port)
                        put("password", server.password)
                    })
                })
            }

            Protocol.Shadowsocks -> buildJsonObject {
                put("servers", buildJsonArray {
                    add(buildJsonObject {
                        put("address", server.address)
                        put("port", server.port)
                        put("method", server.method)
                        put("password", server.password)
                    })
                })
            }

            Protocol.Socks -> buildJsonObject {
                put("servers", buildJsonArray {
                    add(buildJsonObject {
                        put("address", server.address)
                        put("port", server.port)
                        if (server.username.isNotBlank() || server.password.isNotBlank()) {
                            put("users", buildJsonArray {
                                add(buildJsonObject {
                                    put("user", server.username)
                                    put("pass", server.password)
                                })
                            })
                        }
                    })
                })
            }

            // HysteriaClientConfig: version обязан быть 2, auth живёт в транспорте.
            Protocol.Hysteria2 -> buildJsonObject {
                put("version", 2)
                put("address", server.address)
                put("port", server.port)
            }

            Protocol.AmneziaWG -> buildJsonObject { }
        })
        // поток из подписки (xray JSON) переносим как есть: там padding/host/extra, которые нельзя восстановить из URI
        put("streamSettings", rawStream(server) ?: buildStreamSettings(server))
    }

    private fun rawStream(server: Server): JsonObject? {
        if (server.streamJson.isBlank()) return null
        return runCatching {
            Json.parseToJsonElement(server.streamJson) as? JsonObject
        }.onFailure { AppLog.w(TAG, "[CONFIG] streamJson не разобран: ${it.message}") }.getOrNull()
    }

    private fun buildStreamSettings(server: Server): JsonObject = buildJsonObject {
        if (server.protocol == Protocol.Hysteria2) {
            put("network", "hysteria")
            // Транспорт hysteria без TLS не стартует (dialer: "tls config is nil").
            put("security", "tls")
            put("tlsSettings", buildJsonObject {
                put("serverName", server.sni.ifBlank { server.address })
                if (server.allowInsecure) put("allowInsecure", true)
                putAlpn(server.alpn.ifBlank { "h3" })
            })
            put("hysteriaSettings", buildJsonObject {
                put("version", 2)
                put("auth", server.password)
                put("udpIdleTimeout", 60)
            })
            // obfs hysteria2 = маска salamander поверх QUIC-UDP (finalmask).
            if (server.obfs.equals("salamander", ignoreCase = true) && server.obfsPassword.isNotBlank()) {
                put("finalmask", buildJsonObject {
                    put("udp", buildJsonArray {
                        add(buildJsonObject {
                            put("type", "salamander")
                            put("settings", buildJsonObject { put("password", server.obfsPassword) })
                        })
                    })
                })
            }
            return@buildJsonObject
        }

        val network = when (val n = server.network.lowercase()) {
            "h2" -> "http"
            "tcp", "ws", "grpc", "http", "xhttp" -> n
            else -> "tcp"
        }
        put("network", network)

        val security = when (server.tls.lowercase()) {
            "tls", "reality" -> server.tls.lowercase()
            else -> "none"
        }
        put("security", security)

        when (security) {
            "tls" -> put("tlsSettings", buildJsonObject {
                if (server.sni.isNotBlank()) put("serverName", server.sni)
                if (server.fingerprint.isNotBlank()) put("fingerprint", server.fingerprint)
                if (server.allowInsecure) put("allowInsecure", true)
                putAlpn(server.alpn)
            })

            "reality" -> put("realitySettings", buildJsonObject {
                if (server.sni.isNotBlank()) put("serverName", server.sni)
                if (server.fingerprint.isNotBlank()) put("fingerprint", server.fingerprint)
                if (server.publicKey.isNotBlank()) put("publicKey", server.publicKey)
                if (server.shortId.isNotBlank()) put("shortId", server.shortId)
            })
        }

        when (network) {
            "ws" -> put("wsSettings", buildJsonObject {
                put("path", server.path.ifBlank { "/" })
                if (server.host.isNotBlank()) {
                    put("headers", buildJsonObject { put("Host", server.host) })
                }
            })

            "grpc" -> put("grpcSettings", buildJsonObject {
                if (server.serviceName.isNotBlank()) put("serviceName", server.serviceName)
            })

            "xhttp" -> put("xhttpSettings", buildJsonObject {
                put("path", server.path.ifBlank { "/" })
                if (server.host.isNotBlank()) put("host", server.host)
            })

            "http" -> put("httpSettings", buildJsonObject {
                put("path", server.path.ifBlank { "/" })
                if (server.host.isNotBlank()) {
                    put("host", buildJsonArray { add(server.host) })
                }
            })
        }
    }

    private fun JsonObjectBuilder.putAlpn(alpn: String) {
        val values = alpn.split(',').map { it.trim() }.filter { it.isNotEmpty() }
        if (values.isNotEmpty()) {
            put("alpn", buildJsonArray { values.forEach { add(it) } })
        }
    }
}
