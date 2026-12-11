package com.xrayclient.app.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Чистка лога по периоду хранения: старые строки и их стектрейсы отбрасываются. */
class AppLogRetentionTest {

    private val format = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US)
    private val now = 1_700_000_000_000L
    private val day = 24L * 60 * 60 * 1000

    private fun line(time: Long, level: String, message: String): String =
        format.format(Date(time)) + " " + level + ": " + message + "\n"

    @Test
    fun keepsFreshLinesAndTheirStackTrace() {
        val text = line(now - 2 * day, "I/Net", "old line") +
            "java.io.IOException: old\n" +
            line(now - 1_000L, "E/Net", "fresh line") +
            "\tat Foo.bar(Foo.kt:1)\n"

        val kept = AppLog.filterByRetention(text, now - day)

        assertFalse(kept.contains("old line"))
        assertFalse(kept.contains("java.io.IOException: old"))
        assertTrue(kept.contains("fresh line"))
        assertTrue(kept.contains("at Foo.bar(Foo.kt:1)"))
    }

    @Test
    fun dropsEverythingWhenAllLinesAreOld() {
        val text = line(now - 3 * day, "W/Net", "first") + "continuation\n"

        assertEquals("", AppLog.filterByRetention(text, now - day))
    }

    @Test
    fun keepsLinesWithoutTimestamp() {
        val text = "неотформатированная строка\n" + line(now - 2 * day, "I/Net", "old\n") +
            line(now - 1_000L, "I/Net", "fresh\n")

        val kept = AppLog.filterByRetention(text, now - day)

        assertTrue(kept.startsWith("неотформатированная строка"))
        assertTrue(kept.contains("fresh"))
        assertFalse(kept.contains("old"))
    }
}
