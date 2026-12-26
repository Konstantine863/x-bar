package com.xrayclient.app.core

import com.xrayclient.app.util.AppLog
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import libv2ray.CoreCallbackHandler
import libv2ray.CoreController
import libv2ray.Libv2ray
import java.net.InetSocketAddress
import java.net.Socket

private const val SOCKS_PORT = 10808
private const val SOCKS_TIMEOUT_MS = 5000L
private const val TAG = "XrayEngine"
private val XRAY_INIT_LOCK = Any()

/** Потоки уже остановленных ядер, которые ещё не успели завершиться. Ссылки сохраняются до выхода потока. */
internal class RetiringWorkers<T : Any>(private val joinTimeoutMs: Long) {
    private data class Entry<T>(val worker: T, val thread: Thread)
    private val entries = mutableListOf<Entry<T>>()

    @Synchronized
    fun add(worker: T, thread: Thread) {
        if (entries.none { it.worker === worker }) entries += Entry(worker, thread)
    }

    @Synchronized
    fun hasAlive(): Boolean {
        entries.removeAll { !it.thread.isAlive }
        return entries.isNotEmpty()
    }

    /** Повторяет stop для каждого живого потока и ждёт ограниченное время; незавершённые остаются под наблюдением. */
    @Synchronized
    fun stopAndJoin(stop: (T) -> Unit): List<T> {
        val stillAlive = mutableListOf<T>()
        for (entry in entries.toList()) {
            if (!entry.thread.isAlive) {
                entries.remove(entry)
                continue
            }
            runCatching { stop(entry.worker) }
            try {
                entry.thread.join(joinTimeoutMs)
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
                stillAlive += entry.worker
                continue
            }
            if (entry.thread.isAlive) stillAlive += entry.worker else entries.remove(entry)
        }
        return stillAlive
    }
}

/**
 * Управление встроенным xray-core (libv2ray.aar).
 * startLoop блокирующий, поэтому ядро живёт в отдельном потоке.
 * socksPort позволяет поднимать отдельный экземпляр для замера пинга.
 */
class XrayEngine(private val socksPort: Int = SOCKS_PORT) : XrayCoreEngine {

    private val retiring = RetiringWorkers<CoreController>(joinTimeoutMs = 2000)

    init {
        AppLog.d(TAG, "[XRAY] создан экземпляр XrayEngine (SOCKS $socksPort)")
    }

    private val callback = object : CoreCallbackHandler {
        override fun onEmitStatus(code: Long, message: String?): Long {
            AppLog.i(TAG, "[XRAY] callback onEmitStatus: code=$code, message=$message")
            return 0L
        }

        override fun shutdown(): Long {
            AppLog.i(TAG, "[XRAY] callback shutdown()")
            return 0L
        }

        override fun startup(): Long {
            AppLog.i(TAG, "[XRAY] callback startup()")
            return 0L
        }
    }

    @Volatile
    private var controller: CoreController? = null

    @Volatile
    private var thread: Thread? = null

    @Volatile
    private var lastError: String? = null

    /** traffic() зовут раз в секунду: подробный лог пишем раз в 10 запросов, чтобы не гнать диск. */
    @Volatile
    private var trafficQueryCount = 0

    /** Запускает ядро и ждёт до 5 секунд, пока поднимется SOCKS-порт. */
    @Synchronized
    override fun start(config: String, geoDir: String?): Boolean {
        AppLog.i(TAG, "[XRAY] start: конфиг ${config.length} симв., geo=$geoDir")
        logBalancers(config)
        stop()
        if (retiring.hasAlive()) {
            lastError = "предыдущее ядро xray-core ещё завершается"
            AppLog.w(TAG, "[XRAY] start отменён: поток предыдущего ядра ещё жив")
            return false
        }

        if (geoDir != null) {
            try {
                synchronized(XRAY_INIT_LOCK) { Libv2ray.initCoreEnv(geoDir, "") }
                AppLog.d(TAG, "[XRAY] initCoreEnv($geoDir) — geoip/geosite из assets")
            } catch (t: Throwable) {
                AppLog.e(TAG, "[XRAY] initCoreEnv не удался", t)
            }
        }

        AppLog.d(TAG, "[XRAY] newCoreController(callback)")
        val core = Libv2ray.newCoreController(callback)
        controller = core
        lastError = null

        val startedAt = System.currentTimeMillis()
        AppLog.d(TAG, "[XRAY] запуск потока xray-core (startLoop блокирующий)")
        thread = Thread({
            val loopStartedAt = System.currentTimeMillis()
            try {
                AppLog.d(TAG, "[XRAY] startLoop: вход в поток")
                core.startLoop(config, 0)
                AppLog.w(TAG, "[XRAY] startLoop вернулся через ${System.currentTimeMillis() - loopStartedAt} мс (ядро остановилось)")
            } catch (e: Exception) {
                lastError = e.message ?: e.javaClass.simpleName
                AppLog.e(TAG, "[XRAY] startLoop завершился исключением: $lastError", e)
            }
        }, "xray-core").apply { start() }

        val ready = awaitSocks(SOCKS_TIMEOUT_MS)
        AppLog.i(
            TAG,
            "[XRAY] start: готовность=$ready, прошло ${System.currentTimeMillis() - startedAt} мс, " +
                "lastError=$lastError"
        )
        return ready
    }

    /** Диагностика: сколько балансировщиков/наблюдателей пришло в конфиге. */
    private fun logBalancers(config: String) {
        runCatching {
            val root = Json.parseToJsonElement(config).jsonObject
            val routing = root["routing"]?.jsonObject
            val balancers = routing?.get("balancers")?.jsonArray?.size ?: 0
            val rules = routing?.get("rules")?.jsonArray?.size ?: 0
            val observatory = root["burstObservatory"] ?: root["observatory"]
            val strategies = routing?.get("balancers")?.jsonArray
                ?.mapNotNull { it.jsonObject["strategy"]?.jsonObject?.get("type")?.jsonPrimitive?.content }
                .orEmpty()
            AppLog.i(
                TAG,
                "[XRAY] балансировщиков=$balancers ($strategies), правил=$rules, " +
                    "burstObservatory=${observatory != null}"
            )
        }.onFailure { AppLog.w(TAG, "[XRAY] не удалось разобрать балансировщики: ${it.message}") }
    }

    @Synchronized
    override fun stop() {
        val core = controller
        val runningThread = thread
        if (core == null && !retiring.hasAlive()) {
            AppLog.d(TAG, "[XRAY] stop: ядро не запущено")
            return
        }
        AppLog.i(TAG, "[XRAY] stop: остановка ядра (thread=${runningThread?.name})")
        controller = null
        thread = null
        val stoppedAt = System.currentTimeMillis()
        if (core != null) {
            // startLoop может вернуться раньше, чем нативный стек освободит порт: останавливаем такой контроллер сразу.
            if (runningThread != null && runningThread.isAlive) retiring.add(core, runningThread) else requestStop(core)
        }
        val stillAlive = retiring.stopAndJoin(::requestStop)
        if (stillAlive.isNotEmpty()) {
            AppLog.w(TAG, "[XRAY] ${stillAlive.size} поток(ов) xray-core ещё завершаются; ссылки сохранены для повторной остановки")
        }
        AppLog.d(TAG, "[XRAY] stop: обработано за ${System.currentTimeMillis() - stoppedAt} мс")
    }

    private fun requestStop(core: CoreController) {
        val startedAt = System.currentTimeMillis()
        try {
            core.stopLoop()
            AppLog.d(TAG, "[XRAY] stopLoop() за ${System.currentTimeMillis() - startedAt} мс")
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
            AppLog.e(TAG, "[XRAY] stopLoop прерван", e)
        } catch (e: Exception) {
            AppLog.e(TAG, "[XRAY] stopLoop ошибка", e)
        }
    }

    /** (upload, download) в байтах по всем outbound-статистикам ядра. */
    @Synchronized
    override fun traffic(): Pair<Long, Long> {
        val core = controller
        if (core == null) {
            AppLog.d(TAG, "[TRAFFIC] query: ядро не запущено, возвращаю 0/0")
            return 0L to 0L
        }
        return try {
            val verbose = ++trafficQueryCount % 10 == 1
            val raw = core.queryAllOutboundTrafficStats()
            if (raw.isBlank()) {
                // ядро отдаёт пустую строку, пока по outbound-тегу не прошло ни байта
                if (verbose) AppLog.d(TAG, "[TRAFFIC] статистика пуста (трафика ещё не было)")
                return 0L to 0L
            }
            if (verbose) AppLog.d(TAG, "[TRAFFIC] сырой ответ (${raw.length} симв.): ${raw.take(600)}")
            // формат ядра: "tag,direction,value;tag,direction,value;"
            var up = 0L
            var down = 0L
            var records = 0
            for (entry in raw.split(';')) {
                val parts = entry.trim().split(',')
                if (parts.size < 3) continue
                val bytes = parts[2].trim().toLongOrNull() ?: continue
                records++
                when (parts[1].trim()) {
                    "uplink" -> up += bytes
                    "downlink" -> down += bytes
                }
            }
            if (verbose) AppLog.d(TAG, "[TRAFFIC] upload=$up, download=$down (сырых записей $records)")
            up to down
        } catch (t: Throwable) {
            AppLog.e(TAG, "[TRAFFIC] не удалось получить/разобрать статистику", t)
            0L to 0L
        }
    }

    override fun lastError(): String? = lastError

    /** Состояние ядра из нативной библиотеки. */
    @Synchronized
    override fun isRunning(): Boolean {
        val core = controller
        if (core == null) {
            AppLog.d(TAG, "[XRAY] getIsRunning: ядро не запущено")
            return false
        }
        return try {
            val running = core.getIsRunning()
            AppLog.d(TAG, "[XRAY] getIsRunning=$running")
            running
        } catch (t: Throwable) {
            AppLog.e(TAG, "[XRAY] getIsRunning ошибка", t)
            false
        }
    }

    private fun awaitSocks(timeoutMs: Long): Boolean {
        val startedAt = System.currentTimeMillis()
        val deadline = startedAt + timeoutMs
        var attempt = 0
        AppLog.d(TAG, "[XRAY] ожидание SOCKS 127.0.0.1:$socksPort (таймаут $timeoutMs мс)")
        while (System.currentTimeMillis() < deadline) {
            attempt++
            try {
                Socket().use { it.connect(InetSocketAddress("127.0.0.1", socksPort), 300) }
                AppLog.i(
                    TAG,
                    "[XRAY] SOCKS-порт готов: попытка $attempt, прошло ${System.currentTimeMillis() - startedAt} мс"
                )
                return true
            } catch (e: Exception) {
                AppLog.d(
                    TAG,
                    "[XRAY] SOCKS-порт ещё не готов: попытка $attempt, прошло " +
                        "${System.currentTimeMillis() - startedAt} мс (${e.javaClass.simpleName})"
                )
                if (lastError != null) {
                    AppLog.w(TAG, "[XRAY] прерываю ожидание: ядро упало с ошибкой $lastError")
                    return false
                }
                try {
                    Thread.sleep(100)
                } catch (e: InterruptedException) {
                    Thread.currentThread().interrupt()
                    AppLog.w(TAG, "[XRAY] ожидание SOCKS прервано", e)
                    return false
                }
            }
        }
        AppLog.w(
            TAG,
            "[XRAY] таймаут ожидания SOCKS-порта: $attempt попыток за ${System.currentTimeMillis() - startedAt} мс"
        )
        return false
    }
}
