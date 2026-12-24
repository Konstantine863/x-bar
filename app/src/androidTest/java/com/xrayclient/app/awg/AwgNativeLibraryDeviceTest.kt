package com.xrayclient.app.awg

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.xrayclient.awg.Awg
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AwgNativeLibraryDeviceTest {
    @Test
    fun nativeBridgeLoadsAndReportsStoppedState() {
        // Static initializer loads libawg.so; on a 32-bit build this only succeeds with an ARMv7 library.
        assertEquals("", Awg.stats())
        Awg.stop()
    }
}
