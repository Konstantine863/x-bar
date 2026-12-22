package com.xrayclient.app.awg

import android.net.IpPrefix
import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor
import androidx.annotation.RequiresApi
import com.xrayclient.app.core.AwgConfig
import com.xrayclient.app.util.AppLog
import com.xrayclient.app.util.NetPing
import kotlinx.coroutines.runBlocking
import java.net.InetAddress

/**
 * Временный VpnService для замера пинга AmneziaWG/Wireguard, когда основной VPN выключен.
 * Движок AWG живёт в отдельном процессе :awg; сюда передаём tun и делаем HTTP GET/HEAD
 * напрямую через поднятый туннель. Endpoint исключается из маршрутов, чтобы не было петли.
 */
class AwgPingService : VpnService() {
    private val binder = object : IAwgPing.Stub() {
        override fun probe(config: String, url: String, method: String, timeoutMs: Int, mode: String): Long {
            return probeInternal(config, url, method, timeoutMs, mode)
        }
    }

    override fun onBind(intent: android.content.Intent?) = binder

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private fun probeInternal(config: String, url: String, method: String, timeoutMs: Int, mode: String): Long {
        val cfg = AwgConfig.parse(config) ?: return -1L
        var tun: ParcelFileDescriptor? = null
        return try {
            val endpointPrefixes = resolveEndpointPrefixes(cfg.endpointHost)
            if (endpointPrefixes.isEmpty()) {
                AppLog.w(TAG, "[AWG-PING] не удалось определить endpoint ${cfg.endpointHost}")
                return -1L
            }
            val builder = Builder()
                .setSession("X-BAR ping")
                .setMtu(cfg.mtu)
            val parts = cfg.addressParts()
            if (parts.isEmpty()) return -1L
            parts.forEach { (ip, prefix) -> builder.addAddress(ip, prefix) }
            if (cfg.dns.isEmpty()) builder.addDnsServer("1.1.1.1")
            else cfg.dns.forEach { dns -> runCatching { builder.addDnsServer(dns) } }
            val hasV4 = parts.any { !it.first.contains(':') }
            val hasV6 = parts.any { it.first.contains(':') }
            if (hasV4) builder.addRoute("0.0.0.0", 0)
            if (hasV6) builder.addRoute("::", 0)
            // Только наше приложение (и процесс :awg) ходит в этот временный VPN.
            runCatching { builder.addAllowedApplication(packageName) }
            endpointPrefixes.forEach { prefix -> runCatching { builder.excludeRoute(prefix) } }
            tun = builder.establish() ?: run {
                AppLog.w(TAG, "[AWG-PING] не удалось поднять временный VPN")
                return -1L
            }
            val uapi = cfg.toUapi()
            val err = runBlocking {
                AwgEngineClient.start(applicationContext, tun!!, cfg.mtu.toLong(), uapi)
            }
            if (err.isNotEmpty()) {
                AppLog.w(TAG, "[AWG-PING] движок не запустился: $err")
                return -1L
            }
            var result = -1L
            for (delay in longArrayOf(1_000L, 1_200L, 1_500L)) {
                Thread.sleep(delay)
                val ms = runBlocking {
                    NetPing.httpProbe(url, method, null, timeoutMs, mode, "через временный VPN")
                }
                if (ms != null && ms > 0) {
                    result = ms
                    break
                }
            }
            AppLog.i(TAG, "[AWG-PING] $method $url -> ${if (result > 0) "${result}мс" else "н/д"}")
            result
        } catch (t: Throwable) {
            AppLog.w(TAG, "[AWG-PING] ошибка: ${t.javaClass.simpleName}: ${t.message}")
            -1L
        } finally {
            runCatching { AwgEngineClient.stop() }
            runCatching { tun?.close() }
        }
    }

    private fun resolveEndpointPrefixes(host: String): List<IpPrefix> {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || host.isBlank()) return emptyList()
        return runCatching { InetAddress.getAllByName(host).toList() }.getOrDefault(emptyList()).mapNotNull { addr ->
            val prefix = if (addr.address.size == 4) 32 else 128
            runCatching { IpPrefix(addr, prefix) }.getOrNull()
        }
    }

    companion object {
        private const val TAG = "AwgPingService"
    }
}
