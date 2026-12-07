package com.xrayclient.app.util

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * maskUrl на JVM: android.net.Uri — заглушка AGP, поэтому проверяем только
 * контракт «нет схемы/мусор → "***"» и что функция не бросает исключение.
 * Маскирование реального URL требует Robolectric/instrumentation.
 */
class AppLogTest {

    @Test
    fun `maskUrl replaces empty input with placeholder`() {
        assertEquals("***", AppLog.maskUrl(""))
        assertEquals("***", AppLog.maskUrl("   "))
    }

    @Test
    fun `maskUrl replaces scheme-less input with placeholder`() {
        assertEquals("***", AppLog.maskUrl("not a url"))
        assertEquals("***", AppLog.maskUrl("example.com/path?token=secret"))
        assertEquals("***", AppLog.maskUrl("#"))
        assertEquals("***", AppLog.maskUrl("%%%"))
    }

    @Test
    fun `log calls do not throw without init under unit-test stubs`() {
        AppLog.setVerbose(false)
        AppLog.d("Test", "debug")
        AppLog.i("Test", "info")
        AppLog.w("Test", "warn")
        AppLog.e("Test", "error", IllegalStateException("boom"))
        AppLog.setVerbose(true)
    }
}
