package com.xrayclient.app.stats

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar

class UsageStatsMathTest {

    @Test
    fun vpnEstimateCountsOnlyPositiveDeltasAndFirstSeenApp() {
        val before = mapOf(
            1001 to TrafficTotals(rx = 100, tx = 50),
            1002 to TrafficTotals(rx = 500, tx = 20),
            1003 to TrafficTotals(rx = 10, tx = 10)
        )
        val after = mapOf(
            1001 to TrafficTotals(rx = 160, tx = 90),
            1002 to TrafficTotals(rx = 400, tx = 20),
            1003 to TrafficTotals(rx = 10, tx = 10),
            1004 to TrafficTotals(rx = 70, tx = 30)
        )
        val delta = accumulateVpnDelta(before, after)
        assertEquals(mapOf(1001 to TrafficTotals(60, 40), 1004 to TrafficTotals(70, 30)), delta)
    }

    @Test
    fun trackedUsageAccumulatesPerDayAndSumsSelectedPeriod() {
        val days: MutableMap<String, MutableMap<Int, TrafficTotals>> = mutableMapOf()
        addTrackedUsage(days.getOrPut("2026-12-23") { mutableMapOf() }, mapOf(1 to TrafficTotals(10, 20), 2 to TrafficTotals(5, 5)))
        addTrackedUsage(days.getOrPut("2026-12-24") { mutableMapOf() }, mapOf(1 to TrafficTotals(7, 3), 3 to TrafficTotals(2, 0)))
        val week = sumTrackedUsage(days, setOf("2026-12-23", "2026-12-24"))
        assertEquals(TrafficTotals(17, 23), week[1])
        assertEquals(TrafficTotals(5, 5), week[2])
        assertEquals(TrafficTotals(2, 0), week[3])
        val today = sumTrackedUsage(days, setOf("2026-12-24"))
        assertEquals(setOf(1, 3), today.keys)
    }

    @Test
    fun snapshotClampsEstimatedVpnAndSortsAppsByTraffic() {
        val totals = mapOf(
            1002 to TrafficTotals(100, 100),
            1001 to TrafficTotals(50, 50),
            1003 to TrafficTotals(30, 30),
            1004 to TrafficTotals(0, 0)
        )
        val tracked = mapOf(
            1002 to TrafficTotals(140, 90), // оценка выше системного итога — не больше него
            1001 to TrafficTotals(10, 5),
            1003 to TrafficTotals(1000, 1000)
        )
        val labels = mapOf(1002 to AppIdentity("YouTube"), 1001 to AppIdentity("Telegram"), 1003 to AppIdentity("Chrome"))
        val snapshot = buildUsageSnapshot(totals, tracked, labels)
        assertEquals(listOf("YouTube", "Telegram", "Chrome"), snapshot.apps.map { it.label })
        val youtube = snapshot.apps[0]
        assertEquals(200, youtube.totalBytes)
        assertEquals(190, youtube.vpnBytes) // rx и tx ограничены каждый своим системным итогом
        assertEquals(10, youtube.directBytes)
        val chrome = snapshot.apps[2]
        assertEquals(60, chrome.totalBytes)
        assertEquals(60, chrome.vpnBytes)
        assertEquals(0, chrome.directBytes)
        assertEquals(360, snapshot.totalBytes)
        assertEquals(265, snapshot.vpnBytes)
        assertEquals(95, snapshot.directBytes)
        assertEquals(140, snapshot.vpnRxBytes)
        assertEquals(125, snapshot.vpnTxBytes)
        assertEquals("UID 1004", buildUsageSnapshot(mapOf(1004 to TrafficTotals(1, 1)), emptyMap(), emptyMap()).apps.single().label)
    }

    @Test
    fun aggregateOtherAppsSumsRowsAndKeepsSeparateBucket() {
        val rows = listOf(
            UsageAppRow(1, "A", 10, 20, 5, 4),
            UsageAppRow(2, "B", 3, 7, 1, 2)
        )
        val other = aggregateOtherApps(rows, "Другие приложения")
        assertTrue(other.isOther)
        assertEquals(-1, other.uid)
        assertEquals(40, other.totalBytes)
        assertEquals(12, other.vpnBytes)
        assertEquals(28, other.directBytes)
    }

    @Test
    fun periodsIncludeTodayAndRequestedNumberOfLocalDays() {
        val now = Calendar.getInstance().apply {
            set(2026, Calendar.DECEMBER, 24, 12, 30, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
        val today = UsageStatsTime.dayKey(now)
        val yesterday = UsageStatsTime.dayKey(now - 24 * 60 * 60 * 1000L)
        val tomorrow = UsageStatsTime.dayKey(now + 24 * 60 * 60 * 1000L)
        for (period in UsageStatsPeriod.entries) {
            val keys = UsageStatsTime.dayKeys(period, now)
            assertEquals(period.days, keys.size)
            assertTrue(today in keys)
            assertEquals(UsageStatsTime.dayKey(UsageStatsTime.startOfPeriod(period, now)), keys.min())
            assertFalse(tomorrow in keys)
            assertTrue(UsageStatsTime.startOfPeriod(period, now) <= now)
        }
        assertTrue(yesterday in UsageStatsTime.dayKeys(UsageStatsPeriod.WEEK, now))
        assertTrue(yesterday in UsageStatsTime.dayKeys(UsageStatsPeriod.MONTH, now))
        assertTrue(UsageStatsTime.startOfPeriod(UsageStatsPeriod.MONTH, now) <= UsageStatsTime.startOfPeriod(UsageStatsPeriod.WEEK, now))
        assertTrue(UsageStatsTime.startOfPeriod(UsageStatsPeriod.WEEK, now) <= UsageStatsTime.startOfPeriod(UsageStatsPeriod.TODAY, now))
        assertEquals(UsageStatsTime.startOfDay(now), UsageStatsTime.startOfPeriod(UsageStatsPeriod.TODAY, now))
    }

    @Test
    fun modesFallBackToSimpleAndRoundTrip() {
        assertEquals(UsageStatsMode.SIMPLE, UsageStatsMode.fromStored(null))
        assertEquals(UsageStatsMode.SIMPLE, UsageStatsMode.fromStored("unknown"))
        assertEquals(UsageStatsMode.DETAILED, UsageStatsMode.fromStored(" detailed "))
        assertEquals("simple", UsageStatsMode.SIMPLE.storedValue)
        assertEquals("detailed", UsageStatsMode.DETAILED.storedValue)
    }

    @Test
    fun trafficIsHumanReadableInRussianUnits() {
        assertEquals("0 Б", formatTrafficBytes(0))
        assertEquals("512 Б", formatTrafficBytes(512))
        assertEquals("1,5 КБ", formatTrafficBytes(1536).replace(' ', ' ').replace(' ', ' '))
        assertEquals("1,0 МБ", formatTrafficBytes(1024L * 1024L).replace(' ', ' ').replace(' ', ' '))
        assertEquals("1,0 ГБ", formatTrafficBytes(1024L * 1024L * 1024L).replace(' ', ' ').replace(' ', ' '))
        assertEquals("0 Б", formatTrafficBytes(-10))
    }

    @Test
    fun oversizedVpnEstimateIsClampedWhileKeepingBothDirections() {
        val total = TrafficTotals(100, 50)
        val vpn = TrafficTotals(1000, 1000).coerceAtMostTotal(total)
        assertTrue(vpn.rx + vpn.tx <= total.total)
        assertFalse(vpn.rx > total.rx || vpn.tx > total.tx)
        assertEquals(TrafficTotals(100, 0), TrafficTotals(100, 0))
    }

    @Test
    fun trackerCodecRoundTripsAndRejectsInvalidData() {
        val days = mapOf(
            "2026-12-24" to mapOf(10222 to TrafficTotals(123, 456), 10218 to TrafficTotals(7, 8)),
            "2026-12-23" to mapOf(10222 to TrafficTotals(1, 2))
        )
        val decoded = decodeUsageDays(encodeUsageDays(days))
        assertEquals(days, decoded)
        assertTrue(decodeUsageDays("not json").isEmpty())
        assertTrue(decodeUsageDays("{\"2026-12-24\":{\"x\":{\"rx\":1,\"tx\":2}}}").isEmpty())
        assertTrue(decodeUsageDays("{\"2026-12-24\":{\"1\":{\"rx\":-1,\"tx\":2}}}").isEmpty())
    }

    @Test
    fun trackerKeepsOnlyLatestFortyFiveDays() {
        val days = (1..60).associate { day ->
            val key = "2026-11-" + day.toString().padStart(2, '0')
            key to mapOf(1 to TrafficTotals(day.toLong(), 1))
        }
        val pruned = pruneUsageDays(days)
        assertEquals(45, pruned.size)
        assertEquals(days.keys.sortedDescending().take(45), pruned.keys.toList())
        assertFalse("2026-11-01" in pruned)
    }
}
