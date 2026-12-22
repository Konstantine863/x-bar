package com.xrayclient.app.service

import com.xrayclient.app.core.XrayCore
import com.xrayclient.app.core.XraySettings
import com.xrayclient.app.model.Managed
import com.xrayclient.app.model.Protocol
import com.xrayclient.app.model.Provider
import com.xrayclient.app.model.Server
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Сборка JSON xray-core (то, что ProxyService отдаёт ядру): inbound/outbound,
 * transport/TLS/REALITY, mux, sniffing, fragment, DNS, stats, socks-auth, групповой конфиг.
 * Без Android: единственный Android-вызов по пути — AppLog (unitTests.returnDefaultValues).
 */
class XrayCoreConfigTest {

    // ---------- helpers ----------

    private fun parse(raw: String): JsonObject = Json.parseToJsonElement(raw).jsonObject
    private fun JsonObject.obj(key: String): JsonObject = getValue(key).jsonObject
    private fun JsonObject.arr(key: String): JsonArray = getValue(key).jsonArray
    private fun JsonObject.str(key: String): String = getValue(key).jsonPrimitive.content
    private fun JsonObject.num(key: String): Int = getValue(key).jsonPrimitive.content.toInt()
    private fun JsonObject.bool(key: String): Boolean = getValue(key).jsonPrimitive.boolean
    private fun JsonObject.hasKey(key: String): Boolean = containsKey(key)

    private fun server(
        protocol: Protocol = Protocol.VLESS,
        name: String = "node",
        address: String = "vpn.example.com",
        port: Int = 443,
        uuid: String = "uuid-1",
        username: String = "",
        password: String = "",
        method: String = "",
        alterId: Int = 0,
        network: String = "tcp",
        path: String = "",
        host: String = "",
        serviceName: String = "",
        tls: String = "none",
        sni: String = "",
        alpn: String = "",
        fingerprint: String = "",
        publicKey: String = "",
        shortId: String = "",
        allowInsecure: Boolean = false,
        flow: String = "",
        obfs: String = "",
        obfsPassword: String = "",
        streamJson: String = "",
    ) = Server(
        id = "srv-$name",
        name = name,
        providerId = "prov",
        protocol = protocol,
        address = address,
        port = port,
        uuid = uuid,
        username = username,
        password = password,
        method = method,
        alterId = alterId,
        network = network,
        path = path,
        host = host,
        serviceName = serviceName,
        tls = tls,
        sni = sni,
        alpn = alpn,
        fingerprint = fingerprint,
        publicKey = publicKey,
        shortId = shortId,
        allowInsecure = allowInsecure,
        flow = flow,
        obfs = obfs,
        obfsPassword = obfsPassword,
        streamJson = streamJson,
    )

    private val socksOnlyConfig = """
        {
          "inbounds": [
            {"tag":"socks-in","listen":"127.0.0.1","port":10808,"protocol":"socks",
             "settings":{"auth":"noauth","udp":true,"ip":"127.0.0.1"}}
          ],
          "outbounds": [
            {"tag":"proxy","protocol":"vless","streamSettings":{}}
          ]
        }
    """.trimIndent()

    // ---------- buildConfig: каркас ----------

    @Test
    fun `buildConfig writes log, stats, policy and socks inbound with requested port`() {
        val root = parse(XrayCore.buildConfig(server(), socksPort = 10888))

        assertEquals("warning", root.obj("log").str("loglevel"))
        assertTrue(root.obj("stats").isEmpty())
        assertTrue(root.obj("policy").obj("system").bool("statsOutboundUplink"))
        assertTrue(root.obj("policy").obj("system").bool("statsOutboundDownlink"))

        val inbound = root.arr("inbounds")[0].jsonObject
        assertEquals("socks-in", inbound.str("tag"))
        assertEquals("127.0.0.1", inbound.str("listen"))
        assertEquals(10888, inbound.num("port"))
        assertEquals("socks", inbound.str("protocol"))
        assertEquals("noauth", inbound.obj("settings").str("auth"))
        assertTrue(inbound.obj("settings").bool("udp"))
        assertFalse(inbound.hasKey("sniffing"))
    }

    @Test
    fun `buildConfig VLESS reality ws maps all server fields`() {
        val node = server(
            protocol = Protocol.VLESS,
            address = "vpn.example.com",
            port = 8443,
            uuid = "uuid-42",
            flow = "xtls-rprx-vision",
            network = "ws",
            path = "/ws",
            host = "cdn.example.com",
            tls = "reality",
            sni = "sni.example.com",
            fingerprint = "chrome",
            publicKey = "pubkey",
            shortId = "abcd",
        )
        val out = parse(XrayCore.buildConfig(node)).arr("outbounds")[0].jsonObject

        assertEquals("proxy", out.str("tag"))
        assertEquals("vless", out.str("protocol"))
        val vnext = out.obj("settings").arr("vnext")[0].jsonObject
        assertEquals("vpn.example.com", vnext.str("address"))
        assertEquals(8443, vnext.num("port"))
        val user = vnext.arr("users")[0].jsonObject
        assertEquals("uuid-42", user.str("id"))
        assertEquals("none", user.str("encryption"))
        assertEquals("xtls-rprx-vision", user.str("flow"))
        assertFalse(user.hasKey("alterId"))

        val stream = out.obj("streamSettings")
        assertEquals("ws", stream.str("network"))
        assertEquals("reality", stream.str("security"))
        val reality = stream.obj("realitySettings")
        assertEquals("sni.example.com", reality.str("serverName"))
        assertEquals("chrome", reality.str("fingerprint"))
        assertEquals("pubkey", reality.str("publicKey"))
        assertEquals("abcd", reality.str("shortId"))
        assertFalse(reality.hasKey("allowInsecure"))
        assertEquals("/ws", stream.obj("wsSettings").str("path"))
        assertEquals("cdn.example.com", stream.obj("wsSettings").obj("headers").str("Host"))
    }

    @Test
    fun `buildConfig VMess maps alterId and security instead of vless fields`() {
        val node = server(
            protocol = Protocol.VMess,
            uuid = "vmess-id",
            alterId = 64,
            flow = "ignored-flow",
            tls = "tls",
            sni = "sni.example.com",
        )
        val user = parse(XrayCore.buildConfig(node))
            .arr("outbounds")[0].jsonObject
            .obj("settings").arr("vnext")[0].jsonObject
            .arr("users")[0].jsonObject

        assertEquals("vmess-id", user.str("id"))
        assertEquals(64, user.num("alterId"))
        assertEquals("auto", user.str("security"))
        assertFalse(user.hasKey("encryption"))
        assertFalse(user.hasKey("flow"))
    }

    @Test
    fun `buildConfig TLS settings include alpn and allowInsecure, omit blank fields`() {
        val node = server(
            tls = "tls",
            sni = "sni.example.com",
            alpn = "h2, http/1.1",
            fingerprint = "firefox",
            allowInsecure = true,
        )
        val tls = parse(XrayCore.buildConfig(node))
            .arr("outbounds")[0].jsonObject
            .obj("streamSettings").obj("tlsSettings")

        assertEquals("sni.example.com", tls.str("serverName"))
        assertEquals("firefox", tls.str("fingerprint"))
        assertTrue(tls.bool("allowInsecure"))
        assertEquals(
            listOf("h2", "http/1.1"),
            tls.arr("alpn").map { it.jsonPrimitive.content },
        )
    }

    @Test
    fun `buildConfig Trojan and Shadowsocks use servers array`() {
        val trojan = parse(
            XrayCore.buildConfig(
                server(protocol = Protocol.Trojan, password = "t-pass", tls = "tls", sni = "t.example.com"),
            ),
        ).arr("outbounds")[0].jsonObject
        assertEquals("trojan", trojan.str("protocol"))
        val trojanSrv = trojan.obj("settings").arr("servers")[0].jsonObject
        assertEquals("t-pass", trojanSrv.str("password"))
        assertEquals("vpn.example.com", trojanSrv.str("address"))

        val ss = parse(
            XrayCore.buildConfig(server(protocol = Protocol.Shadowsocks, method = "aes-256-gcm", password = "ss-pass")),
        ).arr("outbounds")[0].jsonObject
        assertEquals("shadowsocks", ss.str("protocol"))
        val ssSrv = ss.obj("settings").arr("servers")[0].jsonObject
        assertEquals("aes-256-gcm", ssSrv.str("method"))
        assertEquals("ss-pass", ssSrv.str("password"))
    }

    @Test
    fun `buildConfig Socks adds users only when credentials are set`() {
        val withCreds = parse(
            XrayCore.buildConfig(server(protocol = Protocol.Socks, username = "u", password = "p")),
        ).arr("outbounds")[0].jsonObject
        val users = withCreds.obj("settings").arr("servers")[0].jsonObject.arr("users")
        assertEquals("u", users[0].jsonObject.str("user"))
        assertEquals("p", users[0].jsonObject.str("pass"))

        val withoutCreds = parse(XrayCore.buildConfig(server(protocol = Protocol.Socks)))
            .arr("outbounds")[0].jsonObject
        assertFalse(
            withoutCreds.obj("settings").arr("servers")[0].jsonObject.hasKey("users"),
        )
    }

    @Test
    fun `buildConfig Hysteria2 builds hysteria transport with tls auth and obfs`() {
        val node = server(
            protocol = Protocol.Hysteria2,
            port = 8443,
            password = "auth-pass",
            network = "hysteria",
            tls = "tls",
            sni = "cdn.example.com",
            allowInsecure = true,
            obfs = "salamander",
            obfsPassword = "obfs-pass",
        )
        val outbound = parse(XrayCore.buildConfig(node)).arr("outbounds")[0].jsonObject
        assertEquals("hysteria", outbound.str("protocol"))
        val settings = outbound.obj("settings")
        assertEquals(2, settings.num("version"))
        assertEquals("vpn.example.com", settings.str("address"))
        assertEquals(8443, settings.num("port"))

        val stream = outbound.obj("streamSettings")
        assertEquals("hysteria", stream.str("network"))
        assertEquals("tls", stream.str("security"))
        assertEquals("cdn.example.com", stream.obj("tlsSettings").str("serverName"))
        assertEquals("h3", stream.obj("tlsSettings").arr("alpn")[0].jsonPrimitive.content)
        val hysteria = stream.obj("hysteriaSettings")
        assertEquals(2, hysteria.num("version"))
        assertEquals("auth-pass", hysteria.str("auth"))
        val mask = stream.obj("finalmask").arr("udp")[0].jsonObject
        assertEquals("salamander", mask.str("type"))
        assertEquals("obfs-pass", mask.obj("settings").str("password"))
    }

    @Test
    fun `buildConfig maps h2 to http, xhttp and grpc settings`() {
        val http = parse(
            XrayCore.buildConfig(server(network = "h2", path = "/h", host = "h.example.com")),
        ).arr("outbounds")[0].jsonObject.obj("streamSettings")
        assertEquals("http", http.str("network"))
        assertEquals("/h", http.obj("httpSettings").str("path"))
        assertEquals("h.example.com", http.obj("httpSettings").arr("host")[0].jsonPrimitive.content)

        val xhttp = parse(
            XrayCore.buildConfig(server(network = "xhttp", path = "/x", host = "x.example.com")),
        ).arr("outbounds")[0].jsonObject.obj("streamSettings")
        assertEquals("xhttp", xhttp.str("network"))
        assertEquals("/x", xhttp.obj("xhttpSettings").str("path"))
        assertEquals("x.example.com", xhttp.obj("xhttpSettings").str("host"))

        val grpc = parse(
            XrayCore.buildConfig(server(network = "grpc", serviceName = "svc")),
        ).arr("outbounds")[0].jsonObject.obj("streamSettings")
        assertEquals("grpc", grpc.str("network"))
        assertEquals("svc", grpc.obj("grpcSettings").str("serviceName"))
    }

    @Test
    fun `buildConfig defaults blank ws path and unknown network or security to tcp and none`() {
        val ws = parse(XrayCore.buildConfig(server(network = "ws")))
            .arr("outbounds")[0].jsonObject.obj("streamSettings")
        assertEquals("/", ws.obj("wsSettings").str("path"))
        assertFalse(ws.obj("wsSettings").hasKey("headers"))

        val weird = parse(XrayCore.buildConfig(server(network = "quic", tls = "xtls")))
            .arr("outbounds")[0].jsonObject.obj("streamSettings")
        assertEquals("tcp", weird.str("network"))
        assertEquals("none", weird.str("security"))
        assertFalse(weird.hasKey("tlsSettings"))
        assertFalse(weird.hasKey("realitySettings"))
    }

    @Test
    fun `buildConfig prefers raw streamSettings from subscription`() {
        val raw = """{"network":"grpc","security":"tls","grpcSettings":{"serviceName":"raw"}}"""
        val stream = parse(
            XrayCore.buildConfig(
                server(network = "ws", path = "/ignored", tls = "reality", streamJson = raw),
            ),
        ).arr("outbounds")[0].jsonObject.obj("streamSettings")

        assertEquals("grpc", stream.str("network"))
        assertEquals("tls", stream.str("security"))
        assertEquals("raw", stream.obj("grpcSettings").str("serviceName"))
        assertFalse(stream.hasKey("wsSettings"))
        assertFalse(stream.hasKey("realitySettings"))
    }

    @Test
    fun `buildConfig falls back to generated streamSettings for invalid streamJson`() {
        val stream = parse(
            XrayCore.buildConfig(server(network = "ws", path = "/fallback", streamJson = "not-json")),
        ).arr("outbounds")[0].jsonObject.obj("streamSettings")

        assertEquals("ws", stream.str("network"))
        assertEquals("/fallback", stream.obj("wsSettings").str("path"))
    }

    // ---------- buildGroupConfig ----------

    @Test
    fun `buildGroupConfig builds leastPing cascade with fallback chain and routing`() {
        val nodes = listOf(
            server(name = "stable-link A", address = "a.example.com"),
            server(name = "white-link B", address = "b.example.com"),
            server(name = "cdn-link C", address = "c.example.com"),
            server(name = "plain D", address = "d.example.com"),
        )
        val root = parse(XrayCore.buildGroupConfig("G", nodes, socksPort = 10900))

        assertEquals(10900, root.arr("inbounds")[0].jsonObject.num("port"))

        val outbounds = root.arr("outbounds").map { it.jsonObject }
        assertEquals(listOf("node-0", "node-1", "node-2", "node-3"), outbounds.map { it.str("tag") })
        assertEquals("vless", outbounds[0].str("protocol"))
        assertEquals("a.example.com", outbounds[0].obj("settings").arr("vnext")[0].jsonObject.str("address"))

        val observatory = root.obj("burstObservatory")
        assertEquals(
            listOf("node-0", "node-1", "node-2", "node-3"),
            observatory.arr("subjectSelector").map { it.jsonPrimitive.content },
        )
        assertEquals(
            "https://cp.cloudflare.com/generate_204",
            observatory.obj("pingConfig").str("destination"),
        )

        val balancers = root.obj("routing").arr("balancers").map { it.jsonObject }
        assertEquals(
            listOf("balancer_stable", "balancer_white", "balancer_cdn", "balancer_other"),
            balancers.map { it.str("tag") },
        )
        assertEquals(listOf("node-0"), balancers[0].arr("selector").map { it.jsonPrimitive.content })
        assertEquals("leastPing", balancers[0].obj("strategy").str("type"))
        assertEquals(
            listOf("balancer_white", "balancer_cdn", "balancer_other", "block"),
            balancers.map { it.str("fallbackTag") },
        )

        val rule = root.obj("routing").arr("rules")[0].jsonObject
        assertEquals("field", rule.str("type"))
        assertEquals("socks-in", rule.arr("inboundTag")[0].jsonPrimitive.content)
        assertEquals("balancer_stable", rule.str("balancerTag"))
    }

    @Test
    fun `buildGroupConfig puts unprefixed nodes into balancer_other and matches lines case-insensitively`() {
        val nodes = listOf(
            server(name = "Stable-Link A"),
            server(name = "misc node"),
        )
        val balancers = parse(XrayCore.buildGroupConfig("G", nodes))
            .obj("routing").arr("balancers").map { it.jsonObject }

        assertEquals(listOf("balancer_stable", "balancer_other"), balancers.map { it.str("tag") })
        assertEquals("block", balancers.last().str("fallbackTag"))
    }

    @Test
    fun `buildGroupConfig rejects empty group`() {
        assertThrows(IllegalArgumentException::class.java) {
            XrayCore.buildGroupConfig("empty", emptyList())
        }
    }

    @Test
    fun `buildGroupConfig builds hysteria nodes`() {
        // Группа из подписки может целиком состоять из Hysteria2-узлов.
        val node = server(
            protocol = Protocol.Hysteria2, name = "h2", network = "hysteria", tls = "tls",
            password = "auth-pass", sni = "bar-com.ru", obfs = "salamander", obfsPassword = "mask"
        )
        val outbound = parse(XrayCore.buildGroupConfig("H", listOf(node))).arr("outbounds")
            .map { it.jsonObject }.single()

        assertEquals("hysteria", outbound.str("protocol"))
        assertEquals("hysteria", outbound.obj("streamSettings").str("network"))
        assertEquals("auth-pass", outbound.obj("streamSettings").obj("hysteriaSettings").str("auth"))
    }

    @Test
    fun `buildGroupConfig refuses amneziawg nodes`() {
        // AWG крутится нативным движком: попасть в xray-конфиг он не должен ни в группе, ни одиночно.
        val node = server(protocol = Protocol.AmneziaWG, name = "awg", network = "wireguard")
        assertThrows(IllegalStateException::class.java) {
            XrayCore.buildGroupConfig("A", listOf(node))
        }
        assertThrows(IllegalStateException::class.java) {
            XrayCore.buildConfig(node)
        }
    }

    // ---------- applyMux ----------

    @Test
    fun `applyMux adds mux block with defaults to proxy outbounds only`() {
        val config = """
            {"outbounds":[
              {"tag":"proxy","protocol":"vless","streamSettings":{}},
              {"tag":"ss","protocol":"shadowsocks","settings":{}},
              {"tag":"direct","protocol":"freedom"},
              {"tag":"dns","protocol":"dns"}
            ]}
        """.trimIndent()
        val outbounds = parse(XrayCore.applyMux(config, provider = null)).arr("outbounds").map { it.jsonObject }

        val mux = outbounds[0].obj("mux")
        assertTrue(mux.bool("enabled"))
        assertEquals(8, mux.num("concurrency"))
        assertEquals(8, mux.num("xudpConcurrency"))
        assertEquals("skip", mux.str("xudpProxyUDP443"))
        assertNotNull(outbounds[1].obj("mux"))
        assertFalse(outbounds[2].hasKey("mux"))
        assertFalse(outbounds[3].hasKey("mux"))
    }

    @Test
    fun `applyMux takes subscription params and maps quic accept to allow`() {
        val provider = Provider(
            params = mapOf(
                Managed.MUX_ENABLE to "1",
                Managed.MUX_TCP to "16",
                Managed.MUX_XUDP to "4",
                Managed.MUX_QUIC to "accept",
            ),
        )
        val mux = parse(XrayCore.applyMux(socksOnlyConfig, provider))
            .arr("outbounds")[0].jsonObject.obj("mux")

        assertEquals(16, mux.num("concurrency"))
        assertEquals(4, mux.num("xudpConcurrency"))
        assertEquals("allow", mux.str("xudpProxyUDP443"))
    }

    @Test
    fun `applyMux is no-op when disabled or nothing to apply`() {
        val disabledBySubscription = Provider(params = mapOf(Managed.MUX_ENABLE to "0"))
        assertSame(socksOnlyConfig, XrayCore.applyMux(socksOnlyConfig, disabledBySubscription))

        assertSame(socksOnlyConfig, XrayCore.applyMux(socksOnlyConfig, provider = null, muxEnabled = false))

        val noProxy = """{"outbounds":[{"tag":"direct","protocol":"freedom"}]}"""
        assertSame(noProxy, XrayCore.applyMux(noProxy, provider = null))

        assertSame("not json", XrayCore.applyMux("not json", provider = null))
    }

    @Test
    fun `applyMux keeps existing mux and skips xhttp outbounds`() {
        val config = """
            {"outbounds":[
              {"tag":"custom","protocol":"vless","mux":{"enabled":false,"concurrency":3},"streamSettings":{}},
              {"tag":"xhttp","protocol":"vless","streamSettings":{"network":"xhttp"}},
              {"tag":"splithttp","protocol":"vless","streamSettings":{"network":"splithttp"}},
              {"tag":"plain","protocol":"vless","streamSettings":{"network":"tcp"}}
            ]}
        """.trimIndent()
        val outbounds = parse(XrayCore.applyMux(config, provider = null))
            .arr("outbounds").map { it.jsonObject }

        val customMux = outbounds[0].obj("mux")
        assertFalse(customMux.bool("enabled"))
        assertEquals(3, customMux.num("concurrency"))
        assertFalse(outbounds[1].hasKey("mux"))
        assertFalse(outbounds[2].hasKey("mux"))
        assertTrue(outbounds[3].obj("mux").bool("enabled"))
    }

    // ---------- buildMultiConfig ----------

    @Test
    fun `buildMultiConfig routes each socks inbound to its own node`() {
        val config = parse(
            XrayCore.buildMultiConfig(
                servers = listOf(
                    server(name = "one", address = "one.example.com"),
                    server(name = "two", address = "two.example.com", port = 8443),
                ),
                ports = listOf(15001, 15002),
            )
        )

        val inbounds = config.arr("inbounds").map { it.jsonObject }
        assertEquals(listOf("ping-in-0", "ping-in-1"), inbounds.map { it.str("tag") })
        assertEquals(listOf(15001, 15002), inbounds.map { it.num("port") })
        assertTrue(inbounds.all { it.str("listen") == "127.0.0.1" && it.str("protocol") == "socks" })

        val outbounds = config.arr("outbounds").map { it.jsonObject }
        assertEquals(listOf("ping-out-0", "ping-out-1"), outbounds.map { it.str("tag") })
        val first = outbounds[0].obj("settings").arr("vnext")[0].jsonObject
        val second = outbounds[1].obj("settings").arr("vnext")[0].jsonObject
        assertEquals("one.example.com", first.str("address"))
        assertEquals(443, first.num("port"))
        assertEquals("two.example.com", second.str("address"))
        assertEquals(8443, second.num("port"))

        val rules = config.obj("routing").arr("rules").map { it.jsonObject }
        assertEquals(2, rules.size)
        rules.forEachIndexed { index, rule ->
            assertEquals("field", rule.str("type"))
            assertEquals(listOf("ping-in-$index"), rule.arr("inboundTag").map { it.jsonPrimitive.content })
            assertEquals("ping-out-$index", rule.str("outboundTag"))
        }
    }

    @Test
    fun `buildMultiConfig rejects empty or mismatched nodes and ports`() {
        assertThrows(IllegalArgumentException::class.java) {
            XrayCore.buildMultiConfig(emptyList(), emptyList())
        }
        assertThrows(IllegalArgumentException::class.java) {
            XrayCore.buildMultiConfig(listOf(server()), listOf(15001, 15002))
        }
        assertThrows(IllegalArgumentException::class.java) {
            XrayCore.buildMultiConfig(listOf(server(name = "one"), server(name = "two")), listOf(15001))
        }
    }

    // ---------- applyLocalSettings ----------

    @Test
    fun `applyLocalSettings rewrites socks port, adds http inbound and sniffing`() {
        val settings = XraySettings(
            socksPort = 12345,
            httpInbound = true,
            httpPort = 12346,
            sniffing = true,
            dnsJson = true,
            dnsLocal = true,
            fragment = false,
        )
        val root = parse(XrayCore.applyLocalSettings(socksOnlyConfig, settings))
        val inbounds = root.arr("inbounds").map { it.jsonObject }

        assertEquals(12345, inbounds[0].num("port"))
        assertEquals(listOf("socks-in", "http-in"), inbounds.map { it.str("tag") })
        val http = inbounds[1]
        assertEquals("http", http.str("protocol"))
        assertEquals(12346, http.num("port"))
        assertFalse(http.obj("settings").bool("allowTransparent"))
        assertTrue(http.obj("sniffing").bool("enabled"))
        assertEquals(
            listOf("http", "tls", "quic"),
            http.obj("sniffing").arr("destOverride").map { it.jsonPrimitive.content },
        )
        assertTrue(http.obj("sniffing").bool("routeOnly"))
        // dns-json включён — DNS-блок не трогаем
        assertFalse(root.hasKey("dns"))
    }

    @Test
    fun `applyLocalSettings skips http inbound when port equals socks port`() {
        val settings = XraySettings(socksPort = 10808, httpInbound = true, httpPort = 10808)
        val inbounds = parse(XrayCore.applyLocalSettings(socksOnlyConfig, settings))
            .arr("inbounds").map { it.jsonObject }

        assertEquals(listOf("socks-in"), inbounds.map { it.str("tag") })
    }

    @Test
    fun `applyLocalSettings removes existing http inbound when disabled`() {
        val withHttp = """
            {"inbounds":[
              {"tag":"socks-in","protocol":"socks","port":10808},
              {"tag":"http-in","protocol":"http","port":10809}
            ],"outbounds":[]}
        """.trimIndent()
        val inbounds = parse(
            XrayCore.applyLocalSettings(withHttp, XraySettings(socksPort = 10808, httpInbound = false)),
        ).arr("inbounds").map { it.jsonObject }

        assertEquals(listOf("socks-in"), inbounds.map { it.str("tag") })
    }

    @Test
    fun `applyLocalSettings adds socks inbound when config has none`() {
        val onlyOutbound = """{"inbounds":[],"outbounds":[{"tag":"proxy","protocol":"vless"}]}"""
        val inbounds = parse(XrayCore.applyLocalSettings(onlyOutbound, XraySettings(socksPort = 10888)))
            .arr("inbounds").map { it.jsonObject }

        assertEquals(1, inbounds.size)
        assertEquals("socks-in", inbounds[0].str("tag"))
        assertEquals(10888, inbounds[0].num("port"))
        assertEquals("noauth", inbounds[0].obj("settings").str("auth"))
    }

    @Test
    fun `applyLocalSettings keeps subscription sniffing and honours subscription override`() {
        val withSniffing = """
            {"inbounds":[{"tag":"socks-in","protocol":"socks","port":1,
              "sniffing":{"enabled":false,"destOverride":["http"]}}],"outbounds":[]}
        """.trimIndent()
        val kept = parse(XrayCore.applyLocalSettings(withSniffing, XraySettings(sniffing = true)))
            .arr("inbounds")[0].jsonObject.obj("sniffing")
        assertFalse(kept.bool("enabled"))

        val provider = Provider(params = mapOf("sniffing-enable" to "0"))
        val overridden = parse(
            XrayCore.applyLocalSettings(socksOnlyConfig, XraySettings(sniffing = true), provider),
        ).arr("inbounds")[0].jsonObject
        assertFalse(overridden.hasKey("sniffing"))
    }

    @Test
    fun `applyLocalSettings writes local DNS only when dns-json disabled and dns-local enabled`() {
        val settings = XraySettings(dnsJson = false, dnsLocal = true, dnsIp = "1.1.1.1", dnsDoh = "https://dns.google/dns-query")
        val dns = parse(XrayCore.applyLocalSettings(socksOnlyConfig, settings)).obj("dns")
        assertEquals(
            listOf("1.1.1.1", "https://dns.google/dns-query"),
            dns.arr("servers").map { it.jsonPrimitive.content },
        )

        val noDoh = parse(
            XrayCore.applyLocalSettings(socksOnlyConfig, settings.copy(dnsDoh = "")),
        ).obj("dns")
        assertEquals(listOf("1.1.1.1"), noDoh.arr("servers").map { it.jsonPrimitive.content })

        val disabled = parse(XrayCore.applyLocalSettings(socksOnlyConfig, settings.copy(dnsLocal = false)))
        assertFalse(disabled.hasKey("dns"))
    }

    @Test
    fun `applyLocalSettings chains fragment as dialerProxy and appends freedom outbound`() {
        val config = """
            {"inbounds":[],"outbounds":[
              {"tag":"proxy","protocol":"vless","streamSettings":{"sockopt":{"mark":255}}},
              {"tag":"direct","protocol":"freedom"}
            ]}
        """.trimIndent()
        val outbounds = parse(
            XrayCore.applyLocalSettings(config, XraySettings(fragment = true)),
        ).arr("outbounds").map { it.jsonObject }

        assertEquals(listOf("proxy", "direct", "fragment"), outbounds.map { it.str("tag") })
        val sockopt = outbounds[0].obj("streamSettings").obj("sockopt")
        assertEquals("fragment", sockopt.str("dialerProxy"))
        assertEquals(255, sockopt.num("mark"))
        assertFalse(outbounds[1].hasKey("streamSettings"))

        val fragment = outbounds[2]
        assertEquals("freedom", fragment.str("protocol"))
        assertEquals("tlshello", fragment.obj("settings").obj("fragment").str("packets"))
        assertEquals("100-200", fragment.obj("settings").obj("fragment").str("length"))
        assertEquals("10-20", fragment.obj("settings").obj("fragment").str("interval"))
    }

    @Test
    fun `applyLocalSettings is idempotent`() {
        val settings = XraySettings(
            socksPort = 12345,
            httpInbound = true,
            httpPort = 12346,
            sniffing = true,
            fragment = true,
        )
        val once = XrayCore.applyLocalSettings(socksOnlyConfig, settings)
        val twice = XrayCore.applyLocalSettings(once, settings)

        assertEquals(once, twice)
    }

    @Test
    fun `applyLocalSettings leaves invalid json untouched`() {
        assertSame("not json", XrayCore.applyLocalSettings("not json", XraySettings()))
    }

    // ---------- applySocksAuth ----------

    @Test
    fun `applySocksAuth writes password auth for manual user`() {
        val settings = parse(XrayCore.applySocksAuth(socksOnlyConfig, "user", "pass"))
            .arr("inbounds")[0].jsonObject.obj("settings")

        assertEquals("password", settings.str("auth"))
        assertTrue(settings.bool("udp"))
        assertEquals("127.0.0.1", settings.str("ip"))
        val account = settings.arr("accounts")[0].jsonObject
        assertEquals("user", account.str("user"))
        assertEquals("pass", account.str("pass"))
    }

    @Test
    fun `applySocksAuth falls back to noauth for empty user and skips configs without socks`() {
        val noauth = parse(XrayCore.applySocksAuth(socksOnlyConfig, "", "orphan-pass"))
            .arr("inbounds")[0].jsonObject.obj("settings")
        assertEquals("noauth", noauth.str("auth"))
        assertFalse(noauth.hasKey("accounts"))

        val noSocks = """{"inbounds":[{"tag":"http-in","protocol":"http"}]}"""
        assertSame(noSocks, XrayCore.applySocksAuth(noSocks, "user", "pass"))
    }

    // ---------- ensureStats / withSocksPort / describePanelBalancing ----------

    @Test
    fun `ensureStats adds stats and policy flags preserving existing values`() {
        val root = parse(XrayCore.ensureStats("""{"inbounds":[]}"""))
        assertTrue(root.obj("stats").isEmpty())
        assertTrue(root.obj("policy").obj("system").bool("statsOutboundUplink"))

        val partial = parse(
            XrayCore.ensureStats(
                """{"stats":{"inbound":[]},"policy":{"system":{"statsOutboundUplink":false}}}""",
            ),
        )
        assertTrue(partial.obj("stats").arr("inbound").isEmpty())
        assertFalse(partial.obj("policy").obj("system").bool("statsOutboundUplink"))
        assertTrue(partial.obj("policy").obj("system").bool("statsOutboundDownlink"))
    }

    @Test
    fun `withSocksPort rewrites only socks inbound and is safe on garbage`() {
        val config = """
            {"inbounds":[
              {"tag":"socks-in","protocol":"socks","port":10808},
              {"tag":"http-in","protocol":"http","port":10809}
            ]}
        """.trimIndent()
        val inbounds = parse(XrayCore.withSocksPort(config, 9999)).arr("inbounds").map { it.jsonObject }

        assertEquals(9999, inbounds[0].num("port"))
        assertEquals(10809, inbounds[1].num("port"))

        assertSame("not json", XrayCore.withSocksPort("not json", 9999))
    }

    @Test
    fun `describePanelBalancing summarises outbounds and balancers`() {
        val raw = """
            {"outbounds":[{"tag":"proxy"},{"tag":"direct"},{"tag":"block"}],
             "routing":{"balancers":[{"tag":"b1","selector":["a","b"],"fallbackTag":"direct"},
                                     {"tag":"b2","selector":["c"]}]}}
        """.trimIndent()

        assertEquals(
            "outbounds=3 (proxy,direct,block…), balancers=b1[a,b]->direct; b2[c]->-",
            XrayCore.describePanelBalancing(raw),
        )
        assertTrue(XrayCore.describePanelBalancing("not json").startsWith("разбор не удался"))
    }
}
