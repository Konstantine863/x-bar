package com.xrayclient.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Только чистые константы/дефолты DataStoreManager: остальное (load.../save...)
 * требует Context и DataStore → instrumentation.
 */
class DataStoreDefaultsTest {

    @Test
    fun `public default constants have stable values`() {
        assertEquals("default", DataStoreManager.DEFAULT_BACKGROUND_MODE)
        assertEquals("", DataStoreManager.DEFAULT_BACKGROUND_URI)
        assertEquals(0.45f, DataStoreManager.DEFAULT_BACKGROUND_DIM, 0f)
        assertFalse(DataStoreManager.DEFAULT_BACKGROUND_BLUR)
        assertEquals("proxy-head", DataStoreManager.DEFAULT_PING_METHOD)
        assertEquals("double", DataStoreManager.DEFAULT_PING_VIAPROXY)
        assertEquals("5", DataStoreManager.DEFAULT_PING_TIMEOUT)
        assertEquals("https://www.gstatic.com/generate_204", DataStoreManager.DEFAULT_PING_URL)
        assertEquals("time", DataStoreManager.DEFAULT_PING_RESULT)
    }

    @Test
    fun `notification lines default to all hidden`() {
        val lines = DataStoreManager.NotificationLines()

        assertFalse(lines.speed)
        assertFalse(lines.traffic)
        assertFalse(lines.connection)
        assertFalse(lines.duration)
        assertFalse(lines.ip)
    }

    @Test
    fun `notification lines copy keeps other flags`() {
        val lines = DataStoreManager.NotificationLines().copy(speed = true, ip = true)

        assertTrue(lines.speed)
        assertTrue(lines.ip)
        assertFalse(lines.traffic)
        assertFalse(lines.connection)
        assertFalse(lines.duration)
    }
}
