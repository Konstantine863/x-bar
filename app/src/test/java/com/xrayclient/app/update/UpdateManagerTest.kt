package com.xrayclient.app.update

import org.junit.Assert.assertEquals
import org.junit.Test

/** Чистый парсер тега релиза (`v1.0.2` → 10002), без Android и сети. */
class UpdateManagerTest {

    @Test
    fun `versionCodeOf parses v-prefixed tag`() {
        assertEquals(10002, UpdateManager.versionCodeOf("v1.0.2"))
    }

    @Test
    fun `versionCodeOf parses version without prefix`() {
        assertEquals(20304, UpdateManager.versionCodeOf("2.3.4"))
        assertEquals(20304, UpdateManager.versionCodeOf("v2.3.4"))
    }

    @Test
    fun `versionCodeOf parses major and minor only`() {
        assertEquals(10000, UpdateManager.versionCodeOf("v1.0"))
    }

    @Test
    fun `versionCodeOf ignores trailing suffix after patch`() {
        assertEquals(10002, UpdateManager.versionCodeOf("v1.0.2-beta"))
    }

    @Test
    fun `versionCodeOf returns zero for garbage`() {
        assertEquals(0, UpdateManager.versionCodeOf("latest"))
        assertEquals(0, UpdateManager.versionCodeOf(""))
        assertEquals(0, UpdateManager.versionCodeOf("v"))
        assertEquals(0, UpdateManager.versionCodeOf("v-draft"))
    }
}
