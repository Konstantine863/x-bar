package com.xrayclient.app.stats

import android.app.AppOpsManager
import android.app.usage.NetworkStats
import android.app.usage.NetworkStatsManager
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.os.Process
import android.provider.Settings
import com.xrayclient.app.data.DataStoreManager
import com.xrayclient.app.util.AppLog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private const val STATS_TAG = "UsageStats"
private const val SYSTEM_LABEL = "Системные службы"

/** Особое разрешение Usage Access: без него системные счётчики не читаются. */
object UsageStatsAccess {
    fun hasAccess(context: Context): Boolean {
        val ops = context.getSystemService(Context.APP_OPS_SERVICE) as? AppOpsManager ?: return false
        val mode = runCatching {
            ops.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName)
        }.getOrNull()
        return mode == AppOpsManager.MODE_ALLOWED
    }

    /** Вызывается только из явного действия пользователя в интерфейсе. */
    fun openSettings(context: Context): Boolean = runCatching {
        context.startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        })
        true
    }.onFailure { AppLog.w(STATS_TAG, "[USAGE] не удалось открыть системные настройки доступа", it) }.isSuccess
}

/** Системные NetworkStats доступны только при выданном Usage Access. */
internal object UsageNetworkStats {
    fun readSummary(context: Context, startMs: Long, endMs: Long): Map<Int, TrafficTotals>? {
        val manager = context.getSystemService(Context.NETWORK_STATS_SERVICE) as? NetworkStatsManager ?: return null
        val result = mutableMapOf<Int, TrafficTotals>()
        var anySuccess = false
        for (type in intArrayOf(
            ConnectivityManager.TYPE_MOBILE,
            ConnectivityManager.TYPE_WIFI,
            ConnectivityManager.TYPE_ETHERNET
        )) {
            val stats = try {
                manager.querySummary(type, null, startMs, endMs)
            } catch (t: Throwable) {
                // На части устройств тип сети не поддерживается шаблоном. Это не ошибка приложения.
                AppLog.d(STATS_TAG, "[USAGE] тип сети $type недоступен: ${t.javaClass.simpleName}")
                continue
            }
            if (stats == null) continue
            anySuccess = true
            try {
                val bucket = NetworkStats.Bucket()
                while (stats.getNextBucket(bucket)) {
                    val uid = bucket.getUid()
                    val rxBytes = bucket.getRxBytes()
                    val txBytes = bucket.getTxBytes()
                    if (uid >= 0 && rxBytes >= 0L && txBytes >= 0L) {
                        result[uid] = (result[uid] ?: TrafficTotals()) + TrafficTotals(rxBytes, txBytes)
                    }
                }
            } catch (t: Throwable) {
                AppLog.w(STATS_TAG, "[USAGE] не удалось прочитать buckets типа $type", t)
            } finally {
                runCatching { stats.close() }
            }
        }
        return if (anySuccess) result else null
    }
}

sealed interface UsageStatsResult {
    data object Disabled : UsageStatsResult
    data object AccessRequired : UsageStatsResult
    data class Available(val snapshot: UsageSnapshot) : UsageStatsResult
    data object Unavailable : UsageStatsResult
}

/**
 * Единая точка чтения. При выключенной функции или без разрешения не вызывает NetworkStatsManager.
 * VPN-часть — локальная оценка UsageStatsTracker; остальной системный расход считается напрямую.
 */
object UsageStatsRepository {
    suspend fun load(context: Context, period: UsageStatsPeriod): UsageStatsResult {
        val app = context.applicationContext
        // Единственный обязательный gate: никакого обращения к системной статистике до явного включения.
        if (!DataStoreManager(app).loadUsageStatsEnabled()) return UsageStatsResult.Disabled
        if (!UsageStatsAccess.hasAccess(app)) return UsageStatsResult.AccessRequired
        return try {
            val now = System.currentTimeMillis()
            val totals = withContext(Dispatchers.IO) {
                UsageNetworkStats.readSummary(app, UsageStatsTime.startOfPeriod(period, now), now).orEmpty()
            }
            val trackedDays = UsageStatsTracker.readDays(app)
            val tracked = sumTrackedUsage(trackedDays, UsageStatsTime.dayKeys(period, now))
            val identities = withContext(Dispatchers.IO) { resolveIdentities(app, totals.keys) }
            UsageStatsResult.Available(buildUsageSnapshot(totals, tracked, identities))
        } catch (c: CancellationException) {
            throw c
        } catch (t: Throwable) {
            AppLog.w(STATS_TAG, "[USAGE] ошибка чтения статистики Android", t)
            UsageStatsResult.Unavailable
        }
    }

    private fun resolveIdentities(context: Context, uids: Set<Int>): Map<Int, AppIdentity> = buildMap {
        val pm = context.packageManager
        for (uid in uids) {
            if (uid < 10000) {
                put(uid, AppIdentity(SYSTEM_LABEL, isSystem = true))
                continue
            }
            val packages = runCatching { pm.getPackagesForUid(uid) }.getOrNull().orEmpty()
            val label = packages.asSequence().mapNotNull { pkg ->
                runCatching {
                    val info = pm.getApplicationInfo(pkg, 0)
                    pm.getApplicationLabel(info).toString()
                }.getOrNull()
            }.firstOrNull { it.isNotBlank() }
            put(uid, AppIdentity(label ?: "UID $uid"))
        }
    }
}
