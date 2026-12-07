package com.xrayclient.app.service

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Чистые хелперы ProxyService, вынесенные из Android-кода без изменения поведения:
 * разбор group-id, нормализация mux-quic, строковая проверка CIDR.
 */
class ProxyServicePureTest {

    @Test
    fun `groupKeyOf parses provider and group`() {
        assertEquals("prov-1" to "Группа", ProxyService.groupKeyOf("group:prov-1|Группа"))
        assertEquals("prov-1" to "a b", ProxyService.groupKeyOf("group:prov-1|a b"))
    }

    @Test
    fun `groupKeyOf returns null for ordinary servers and malformed group ids`() {
        assertNull(ProxyService.groupKeyOf("srv-123"))
        assertNull(ProxyService.groupKeyOf(""))
        assertNull(ProxyService.groupKeyOf("group:"))
        assertNull(ProxyService.groupKeyOf("group:|Group"))
        assertNull(ProxyService.groupKeyOf("group:prov|"))
    }

    @Test
    fun `normalizeMuxQuic maps accept to allow and unknown to skip`() {
        assertEquals("allow", ProxyService.normalizeMuxQuic("accept"))
        assertEquals("allow", ProxyService.normalizeMuxQuic("  ACCEPT "))
        assertEquals("allow", ProxyService.normalizeMuxQuic("allow"))
        assertEquals("reject", ProxyService.normalizeMuxQuic("Reject"))
        assertEquals("skip", ProxyService.normalizeMuxQuic("skip"))
        assertEquals("skip", ProxyService.normalizeMuxQuic(""))
        assertEquals("skip", ProxyService.normalizeMuxQuic("garbage"))
    }

    @Test
    fun `parseCidrParts accepts valid IPv4 prefixes and trims input`() {
        assertEquals("10.0.0.0" to 8, ProxyService.parseCidrParts("10.0.0.0/8"))
        assertEquals("192.168.0.0" to 16, ProxyService.parseCidrParts(" 192.168.0.0 / 16 "))
        assertEquals("0.0.0.0" to 0, ProxyService.parseCidrParts("0.0.0.0/0"))
    }

    @Test
    fun `parseCidrParts rejects malformed prefixes`() {
        assertNull(ProxyService.parseCidrParts("10.0.0.0"))
        assertNull(ProxyService.parseCidrParts("/8"))
        assertNull(ProxyService.parseCidrParts("10.0.0.0/33"))
        assertNull(ProxyService.parseCidrParts("10.0.0.0/-1"))
        assertNull(ProxyService.parseCidrParts("10.0.0.0/abc"))
        assertNull(ProxyService.parseCidrParts(""))
    }
}
