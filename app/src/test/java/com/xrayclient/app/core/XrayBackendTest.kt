package com.xrayclient.app.core

import org.junit.Assert.assertEquals
import org.junit.Test

class XrayBackendTest {
    @Test
    fun defaultsToGoForMissingOrUnknownPreference() {
        assertEquals(XrayBackend.GO, XrayBackend.fromStored(null))
        assertEquals(XrayBackend.GO, XrayBackend.fromStored(""))
        assertEquals(XrayBackend.GO, XrayBackend.fromStored("unknown"))
        assertEquals(XrayBackend.GO, XrayBackend.fromStored("go"))
    }

    @Test
    fun recognizesRustCaseInsensitivelyAndTrimsWhitespace() {
        assertEquals(XrayBackend.RUST, XrayBackend.fromStored("rust"))
        assertEquals(XrayBackend.RUST, XrayBackend.fromStored(" RUST "))
        assertEquals("go", XrayBackend.GO.storedValue)
        assertEquals("rust", XrayBackend.RUST.storedValue)
    }
}
