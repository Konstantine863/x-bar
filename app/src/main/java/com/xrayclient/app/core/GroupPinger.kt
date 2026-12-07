package com.xrayclient.app.core

import android.content.Context
import com.xrayclient.app.util.AppLog
import com.xrayclient.app.util.NetPing
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Замер пинга «как в жизни»: поднимаем отдельный экземпляр xray с конфигом группы
 * на свободном SOCKS-порту и меряем TCP-connect до узла уже через него.
 * Работает и когда основной туннель занят (у него порт 10808).
 *
 * Замеры идут параллельно: каждый замер получает свой порт, поэтому группы
 * опрашиваются одновременно (раньше — строго по одной, из-за чего общий пинг был медленным).
 */
object GroupPinger {

    private const val TAG = "GroupPing"
    private const val BASE_PORT = 10809
    private const val SLOTS = 4

    /** Порт закреплён за слотом, чтобы параллельные замеры не конфликтовали. */
    fun portFor(slot: Int): Int = BASE_PORT + (slot % SLOTS)

    /** Латентность через конкретный конфиг группы или null, если не поднялось/не ответило. */
    suspend fun measure(
        context: Context,
        config: String,
        host: String,
        port: Int,
        timeoutMs: Int = 2500,
        ua: String? = null,
        testUrl: String? = null,
        attempts: Int = 1,
        socksPort: Int = BASE_PORT
    ): Long? = withContext(Dispatchers.IO) {
        val startedAt = System.currentTimeMillis()
        val engine = XrayEngine(socksPort)
        try {
            val adapted = XrayCore.withSocksPort(config, socksPort)
            val geoDir = GeoAssets.ensure(context)
            if (!engine.start(adapted, geoDir)) {
                AppLog.w(TAG, "[PING] ядро не поднялось для $host:$port (${engine.lastError()})")
                return@withContext null
            }
            // Double — два замера, отдаём лучший.
            var best: Long? = null
            repeat(attempts.coerceAtLeast(1)) {
                val ms = NetPing.tcpLatency(
                    host = host,
                    port = port,
                    timeoutMs = timeoutMs,
                    viaTunnel = true,
                    socksPort = socksPort,
                    userAgent = ua,
                    testUrl = testUrl
                )
                if (ms != null && (best == null || ms < best!!)) best = ms
            }
            AppLog.i(
                TAG,
                "[PING] через группу $host:$port -> ${best ?: "нет ответа"}, " +
                    "замеров=$attempts, порт=$socksPort, всего ${System.currentTimeMillis() - startedAt} мс"
            )
            best
        } catch (t: Throwable) {
            AppLog.e(TAG, "[PING] ошибка замера $host:$port", t)
            null
        } finally {
            engine.stop()
        }
    }
}
