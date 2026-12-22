package com.xrayclient.app.core

import android.content.Context
import android.os.Build
import com.xrayclient.app.awg.AwgPingClient
import com.xrayclient.app.model.Protocol
import com.xrayclient.app.model.Server
import com.xrayclient.app.util.AppLog
import com.xrayclient.app.util.NetPing
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.net.ServerSocket
import java.util.concurrent.atomic.AtomicInteger

/**
 * Пинг как в Happ/INCY: временный Xray с outbound-ами узлов группы и полный HTTP GET/HEAD
 * через SOCKS до тестового URL. В каждой группе параллельно проверяется небольшая выборка
 * узлов, наружу выводится минимальный успешный результат. AWG/Wireguard — временный VPN
 * или активный туннель.
 */
object GroupPinger {
    private const val TAG = "GroupPing"
    private const val MAX_PARALLEL = 6
    private const val GROUP_SAMPLE = 4
    private val xraySemaphore = Semaphore(MAX_PARALLEL)
    private val awgSemaphore = Semaphore(1)
    private val httpSemaphore = Semaphore(128)
    private val portSeq = AtomicInteger(15000)

    private fun nextPort(): Int {
        repeat(64) {
            val port = 15000 + Math.floorMod(portSeq.getAndIncrement(), 20000)
            try {
                ServerSocket(port).close()
                return port
            } catch (_: Exception) {
                // порт занят — пробуем следующий
            }
        }
        return ServerSocket(0).use { it.localPort }
    }

    /** Равномерная выборка из группы: не больше sampleSize узлов. */
    private fun sampleServers(servers: List<Server>, sampleSize: Int = GROUP_SAMPLE): List<Server> {
        if (servers.size <= sampleSize) return servers
        if (sampleSize <= 1) return listOf(servers.first())
        return (0 until sampleSize)
            .map { i -> servers[i * (servers.size - 1) / (sampleSize - 1)] }
            .distinct()
    }

    /**
     * Один временный Xray на выборку узлов группы. Замеры идут параллельно,
     * результат — минимальный успешный пинг среди них (остальные узлы группы не проверяются).
     */
    suspend fun probeXrayGroupMin(
        context: Context,
        servers: List<Server>,
        url: String,
        method: String,
        timeoutMs: Int,
        mode: String
    ): Long? = withContext(Dispatchers.IO) {
        if (servers.isEmpty()) return@withContext null
        val sample = sampleServers(servers)
        val ports = sample.map { nextPort() }
        val geoDir = GeoAssets.ensure(context)
        val engine = XrayEngine(ports.first())
        try {
            val config = XrayCore.buildMultiConfig(sample, ports)
            if (!engine.start(config, geoDir)) {
                AppLog.w(TAG, "[PING] группа: Xray не поднялся (${engine.lastError()}), замеряю выборку по одному")
                engine.stop()
                val values = coroutineScope {
                    sample.map { server ->
                        async(Dispatchers.IO) { probeXray(context, server, url, method, timeoutMs, mode) }
                    }.awaitAll()
                }
                return@withContext values.filterNotNull().filter { it > 0 }.minOrNull()
            }
            val values = coroutineScope {
                sample.mapIndexed { index, server ->
                    async(Dispatchers.IO) {
                        httpSemaphore.withPermit {
                            val ms = NetPing.httpProbe(
                                url = url,
                                method = method,
                                socksPort = ports[index],
                                timeoutMs = timeoutMs,
                                mode = mode,
                                label = "через SOCKS ${ports[index]}"
                            )
                            AppLog.i(TAG, "[PING] ${server.name} ${server.address}:${server.port} $method -> ${ms ?: "н/д"} мс (порт=${ports[index]})")
                            ms
                        }
                    }
                }.awaitAll()
            }
            values.filterNotNull().filter { it > 0 }.minOrNull()
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            AppLog.w(TAG, "[PING] группа: ошибка замера: ${t.javaClass.simpleName}: ${t.message}")
            null
        } finally {
            engine.stop()
        }
    }

    /** Полный HTTP GET/HEAD через временный Xray-конфиг одного узла. */
    suspend fun probeXray(
        context: Context,
        server: Server,
        url: String,
        method: String,
        timeoutMs: Int,
        mode: String
    ): Long? = withContext(Dispatchers.IO) {
        xraySemaphore.withPermit {
            val port = nextPort()
            val engine = XrayEngine(port)
            try {
                val config = XrayCore.buildConfig(server, port)
                val geoDir = GeoAssets.ensure(context)
                if (!engine.start(config, geoDir)) {
                    AppLog.w(TAG, "[PING] ${server.name}: Xray не поднялся (${engine.lastError()})")
                    return@withPermit null
                }
                val ms = NetPing.httpProbe(
                    url = url,
                    method = method,
                    socksPort = port,
                    timeoutMs = timeoutMs,
                    mode = mode,
                    label = "через SOCKS $port"
                )
                AppLog.i(TAG, "[PING] ${server.name} ${server.address}:${server.port} $method -> ${ms ?: "н/д"} мс (порт=$port)")
                ms
            } catch (e: CancellationException) {
                throw e
            } catch (t: Throwable) {
                AppLog.w(TAG, "[PING] ${server.name}: ошибка замера: ${t.javaClass.simpleName}: ${t.message}")
                null
            } finally {
                engine.stop()
            }
        }
    }

    /** Полный HTTP GET/HEAD через AmneziaWG/Wireguard: активный туннель или временный VPN. */
    suspend fun probeAwg(
        context: Context,
        server: Server,
        url: String,
        method: String,
        timeoutMs: Int,
        mode: String
    ): Long? = withContext(Dispatchers.IO) {
        if (server.protocol != Protocol.AmneziaWG) return@withContext null
        val state = RuntimeStatus.state.value
        if (state == ConnState.CONNECTED && RuntimeStatus.serverId.value == server.id) {
            val ms = NetPing.httpProbe(url, method, null, timeoutMs, mode, "через активный VPN")
            AppLog.i(TAG, "[PING] ${server.name} $method -> ${ms ?: "н/д"} мс (активный туннель)")
            return@withContext ms
        }
        if (state != ConnState.DISCONNECTED) {
            AppLog.i(TAG, "[PING] ${server.name}: VPN занят другим подключением — пропуск")
            return@withContext null
        }
        if (Build.VERSION.SDK_INT < 33) {
            AppLog.i(TAG, "[PING] ${server.name}: временный VPN для AmneziaWG требует Android 13+")
            return@withContext null
        }
        awgSemaphore.withPermit {
            val ms = AwgPingClient.probe(context, server.awgConfig, url, method, timeoutMs, mode)
            AppLog.i(TAG, "[PING] ${server.name} $method -> ${ms ?: "н/д"} мс (AmneziaWG)")
            ms
        }
    }
}
