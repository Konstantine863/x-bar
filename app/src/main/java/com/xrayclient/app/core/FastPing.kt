package com.xrayclient.app.core

import com.xrayclient.app.util.AppLog
import libv2ray.Libv2ray
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.Executors

/**
 * Быстрый пинг через встроенный механизм ядра: Libv2ray.measureOutboundDelay
 * поднимает конфиг один раз и меряет задержку до URL через его outbound,
 * без SOCKS/tun — так же, как это делает приложение (1–2 секунды на узел).
 */
object FastPing {
    private const val TAG = "FastPing"
    private const val DEFAULT_URL = "https://www.gstatic.com/generate_204"

    private val envReady = AtomicBoolean(false)

    /** Пул на 3 потока: зависший нативный замер не блокирует остальные группы. */
    private val pool = Executors.newFixedThreadPool(3)

    /**
     * Для замера задержки маршрутизация и DNS не нужны, зато правила вида
     * `geoip:`/`geosite:` требуют .dat рядом с ядром и валят загрузку конфига.
     * Вырезаем их — так меряются и группы с правилами (например, LTE).
     */
    private fun sanitized(config: String): String = try {
        val root = Json.parseToJsonElement(config).jsonObject
        val trimmed = JsonObject(root.filterKeys { it != "routing" && it != "dns" })
        trimmed.toString()
    } catch (t: Throwable) {
        AppLog.w(TAG, "[PING] конфиг не разобран, меряю как есть: ${t.message}")
        config
    }

    /**
     * Задержка в миллисекундах или null. Нативный вызов может зависнуть и не прерывается
     * отменой корутины, поэтому он живёт в потоке пула, а ждём результат с таймаутом:
     * по истечении просто возвращаем null, не блокируя список.
     */
    suspend fun measure(config: String, url: String = DEFAULT_URL, timeoutMs: Long = 3_500L): Long? {
        if (config.isBlank()) return null
        val prepared = sanitized(config)
        return await(prepared, url, "sanitized", timeoutMs)
            ?: if (prepared != config) await(config, url, "полный конфиг", timeoutMs) else null
    }

    private suspend fun await(config: String, url: String, label: String, timeoutMs: Long): Long? {
        val result = CompletableDeferred<Long?>()
        pool.execute {
            result.complete(runCatching { measureOnce(config, url, label) }.getOrNull())
        }
        return withTimeoutOrNull(timeoutMs) { result.await() }
    }

    private fun measureOnce(config: String, url: String, label: String): Long? {
        try {
            if (envReady.compareAndSet(false, true)) {
                try {
                    Libv2ray.initCoreEnv(GeoAssets.ensure(appContext()), "")
                } catch (t: Throwable) {
                    AppLog.w(TAG, "[PING] initCoreEnv: ${t.message}")
                }
            }
            val started = System.currentTimeMillis()
            val delay = Libv2ray.measureOutboundDelay(config, url)
            val elapsed = System.currentTimeMillis() - started
            if (delay > 0) {
                AppLog.d(TAG, "[PING] measureOutboundDelay ($label) -> $delay мс (всего $elapsed мс)")
                return delay
            }
            AppLog.d(TAG, "[PING] measureOutboundDelay ($label) -> нет ответа (всего $elapsed мс)")
            return null
        } catch (t: Throwable) {
            AppLog.w(TAG, "[PING] measureOutboundDelay ($label) ошибка: ${t.javaClass.simpleName}: ${t.message}; конфиг ${config.length} симв.: " + config.take(500))
            return null
        }
    }

    /** Контекст приложения нужен для копирования geo-ассетов; ставится в XrayApplication. */
    @Volatile
    private var context: android.content.Context? = null

    fun init(context: android.content.Context) {
        this.context = context.applicationContext
    }

    private fun appContext(): android.content.Context =
        context ?: throw IllegalStateException("FastPing.init() не вызван")
}




