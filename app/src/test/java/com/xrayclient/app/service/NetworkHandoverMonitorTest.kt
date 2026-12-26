package com.xrayclient.app.service

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Regression tests for the pure NetworkCapabilities -> PhysicalNetwork mapper (T003).
 * Transport ints are javap-verified android.net.NetworkCapabilities constants (android-35);
 * no Android class is ever loaded.
 */
class NetworkHandoverMonitorTest {

    private fun map(
        token: Long = 7L,
        transports: Set<Int> = setOf(1),
        hasInternet: Boolean = true,
        hasNotVpn: Boolean = true,
        validated: Boolean = true,
    ) = mapPhysicalNetwork(token, transports, hasInternet, hasNotVpn, validated)

    @Test
    fun networkWithoutNotVpnCapabilityIsFilteredOut() {
        assertNull(map(hasNotVpn = false))
    }

    @Test
    fun vpnTransportIsFilteredOut() {
        assertNull(map(transports = setOf(4)))
        assertNull(map(transports = setOf(1, 4)))
    }

    @Test
    fun knownTransportsMapOneToOne() {
        assertEquals(
            setOf(PhysicalTransport.CELLULAR),
            map(transports = setOf(0))?.transports,
        )
        assertEquals(
            setOf(PhysicalTransport.WIFI),
            map(transports = setOf(1))?.transports,
        )
        assertEquals(
            setOf(PhysicalTransport.ETHERNET),
            map(transports = setOf(3))?.transports,
        )
    }

    @Test
    fun unknownNonVpnTransportsCollapseToOtherPhysical() {
        assertEquals(
            setOf(
                PhysicalTransport.WIFI,
                PhysicalTransport.CELLULAR,
                PhysicalTransport.OTHER_PHYSICAL,
            ),
            map(transports = setOf(1, 0, 2, 6, 10))?.transports,
        )
    }

    @Test
    fun internetAndValidationFlagsPassThrough() {
        assertFalse(map(hasInternet = false)!!.usable)
        assertFalse(map(validated = false)!!.validated)
        assertTrue(map()!!.usable)
        assertEquals(7L, map()!!.token)
    }

    @Test
    fun emptyTransportSetYieldsUnusableNetwork() {
        val net = map(transports = emptySet())
        assertFalse(net!!.usable)
        assertTrue(net.transports.isEmpty())
    }
}
