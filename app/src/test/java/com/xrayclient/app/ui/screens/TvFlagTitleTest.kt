package com.xrayclient.app.ui.screens

import org.junit.Assert.assertEquals
import org.junit.Test

class TvFlagTitleTest {
    @Test
    fun stripsEmojiFlagsAnywhereAndKeepsOtherEmoji() {
        assertEquals("TEST 🚀 Основные", tvStripFlags("TEST 🇷🇺🚀 Основные"))
        assertEquals("Москва", tvStripFlags("🇷🇺 Москва"))
        assertEquals("A B", tvStripFlags("A 🇷🇺🇩🇪 B"))
    }
}
