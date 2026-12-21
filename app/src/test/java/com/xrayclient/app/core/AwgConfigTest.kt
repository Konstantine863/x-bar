package com.xrayclient.app.core

import java.util.Base64
import java.util.zip.Deflater
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AwgConfigTest {

    private val privateKey = "a".repeat(64)
    private val peerKey = "b".repeat(64)
    private val sharedKey = "c".repeat(64)
    private val headerKeyB64 = Base64.getEncoder().encodeToString(ByteArray(32) { 7 })
    private val headerKeyHex = "07".repeat(32)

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

    private val confV3 = """
        [Interface]
        PrivateKey = $privateKey
        Address = 10.8.1.3/32
        DNS = 1.1.1.1, 1.0.0.1
        MTU = 1376
        Jc = 4
        Jmin = 10
        Jmax = 50
        S1 = 12
        S2 = 12
        S3 = 12
        S4 = 12
        H1 = 1
        H2 = 2
        H3 = 3
        H4 = 4
        HeaderProtectionKey = $headerKeyB64
        RekeyAfterTime = 100-120
        RekeyTimeout = 3-7
        RejectAfterTime = 150-180
        KeepaliveTimeout = 5-15
        MaxHandshakeAttempts = 15-20
        RandomTrailers = on
        DisableCookies = on

        [Peer]
        PublicKey = $peerKey
        PresharedKey = $sharedKey
        AllowedIPs = 0.0.0.0/0, ::/0
        Endpoint = 94.183.254.106:34000
        PersistentKeepalive = 25-35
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
        assertEquals("25", cfg.keepalive)
        assertEquals(listOf("0.0.0.0/0"), cfg.allowedIps)
        assertEquals(
            listOf("jc" to "4", "jmin" to "50", "jmax" to "1000", "s1" to "20", "s2" to "30",
                "h1" to "1234567", "h4" to "7654321"),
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
    fun uapiContainsAwgV3FieldsAndRanges() {
        val cfg = AwgConfig.parse(confV3)!!
        assertEquals("25-35", cfg.keepalive)
        val lines = cfg.toUapi().lines()
        assertTrue("persistent_keepalive_interval=25-35" in lines)
        assertTrue("s3=12" in lines)
        assertTrue("s4=12" in lines)
        assertTrue("header_protection_key=$headerKeyHex" in lines)
        assertTrue("rekey_after_time=100-120" in lines)
        assertTrue("rekey_timeout=3-7" in lines)
        assertTrue("reject_after_time=150-180" in lines)
        assertTrue("keepalive_timeout=5-15" in lines)
        assertTrue("max_handshake_attempts=15-20" in lines)
        assertTrue("random_trailers=true" in lines)
        assertTrue("disable_cookies=true" in lines)
        assertTrue(lines.indexOf("header_protection_key=$headerKeyHex") < lines.indexOf("replace_peers=true"))
    }

    @Test
    fun parsesAmneziaVpnKeyWithDnsPlaceholdersAndMtu() {
        val privateB64 = Base64.getEncoder().encodeToString(ByteArray(32) { 1 })
        val peerB64 = Base64.getEncoder().encodeToString(ByteArray(32) { 2 })
        val pskB64 = Base64.getEncoder().encodeToString(ByteArray(32) { 3 })
        val inner = """
            [Interface]
            Address = 10.8.1.3/32
            DNS = ${'$'}PRIMARY_DNS, ${'$'}SECONDARY_DNS
            PrivateKey = $privateB64
            Jc = 4
            Jmin = 10
            Jmax = 50
            S1 = 12
            S2 = 12
            S3 = 12
            S4 = 12
            H1 = 1
            H2 = 2
            H3 = 3
            H4 = 4
            HeaderProtectionKey = $headerKeyB64
            RandomTrailers = on
            DisableCookies = on

            [Peer]
            PublicKey = $peerB64
            PresharedKey = $pskB64
            AllowedIPs = 0.0.0.0/0, ::/0
            Endpoint = awg.example.com:34000
            PersistentKeepalive = 25-35
        """.trimIndent()
        val last = buildJsonObject {
            put("config", JsonPrimitive(inner))
            put("mtu", JsonPrimitive(1376))
            put("hostName", JsonPrimitive("awg.example.com"))
            put("port", JsonPrimitive(34000))
        }
        val root = buildJsonObject {
            put("containers", buildJsonArray {
                addJsonObject {
                    put("container", JsonPrimitive("amnezia-awg2"))
                    put("awg", buildJsonObject {
                        put("last_config", JsonPrimitive(last.toString()))
                        put("protocol_version", JsonPrimitive("3.1"))
                    })
                }
            })
            put("dns1", JsonPrimitive("1.1.1.1"))
            put("dns2", JsonPrimitive("1.0.0.1"))
        }
        val json = root.toString().toByteArray(Charsets.UTF_8)
        val deflater = Deflater()
        deflater.setInput(json)
        deflater.finish()
        val compressed = ByteArray(json.size + 64)
        val n = deflater.deflate(compressed)
        deflater.end()
        val raw = ByteArray(4 + n)
        raw[0] = (n ushr 24).toByte()
        raw[1] = (n ushr 16).toByte()
        raw[2] = (n ushr 8).toByte()
        raw[3] = n.toByte()
        System.arraycopy(compressed, 0, raw, 4, n)
        val key = "vpn://" + Base64.getUrlEncoder().withoutPadding().encodeToString(raw)

        val cfg = AwgConfig.parse(key)!!
        assertEquals(1376, cfg.mtu)
        assertEquals(listOf("1.1.1.1", "1.0.0.1"), cfg.dns)
        assertEquals("awg.example.com", cfg.endpointHost)
        assertEquals(34000, cfg.endpointPort)
        assertEquals("25-35", cfg.keepalive)
        assertEquals("01".repeat(32), cfg.privateKey)
        assertTrue(cfg.obfuscation.contains("header_protection_key" to headerKeyHex))
        assertTrue(cfg.obfuscation.contains("random_trailers" to "true"))
        assertTrue(cfg.obfuscation.contains("disable_cookies" to "true"))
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
