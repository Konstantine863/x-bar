package com.xrayclient.app.stats

import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/** Режим экрана статистики; хранится как строка в DataStore. */
enum class UsageStatsMode(val storedValue: String) {
    SIMPLE("simple"), DETAILED("detailed");

    companion object {
        fun fromStored(raw: String?): UsageStatsMode =
            entries.firstOrNull { it.storedValue == raw?.trim()?.lowercase() } ?: SIMPLE
    }
}

/** Периоды системной статистики. Неделя и месяц включают сегодняшний день. */
enum class UsageStatsPeriod(val days: Int) { TODAY(1), WEEK(7), MONTH(30) }

data class TrafficTotals(val rx: Long = 0L, val tx: Long = 0L) {
    val total: Long get() = rx + tx
}

/** Подпись и тип приложения для UID из системных счётчиков. */
data class AppIdentity(val label: String, val isSystem: Boolean = false)

data class UsageAppRow(
    val uid: Int,
    val label: String,
    val rxBytes: Long,
    val txBytes: Long,
    val vpnRxBytes: Long,
    val vpnTxBytes: Long,
    val isOther: Boolean = false
) {
    val totalBytes: Long get() = rxBytes + txBytes
    val vpnBytes: Long get() = (vpnRxBytes + vpnTxBytes).coerceIn(0L, totalBytes)
    val directBytes: Long get() = (totalBytes - vpnBytes).coerceAtLeast(0L)
    val vpnRxClamped: Long get() = vpnRxBytes.coerceIn(0L, rxBytes)
    val vpnTxClamped: Long get() = vpnTxBytes.coerceIn(0L, txBytes)
    val directRxBytes: Long get() = (rxBytes - vpnRxClamped).coerceAtLeast(0L)
    val directTxBytes: Long get() = (txBytes - vpnTxClamped).coerceAtLeast(0L)
}

data class UsageSnapshot(
    val totalRxBytes: Long,
    val totalTxBytes: Long,
    val vpnRxBytes: Long,
    val vpnTxBytes: Long,
    val apps: List<UsageAppRow>
 ) {
    val totalBytes: Long get() = totalRxBytes + totalTxBytes
    val vpnBytes: Long get() = (vpnRxBytes + vpnTxBytes).coerceIn(0L, totalBytes)
    val directBytes: Long get() = (totalBytes - vpnBytes).coerceAtLeast(0L)
}

operator fun TrafficTotals.plus(other: TrafficTotals) = TrafficTotals(rx + other.rx, tx + other.tx)

/**
 * VPN-трафик считается дельтой системных счётчиков между двумя замерами во время
 * активного туннеля. Отрицательные дельты (сброс счётчика, смена сети) игнорируются.
 * UID, впервые появившийся после базового замера, считается нулевым в базовом снимке:
 * системный querySummary показывает накопленные счётчики, поэтому его расход целиком
 * пришёлся на интервал наблюдения. Сброс счётчиков/перезагрузку отсекает вызывающий tracker.
 */
fun accumulateVpnDelta(
    baseline: Map<Int, TrafficTotals>,
    current: Map<Int, TrafficTotals>
): Map<Int, TrafficTotals> = buildMap {
    for (uid in baseline.keys + current.keys) {
        val before = baseline[uid] ?: TrafficTotals()
        val after = current[uid] ?: continue
        val rx = (after.rx - before.rx).coerceAtLeast(0L)
        val tx = (after.tx - before.tx).coerceAtLeast(0L)
        if (rx > 0L || tx > 0L) put(uid, TrafficTotals(rx, tx))
    }
}

fun addTrackedUsage(target: MutableMap<Int, TrafficTotals>, delta: Map<Int, TrafficTotals>) {
    for ((uid, value) in delta) {
        if (value.rx <= 0L && value.tx <= 0L) continue
        target[uid] = (target[uid] ?: TrafficTotals()) + value
    }
}

/** Сумма учтённого VPN-расхода за выбранные локальные дни. */
fun sumTrackedUsage(
    days: Map<String, Map<Int, TrafficTotals>>,
    dayKeys: Set<String>
): Map<Int, TrafficTotals> = buildMap {
    for (key in dayKeys) {
        for ((uid, value) in days[key].orEmpty()) {
            put(uid, (this[uid] ?: TrafficTotals()) + value)
        }
    }
}

fun TrafficTotals.coerceAtMostTotal(total: TrafficTotals): TrafficTotals {
    val rxSafe = rx.coerceIn(0L, total.rx.coerceAtLeast(0L))
    val txSafe = tx.coerceIn(0L, total.tx.coerceAtLeast(0L))
    // Если трекер по какой-то причине насчитал больше суммы канала, сохраняем пропорцию.
    if (rxSafe + txSafe <= total.total) return TrafficTotals(rxSafe, txSafe)
    val all = rxSafe + txSafe
    val rxPart = (rxSafe.toDouble() / all * total.total).toLong().coerceAtMost(total.rx)
    return TrafficTotals(rxPart, (total.total - rxPart).coerceAtMost(total.tx))
}

fun buildUsageSnapshot(
    totals: Map<Int, TrafficTotals>,
    trackedVpn: Map<Int, TrafficTotals>,
    identities: Map<Int, AppIdentity>
): UsageSnapshot {
    val rows = totals.mapNotNull { (uid, total) ->
        if (total.total <= 0L) return@mapNotNull null
        val vpn = (trackedVpn[uid] ?: TrafficTotals()).coerceAtMostTotal(total)
        val identity = identities[uid] ?: AppIdentity("UID $uid", isSystem = true)
        UsageAppRow(uid, identity.label, total.rx, total.tx, vpn.rx, vpn.tx)
    }.sortedWith(compareByDescending<UsageAppRow> { it.totalBytes }.thenBy { it.label.lowercase() })
    val rx = rows.sumOf { it.rxBytes }
    val tx = rows.sumOf { it.txBytes }
    return UsageSnapshot(rx, tx, rows.sumOf { it.vpnRxBytes }, rows.sumOf { it.vpnTxBytes }, rows)
}

fun aggregateOtherApps(rows: List<UsageAppRow>, label: String): UsageAppRow =
    UsageAppRow(
        uid = -1,
        label = label,
        rxBytes = rows.sumOf { it.rxBytes },
        txBytes = rows.sumOf { it.txBytes },
        vpnRxBytes = rows.sumOf { it.vpnRxBytes },
        vpnTxBytes = rows.sumOf { it.vpnTxBytes },
        isOther = true
    )

/** Локальная календарная арифметика, без зависимости от часового пояса устройства в тестах. */
object UsageStatsTime {
    fun startOfDay(nowMs: Long): Long = Calendar.getInstance().apply {
        timeInMillis = nowMs
        set(Calendar.HOUR_OF_DAY, 0)
        set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
    }.timeInMillis

    fun startOfPeriod(period: UsageStatsPeriod, nowMs: Long): Long = Calendar.getInstance().apply {
        timeInMillis = startOfDay(nowMs)
        add(Calendar.DAY_OF_YEAR, -(period.days - 1))
    }.timeInMillis

    fun dayKey(nowMs: Long): String = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(nowMs))

    fun dayKeys(period: UsageStatsPeriod, nowMs: Long): Set<String> {
        val cal = Calendar.getInstance().apply { timeInMillis = startOfPeriod(period, nowMs) }
        val format = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        return buildSet {
            repeat(period.days) {
                add(format.format(cal.time))
                cal.add(Calendar.DAY_OF_YEAR, 1)
            }
        }
    }
}

fun formatTrafficBytes(bytes: Long): String {
    var value = bytes.coerceAtLeast(0L).toDouble()
    var unit = 0
    val units = arrayOf("Б", "КБ", "МБ", "ГБ", "ТБ")
    while (value >= 1024.0 && unit < units.lastIndex) {
        value /= 1024.0
        unit++
    }
    return if (unit == 0) "${bytes.coerceAtLeast(0L)} ${units[0]}"
    else String.format(Locale.forLanguageTag("ru-RU"), "%.1f %s", value, units[unit])
}
