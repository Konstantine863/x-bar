package com.xrayclient.app.core

import com.xrayclient.app.util.AppLog
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import org.xrayrust.mobile.XrayCore
import org.xrayrust.mobile.XrayCoreException
import java.io.File
import java.net.InetSocketAddress
import java.net.Socket

private const val TAG = "RustXrayEngine"
private const val SOCKS_TIMEOUT_MS = 5000L

/** Преобразует растущие счётчики ядра в приращения между опросами. */
internal class TrafficDeltaCounter {
    private var previousUp = 0L
    private var previousDown = 0L

    fun consume(up: Long, down: Long): Pair<Long, Long> {
        val deltaUp = (up - previousUp).coerceAtLeast(0L)
        val deltaDown = (down - previousDown).coerceAtLeast(0L)
        previousUp = up
        previousDown = down
        return deltaUp to deltaDown
    }

    fun reset() {
        previousUp = 0L
        previousDown = 0L
    }
}

/** xray-rust-mobile 0.12.0: то же назначение, что у XrayEngine — SOCKS на localhost для tun2socks. */
class RustXrayEngine(private val socksPort: Int) : XrayCoreEngine {
    @Volatile private var core: XrayCore? = null
    @Volatile private var error: String? = null
    @Volatile private var trafficQueryCount = 0
    private val trafficDelta = TrafficDeltaCounter()

    @Synchronized
    override fun start(config: String, geoDir: String?): Boolean {
        AppLog.i(TAG, "[RUST] start: конфиг ${config.length} симв., geo=$geoDir")
        stop()
        error = null
        val startedAt = System.currentTimeMillis()
        return try {
            val effectiveConfig = adaptRustConfig(config)
            if (effectiveConfig !== config) AppLog.i(TAG, "[RUST] конфиг адаптирован под ограничения xray-rust")
            val created = XrayCore.create(configJson = effectiveConfig, geodataSearchDirectory = geoDir?.let(::File)?.takeIf { it.isDirectory })
            core = created
            created.start()
            val ready = awaitSocks(SOCKS_TIMEOUT_MS)
            if (!ready) {
                error = "Rust-ядро не открыло SOCKS 127.0.0.1:$socksPort за $SOCKS_TIMEOUT_MS мс"
                AppLog.e(TAG, "[RUST] $error")
                stop()
            }
            AppLog.i(TAG, "[RUST] start: готовность=$ready, прошло ${System.currentTimeMillis() - startedAt} мс")
            ready
        } catch (t: Throwable) {
            error = formatError(t)
            AppLog.e(TAG, "[RUST] не удалось запустить: $error", t)
            runCatching { core?.close() }.onFailure { AppLog.w(TAG, "[RUST] close после ошибки: ${it.message}") }
            core = null
            false
        }
    }

    @Synchronized
    override fun stop() {
        trafficDelta.reset()
        val current = core ?: return
        core = null
        runCatching { current.stop() }.onFailure { AppLog.w(TAG, "[RUST] stop: ${it.message}") }
        runCatching { current.close() }.onFailure { AppLog.w(TAG, "[RUST] close: ${it.message}") }
        AppLog.i(TAG, "[RUST] остановлено")
    }

    /** Учитываем завершённые и активные байты всех outbound'ов: счётчики должны только расти. */
    @Synchronized
    override fun traffic(): Pair<Long, Long> {
        val current = core ?: return 0L to 0L
        return try {
            val snapshot = current.outboundAccountingSnapshot()
            var totalUp = 0L
            var totalDown = 0L
            for (item in snapshot.outbounds) {
                totalUp += item.uplinkBytes + (item.activeUplinkBytes ?: 0L)
                totalDown += item.downlinkBytes + (item.activeDownlinkBytes ?: 0L)
            }
            val delta = trafficDelta.consume(totalUp, totalDown)
            if (++trafficQueryCount % 10 == 1) {
                AppLog.d(TAG, "[RUST] трафик: up=$totalUp, down=$totalDown, outbound=${snapshot.outbounds.size}, дельта=${delta.first}/${delta.second}")
            }
            delta
        } catch (t: Throwable) {
            AppLog.e(TAG, "[RUST] статистика недоступна: ${t.message}", t)
            0L to 0L
        }
    }

    override fun lastError(): String? = error

    override fun isRunning(): Boolean = core != null

    private fun formatError(t: Throwable): String {
        val raw = t.message?.trim()?.takeIf { it.isNotEmpty() } ?: t.javaClass.simpleName
        val code = (t as? XrayCoreException)?.code
        val prefix = if (code != null) "Rust-ядро (код $code): " else "Rust-ядро: "
        return prefix + summarizeRustError(raw).take(1500)
    }

    private fun awaitSocks(timeoutMs: Long): Boolean {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            if (core == null) return false
            val connected = runCatching {
                Socket().use { it.connect(InetSocketAddress("127.0.0.1", socksPort), 150) }
                true
            }.getOrDefault(false)
            if (connected) return true
            Thread.sleep(100)
        }
        return false
    }
}

/**
 * xray-rust требует отрицательный TCP mux.concurrency для VLESS Vision и XHTTP,
 * иначе отклоняет весь конфиг. Go-конфигуратор включает там обычный mux;
 * при выборке Rust отключаем только TCP-мультиплексирование, оставляя XUDP.
 * Также убираем поля DNS, которых нет в xray-rust 0.12 (detour, blockedDomains),
 * и заменяем нулевой baseline leastLoad минимальным положительным значением.
 */
internal fun adaptRustConfig(config: String): String {
    return try {
        val root = Json.parseToJsonElement(config) as? JsonObject ?: return config
        var updated = root
        var changed = false

        val outbounds = root["outbounds"] as? JsonArray
        if (outbounds != null) {
            var outboundsChanged = false
            val rewritten = outbounds.map { element ->
                val original = element as? JsonObject ?: return@map element
                var outbound = original
                var protocol = (outbound["protocol"] as? JsonPrimitive)?.contentOrNull?.lowercase()
                var stream = outbound["streamSettings"] as? JsonObject
                val network = (stream?.get("network") as? JsonPrimitive)?.contentOrNull?.lowercase()
                val settings = outbound["settings"] as? JsonObject
                val firstNode = (settings?.get("vnext") as? JsonArray)?.firstOrNull() as? JsonObject

                // Перенести устаревший верхнеуровневый sockopt туда, где его читает Rust.
                if (outbound.containsKey("sockopt")) {
                    val legacySockopt = outbound["sockopt"] as? JsonObject
                    val streamFields = stream?.toMutableMap() ?: mutableMapOf()
                    if (legacySockopt != null) {
                        val merged = legacySockopt.toMutableMap()
                        (streamFields["sockopt"] as? JsonObject)?.let(merged::putAll)
                        streamFields["sockopt"] = JsonObject(merged)
                    }
                    val fields = outbound.toMutableMap().apply {
                        remove("sockopt")
                        if (streamFields.isNotEmpty()) put("streamSettings", JsonObject(streamFields))
                    }
                    outbound = JsonObject(fields)
                    stream = outbound["streamSettings"] as? JsonObject
                }

                val mux = outbound["mux"] as? JsonObject
                if (mux != null && (mux["enabled"] as? JsonPrimitive)?.booleanOrNull == true) {
                    val concurrencyElement = mux["concurrency"]
                    val concurrency = (concurrencyElement as? JsonPrimitive)?.intOrNull
                    val needsRewrite = concurrencyElement == null || concurrency != null
                    if (needsRewrite && (concurrency ?: 0) >= 0) {
                        val firstUser = (firstNode?.get("users") as? JsonArray)?.firstOrNull() as? JsonObject
                        val flow = (firstUser?.get("flow") as? JsonPrimitive)?.contentOrNull
                        val vision = protocol == "vless" && !flow.isNullOrBlank()
                        if (vision || network in setOf("xhttp", "splithttp")) {
                            val updatedMux = JsonObject(mux.toMutableMap().apply { put("concurrency", JsonPrimitive(-1)) })
                            outbound = JsonObject(outbound.toMutableMap().apply { put("mux", updatedMux) })
                        }
                    }
                }

                if (outbound !== original) outboundsChanged = true
                outbound
            }
            if (outboundsChanged) {
                changed = true
                updated = JsonObject(updated.toMutableMap().apply { put("outbounds", JsonArray(rewritten)) })
            }
        }

        val dns = updated["dns"] as? JsonObject
        if (dns != null) {
            val dnsFields = dns.toMutableMap()
            var dnsChanged = dnsFields.remove("blockedDomains") != null
            val servers = dns["servers"] as? JsonArray
            if (servers != null) {
                var serversChanged = false
                val rewrittenServers = servers.map { element ->
                    val server = element as? JsonObject ?: return@map element
                    if (!server.containsKey("detour")) return@map element
                    serversChanged = true
                    JsonObject(server.toMutableMap().apply { remove("detour") })
                }
                if (serversChanged) {
                    dnsFields["servers"] = JsonArray(rewrittenServers)
                    dnsChanged = true
                }
            }
            if (dnsChanged) {
                changed = true
                updated = JsonObject(updated.toMutableMap().apply { put("dns", JsonObject(dnsFields)) })
            }
        }

        val routing = updated["routing"] as? JsonObject
        val balancers = routing?.get("balancers") as? JsonArray
        if (routing != null && balancers != null) {
            var balancersChanged = false
            val rewrittenBalancers = balancers.map { element ->
                val balancer = element as? JsonObject ?: return@map element
                val strategy = balancer["strategy"] as? JsonObject ?: return@map element
                if ((strategy["type"] as? JsonPrimitive)?.contentOrNull != "leastLoad") return@map element
                val settings = strategy["settings"] as? JsonObject ?: return@map element
                val baselines = settings["baselines"] as? JsonArray ?: return@map element
                var baselinesChanged = false
                val rewrittenBaselines = baselines.map { value ->
                    val text = (value as? JsonPrimitive)?.takeIf { it.isString }?.content ?: return@map value
                    if (RUST_ZERO_DURATION.matches(text)) {
                        baselinesChanged = true
                        JsonPrimitive("1ns")
                    } else value
                }
                if (!baselinesChanged) return@map element
                balancersChanged = true
                val newSettings = JsonObject(settings.toMutableMap().apply { put("baselines", JsonArray(rewrittenBaselines)) })
                val newStrategy = JsonObject(strategy.toMutableMap().apply { put("settings", newSettings) })
                JsonObject(balancer.toMutableMap().apply { put("strategy", newStrategy) })
            }
            if (balancersChanged) {
                changed = true
                val newRouting = JsonObject(routing.toMutableMap().apply { put("balancers", JsonArray(rewrittenBalancers)) })
                updated = JsonObject(updated.toMutableMap().apply { put("routing", newRouting) })
            }
        }

        if (changed) updated.toString() else config
    } catch (t: Throwable) {
        AppLog.w(TAG, "[RUST] адаптация конфига не выполнена: ${t.message}")
        config
    }
}

private val RUST_ZERO_DURATION = Regex("^0+(?:\\.0+)?(?:ns|us|µs|μs|ms|s|m|h)$")

/** xray-rust требует, чтобы протокол и транспорт Hysteria задавались парой; гибридные VLESS-профили исполняет Go. */
internal fun requiresGoXrayCore(config: String): Boolean = try {
    val outbounds = (Json.parseToJsonElement(config) as? JsonObject)?.get("outbounds") as? JsonArray ?: return false
    outbounds.any { element ->
        val outbound = element as? JsonObject ?: return@any false
        val protocol = (outbound["protocol"] as? JsonPrimitive)?.contentOrNull?.lowercase()
        val network = ((outbound["streamSettings"] as? JsonObject)?.get("network") as? JsonPrimitive)?.contentOrNull?.lowercase()
        (network == "hysteria" && protocol != "hysteria") || (protocol == "hysteria" && network != "hysteria")
    }
} catch (_: Throwable) {
    false
}


/** Native core повторяет предупреждения перед ошибкой; оставляем в UI только причины отказа. */
internal fun summarizeRustError(raw: String): String {
    val ignored = listOf("`stats` is ignored", "`tcpNoDelay` is ignored", "`domainMatcher` is ignored", "its value was migrated to `streamSettings.sockopt.domainStrategy`", "freedom domainStrategy is deprecated", "tls `fingerprint` is ignored on Hysteria")
    val parts = raw.split("; ").map(String::trim).filter(String::isNotEmpty)
    val actionable = parts.filterNot { part -> ignored.any(part::startsWith) }.distinct()
    return if (actionable.isEmpty()) parts.distinct().joinToString("; ") else actionable.joinToString("; ")
}
