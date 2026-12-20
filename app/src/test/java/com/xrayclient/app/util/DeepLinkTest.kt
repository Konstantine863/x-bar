package com.xrayclient.app.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DeepLinkTest {
    @Test
    fun parsesRawSubscriptionUrlWithoutDoubleDecoding() {
        val sub = "https://sub.example/path?token=a%2Bb&x=1"
        assertEquals(sub, parseXbarImportLink("xbar://import/$sub"))
    }

    @Test
    fun decodesEncodedSubscriptionUrlOnce() {
        val sub = "https://sub.example/path?token=a%2Bb&x=1"
        val encoded = java.net.URLEncoder.encode(sub, Charsets.UTF_8.name())
        assertEquals(sub, parseXbarImportLink("xbar://import/$encoded"))
    }

    @Test
    fun preservesPlusInEncodedLink() {
        val link = "xbar://import/https%3A%2F%2Fsub.example%2F?token=a+b"
        assertEquals("https://sub.example/?token=a+b", parseXbarImportLink(link))
    }

    @Test
    fun parsesQueryUrlFormRawAndEncoded() {
        val sub = "https://sub.example/path?token=a%2Bb&x=1"
        assertEquals(sub, parseXbarImportLink("xbar://import?url=$sub"))
        val encoded = java.net.URLEncoder.encode(sub, Charsets.UTF_8.name())
        assertEquals(sub, parseXbarImportLink("xbar://import?url=$encoded"))
        assertEquals(sub, parseXbarImportLink("xbar://import/?url=$encoded"))
    }

    @Test
    fun rejectsOtherSchemesHostsAndPayloads() {
        assertNull(parseXbarImportLink("https://sub.example/x"))
        assertNull(parseXbarImportLink("xbar://add/https://sub.example/x"))
        assertNull(parseXbarImportLink("xbar://import/vless://abc"))
        assertNull(parseXbarImportLink("other://import/https://sub.example/x"))
        assertNull(parseXbarImportLink("xbar://import?url="))
        assertNull(parseXbarImportLink("xbar://import?link=https://sub.example/x"))
        assertNull(parseXbarImportLink(""))
    }
}
