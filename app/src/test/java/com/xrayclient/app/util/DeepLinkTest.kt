package com.xrayclient.app.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DeepLinkTest {
    @Test
    fun parsesRawSubscriptionUrlWithoutDoubleDecoding() {
        val sub = "https://sub.example/path?token=a%2Bb&x=1"
        assertEquals(sub, parseIncyImportLink("incy://import/$sub"))
    }

    @Test
    fun decodesEncodedSubscriptionUrlOnce() {
        val sub = "https://sub.example/path?token=a%2Bb&x=1"
        val encoded = java.net.URLEncoder.encode(sub, Charsets.UTF_8.name())
        assertEquals(sub, parseIncyImportLink("incy://import/$encoded"))
    }

    @Test
    fun preservesPlusInEncodedLink() {
        val link = "incy://import/https%3A%2F%2Fsub.example%2F?token=a+b"
        assertEquals("https://sub.example/?token=a+b", parseIncyImportLink(link))
    }

    @Test
    fun rejectsOtherSchemesHostsAndPayloads() {
        assertNull(parseIncyImportLink("https://sub.example/x"))
        assertNull(parseIncyImportLink("incy://add/https://sub.example/x"))
        assertNull(parseIncyImportLink("incy://import/vless://abc"))
        assertNull(parseIncyImportLink(""))
    }
}
