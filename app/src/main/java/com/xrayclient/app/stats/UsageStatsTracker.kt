package com.xrayclient.app.stats

import android.content.Context
import android.os.SystemClock
import com.xrayclient.app.data.DataStoreManager
import com.xrayclient.app.util.AppLog
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import java.io.File

private const val TRACKER_TAG = "UsageStats"
private const val MAX_STORED_DAYS = 45
private const val TRACKER_FILE = "vpn_usage.json"

/** Кодирование дневных сумм VPN-расхода. Формат внутренний; повреждённый файл не роняет приложение. */
internal fun encodeUsageDays(days: Map<String, Map<Int, TrafficTotals>>): String =
    buildJsonObject {
        for ((day, uids) in days.toSortedMap()) {
            put(day, buildJsonObject {
                for ((uid, value) in uids.toSortedMap()) {
                    put(uid.toString(), buildJsonObject {
                        put("rx", value.rx)
                        put("tx", value.tx)
                    })
                }
            })
        }
    }.toString()

internal fun decodeUsageDays(raw: String): Map<String, Map<Int, TrafficTotals>> = runCatching {
    val root = Json.parseToJsonElement(raw).jsonObject
    buildMap {
        for ((day, element) in root) {
            if (!Regex("\\d{4}-\\d{2}-\\d{2}").matches(day)) continue
            val entries = buildMap {
                for ((key, value) in element.jsonObject) {
                    val uid = key.toIntOrNull()?.takeIf { it >= 0 } ?: continue
                    val item = value.jsonObject
                    val rx = item["rx"]?.jsonPrimitive?.longOrNull?.takeIf { it >= 0L } ?: continue
                    val tx = item["tx"]?.jsonPrimitive?.longOrNull?.takeIf { it >= 0L } ?: continue
                    if (rx == 0L && tx == 0L) continue
                    put(uid, TrafficTotals(rx, tx))
                }
            }
            if (entries.isNotEmpty()) put(day, entries)
        }
    }
}.getOrElse { emptyMap() }

/** Оставляем только последние календарные дни, чтобы файл не рос бесконечно. */
internal fun pruneUsageDays(days: Map<String, Map<Int, TrafficTotals>>): Map<String, Map<Int, TrafficTotals>> =
    days.entries.sortedByDescending { it.key }.take(MAX_STORED_DAYS).associate { it.key to it.value }

/**
 * Оценка VPN-расхода по дельтам системных счётчиков активных приложений.
 * Публичный NetworkStats не умеет отделить VPN-транспорт, поэтому это именно оценка:
 * весь расход UID за интервал между замерами во время работы VPN считается прошедшим через X-BAR.
 * Собственный UID приложения не учитывается: его проверки IP идут в обход туннеля.
 */
object UsageStatsTracker {
    private val lock = Mutex()
    private var baseline: Map<Int, TrafficTotals>? = null
    private var baselineElapsedMs: Long = 0L
    private var baselineSession: Int = Int.MIN_VALUE

    private fun file(context: Context) = File(context.filesDir, "usage_stats/$TRACKER_FILE")

    private fun readDaysLocked(context: Context): Map<String, Map<Int, TrafficTotals>> =
        runCatching { file(context).takeIf { it.isFile }?.readText(Charsets.UTF_8)?.let(::decodeUsageDays) ?: emptyMap() }
            .getOrElse { emptyMap() }

    private fun writeDaysLocked(context: Context, days: Map<String, Map<Int, TrafficTotals>>) {
        val directory = File(context.filesDir, "usage_stats")
        if (!directory.exists() && !directory.mkdirs()) error("cannot create usage directory")
        val target = file(context)
        val temp = File(directory, "$TRACKER_FILE.tmp")
        temp.writeText(encodeUsageDays(days), Charsets.UTF_8)
        if (!temp.renameTo(target)) {
            // На некоторых файловых системах rename поверх существующего файла не поддерживается.
            if (target.exists() && !target.delete()) { temp.delete(); error("cannot replace usage file") }
            if (!temp.renameTo(target)) { temp.delete(); error("cannot commit usage file") }
        }
    }

    /** Вызывать только с Dispatchers.IO или из другого фонового потока. */
    suspend fun sample(context: Context, sessionId: Int = 0) {
        val app = context.applicationContext
        val enabled = runCatching { DataStoreManager(app).loadUsageStatsEnabled() }.getOrDefault(false)
        lock.withLock {
            if (!enabled) {
                baseline = null
                baselineSession = Int.MIN_VALUE
                // Выключение также очищает ранее накопленную локальную оценку.
                runCatching { file(app).takeIf { it.exists() }?.delete() }
                return
            }
            if (!UsageStatsAccess.hasAccess(app)) {
                baseline = null
                baselineSession = Int.MIN_VALUE
                return
            }
            val now = System.currentTimeMillis()
            val elapsed = SystemClock.elapsedRealtime()
            // Снимок с начала загрузки. После перезагрузки отсчёт начинается заново без дельт.
            val sinceBoot = now - elapsed
            val current = (UsageNetworkStats.readSummary(app, sinceBoot, now) ?: return)
                .filterKeys { it != android.os.Process.myUid() }
            val previous = baseline
            if (previous == null || baselineSession != sessionId || elapsed < baselineElapsedMs) {
                baseline = current
                baselineElapsedMs = elapsed
                baselineSession = sessionId
                AppLog.d(TRACKER_TAG, "[USAGE] базовый замер: приложений=${current.size}")
                return
            }
            val delta = accumulateVpnDelta(previous, current)
            baseline = current
            baselineElapsedMs = elapsed
            if (delta.isEmpty()) return
            runCatching {
                val days = pruneUsageDays(readDaysLocked(app))
                    .mapValues { it.value.toMutableMap() }.toMutableMap()
                val day = UsageStatsTime.dayKey(now)
                addTrackedUsage(days.getOrPut(day) { mutableMapOf() }, delta)
                writeDaysLocked(app, days)
                AppLog.d(TRACKER_TAG, "[USAGE] VPN-расход оценён: приложений=${delta.size}, байт=${delta.values.sumOf { it.total }}")
            }.onFailure { AppLog.w(TRACKER_TAG, "[USAGE] не удалось сохранить оценку VPN-расхода", it) }
        }
    }

    /** Полная очистка при выключении пользователем. */
    suspend fun reset(context: Context) {
        lock.withLock {
            baseline = null
            baselineElapsedMs = 0L
            baselineSession = Int.MIN_VALUE
            runCatching { file(context.applicationContext).delete() }
        }
    }

    suspend fun readDays(context: Context): Map<String, Map<Int, TrafficTotals>> =
        lock.withLock { readDaysLocked(context.applicationContext) }
}
