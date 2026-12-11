package com.xrayclient.app.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AwgConfigTest {

    private val privateKey = "a".repeat(64)
    private val peerKey = "b".repeat(64)
    private val sharedKey = "c".repeat(64)

    private val conf = """
        [Interface]
        PrivateKey = $privateKey
        Address = 10.8.1.2/32, fd00::2/128
        DNS = 1.1.1.1, 8.8.8.8
        MTU = 1280
        Jc = 4
        Jmin = 50
        Jmax = 1000
        S1 = 20
        S2 = 30
        H1 = 1234567
        H4 = 7654321

        [Peer]
        PublicKey = $peerKey
        PresharedKey = $sharedKey
        AllowedIPs = 0.0.0.0/0
        Endpoint = awg.example.com:51821
        PersistentKeepalive = 25
    """.trimIndent()

    @Test
    fun parsesInterfaceAndPeer() {
        val cfg = AwgConfig.parse(conf)!!
        assertEquals(privateKey, cfg.privateKey)
        assertEquals(peerKey, cfg.peerPublicKey)
        assertEquals(sharedKey, cfg.presharedKey)
        assertEquals(listOf("10.8.1.2/32", "fd00::2/128"), cfg.addresses)
        assertEquals(listOf("1.1.1.1", "8.8.8.8"), cfg.dns)
        assertEquals(1280, cfg.mtu)
        assertEquals("awg.example.com", cfg.endpointHost)
        assertEquals(51821, cfg.endpointPort)
        assertEquals(25, cfg.keepalive)
        assertEquals(listOf("0.0.0.0/0"), cfg.allowedIps)
        assertEquals(
            listOf("jc" to 4L, "jmin" to 50L, "jmax" to 1000L, "s1" to 20L, "s2" to 30L,
                "h1" to 1234567L, "h4" to 7654321L),
            cfg.obfuscation
        )
    }

    @Test
    fun uapiContainsKeysPeersAndObfuscation() {
        val uapi = AwgConfig.parse(conf)!!.toUapi()
        val lines = uapi.lines()
        assertTrue(lines[0] == "private_key=$privateKey")
        assertTrue("public_key=$peerKey" in lines)
        assertTrue("preshared_key=$sharedKey" in lines)
        assertTrue("endpoint=awg.example.com:51821" in lines)
        assertTrue("persistent_keepalive_interval=25" in lines)
        assertTrue("allowed_ip=0.0.0.0/0" in lines)
        assertTrue("jc=4" in lines)
        assertTrue("h4=7654321" in lines)
    }

    @Test
    fun addressPartsFallBackToFullPrefix() {
        val parts = AwgConfig.parse(conf)!!.addressParts()
        assertEquals(listOf("10.8.1.2" to 32, "fd00::2" to 128), parts)
    }

    @Test
    fun ipv6EndpointInBracketsIsSplit() {
        val ipv6 = conf.replace("Endpoint = awg.example.com:51821", "Endpoint = [2001:db8::1]:51821")
        val cfg = AwgConfig.parse(ipv6)!!
        assertEquals("2001:db8::1", cfg.endpointHost)
        assertEquals(51821, cfg.endpointPort)
        assertTrue("endpoint=[2001:db8::1]:51821" in cfg.toUapi().lines())
    }

    @Test
    fun rejectsConfWithoutKeys() {
        assertNull(AwgConfig.parse("[Interface]\nAddress = 10.0.0.1/32\n"))
        assertNull(AwgConfig.parse("not a wireguard config"))
    }
}
