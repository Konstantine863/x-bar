package com.xrayclient.app.ui.tv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TvModeTest {

    @Test
    fun missingValueMeansAuto() {
        assertEquals(TvModeSetting.AUTO, TvMode.parse(null))
    }

    @Test
    fun unknownValueFallsBackToAuto() {
        assertEquals(TvModeSetting.AUTO, TvMode.parse("tv"))
        assertEquals(TvModeSetting.AUTO, TvMode.parse(""))
    }

    @Test
    fun storedValuesRoundTrip() {
        TvModeSetting.entries.forEach { setting ->
            assertEquals(setting, TvMode.parse(TvMode.serialize(setting)))
        }
    }

    @Test
    fun autoFollowsDevice() {
        assertTrue(TvMode.effective(TvModeSetting.AUTO, isTvDevice = true))
        assertFalse(TvMode.effective(TvModeSetting.AUTO, isTvDevice = false))
    }

    @Test
    fun phoneStaysPhoneUnlessForcedOn() {
        assertFalse(TvMode.effective(TvModeSetting.OFF, isTvDevice = true))
        assertTrue(TvMode.effective(TvModeSetting.ON, isTvDevice = false))
    }
}
