package com.xrayclient.app.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** П.2: выбор периода лога и отбор ошибок для отправки модели. */
class RulesAssistantPeriodTest {

    private val now = 1_700_000_000_000L
    private val day = 24L * 60 * 60 * 1000

    private fun line(time: Long?, text: String) = RulesAssistant.LogLine(time, text)

    @Test
    fun periodCutoff() {
        assertEquals(now - 60L * 60 * 1000, LogPeriod.HOUR.cutoff(now))
        assertEquals(now - day, LogPeriod.DAY.cutoff(now))
        assertEquals(now - 7 * day, LogPeriod.WEEK.cutoff(now))
        assertNull(LogPeriod.ALL.cutoff(now))
    }

    @Test
    fun linesWithinPeriodDropsOldEntriesButKeepsContinuations() {
        val lines = listOf(
            line(now - 2 * day, "старая строка"),
            line(null, "стектрейс старой"),
            line(now - 1_000L, "свежая строка")
        )

        val kept = RulesAssistant.linesWithinPeriod(lines, LogPeriod.DAY.cutoff(now))

        assertEquals(listOf("стектрейс старой", "свежая строка"), kept.map { it.text })
    }

    @Test
    fun errorLinesKeepOnlyWarningsErrorsAndTheirStackTraces() {
        val lines = listOf(
            line(now, "2025-01-01 12:00:00.000 I/Net: обычная запись"),
            line(now, "2025-01-01 12:00:01.000 E/Net: сломалось"),
            line(null, "\tat Foo.bar(Foo.kt:1)"),
            line(now, "2025-01-01 12:00:02.000 D/Net: мелочь")
        )

        val errors = RulesAssistant.errorLines(lines)

        assertEquals(2, errors.size)
        assertEquals("\tat Foo.bar(Foo.kt:1)", errors[1].text)
    }
}
