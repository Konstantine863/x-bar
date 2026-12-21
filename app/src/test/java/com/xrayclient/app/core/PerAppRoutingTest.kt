package com.xrayclient.app.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PerAppRoutingTest {
    @Test
    fun togglingAppInOneListRemovesItFromOther() {
        val a = PerAppSelection().toggle("com.a", toVpn = true)
        assertTrue(a.allowlist)
        assertEquals(setOf("com.a"), a.vpn)
        assertTrue(a.direct.isEmpty())

        val b = a.toggle("com.a", toVpn = false)
        assertEquals(setOf("com.a"), b.direct)
        assertTrue(b.vpn.isEmpty())
        assertFalse(b.allowlist)
    }

    @Test
    fun togglingAgainRemovesFromSameList() {
        val a = PerAppSelection().toggle("com.a", toVpn = false).toggle("com.a", toVpn = false)
        assertTrue(a.direct.isEmpty())
        assertTrue(a.vpn.isEmpty())
    }

    @Test
    fun allowlistOnlyWhenVpnListNonEmpty() {
        assertFalse(PerAppSelection(direct = setOf("com.a")).allowlist)
        assertTrue(PerAppSelection(vpn = setOf("com.a")).allowlist)
    }

    @Test
    fun selectAllMovesAppsToActiveListAndClearsOther() {
        val s = PerAppSelection(vpn = setOf("old"), direct = setOf("x", "y"))
            .selectAll(listOf("x", "y", "z"), toVpn = true)
        assertEquals(setOf("old", "x", "y", "z"), s.vpn)
        assertTrue(s.direct.isEmpty())
        val d = PerAppSelection(vpn = setOf("a", "b")).selectAll(listOf("a"), toVpn = false)
        assertEquals(setOf("a"), d.direct)
        assertEquals(setOf("b"), d.vpn)
    }

    @Test
    fun clearListClearsOnlySelectedList() {
        val s = PerAppSelection(vpn = setOf("a"), direct = setOf("b"))
        assertEquals(PerAppSelection(direct = setOf("b")), s.clearList(toVpn = true))
        assertEquals(PerAppSelection(vpn = setOf("a")), s.clearList(toVpn = false))
    }
}
