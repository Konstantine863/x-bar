package com.xrayclient.app

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.xrayclient.app.core.AwgConfig
import com.xrayclient.app.core.XrayCore
import com.xrayclient.app.data.SubscriptionManager
import com.xrayclient.app.model.Protocol
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Hysteria2 и AmneziaWG на реальном Android. Отличие от юнит-тестов принципиальное:
 * ключи .conf здесь декодирует настоящий android.util.Base64 (на JVM его заглушка
 * возвращает null), а конфиг собирается тем же кодом, что отдаётся ядру.
 */
@RunWith(AndroidJUnit4::class)
class ProtocolsOnDeviceTest {

    private val manager = SubscriptionManager(
        InstrumentationRegistry.getInstrumentation().targetContext
    )

    private val awgConf = """
        [Interface]
        PrivateKey = AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=
        Address = 10.13.13.2/32, fd00::2/128
        DNS = 1.1.1.1
        MTU = 1280
        Jc = 4
        Jmin = 50
        Jmax = 1000
        S1 = 20
        S2 = 30
        H1 = 1234567
        H4 = 7654321

        [Peer]
        PublicKey = AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=
        AllowedIPs = 0.0.0.0/0, ::/0
        Endpoint = 203.0.113.7:51821
        PersistentKeepalive = 25
    """.trimIndent()

    @Test
    fun awgConfWithBase64KeysBecomesServer() = runBlocking {
        val server = manager.parseText(awgConf).single()

        assertEquals(Protocol.AmneziaWG, server.protocol)
        assertEquals("203.0.113.7", server.address)
        assertEquals(51821, server.port)
        assertEquals(awgConf, server.awgConfig)

        val cfg = AwgConfig.parse(server.awgConfig)
        assertNotNull(cfg)
        val parsed = cfg!!
        // 32 байта base64 -> 64 hex-символа: uapi принимает только hex.
        assertEquals(64, parsed.privateKey.length)
        assertEquals(64, parsed.peerPublicKey.length)
        assertEquals(1280, parsed.mtu)
        val uapi = parsed.toUapi().lines()
        assertTrue("private_key=" + parsed.privateKey in uapi)
        assertTrue("jc=4" in uapi)
    }

    @Test
    fun awgConfWithoutKeysIsSkipped() = runBlocking {
        val servers = manager.parseText(
            "[Interface]\nAddress = 10.0.0.1/32\n[Peer]\nEndpoint = 1.2.3.4:51820"
        )
        assertTrue(servers.isEmpty())
    }

    @Test
    fun hysteriaLinkBuildsHysteriaTransport() = runBlocking {
        val link = "hysteria2://auth-pass@h.example.com:8443" +
            "?sni=cdn.example.com&obfs=salamander&obfs-password=mask#H2"
        val server = manager.parseText(link).single()
        assertEquals(Protocol.Hysteria2, server.protocol)

        val outbound = Json.parseToJsonElement(XrayCore.buildConfig(server, socksPort = 10809))
            .jsonObject.getValue("outbounds").jsonArray.first().jsonObject
        assertEquals("hysteria", outbound.getValue("protocol").jsonPrimitive.content)

        val stream = outbound.getValue("streamSettings").jsonObject
        assertEquals("hysteria", stream.getValue("network").jsonPrimitive.content)
        assertEquals("tls", stream.getValue("security").jsonPrimitive.content)
    }
}
