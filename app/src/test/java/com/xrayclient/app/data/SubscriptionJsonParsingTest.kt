package com.xrayclient.app.data

import com.xrayclient.app.model.Protocol
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Разбор JSON-конфигов xray из подписки (чистая функция, без Context).
 * Base64-конфиги vmess/ss сюда не попадают: панель отдаёт их в outbounds JSON.
 */
class SubscriptionJsonParsingTest {

    private val manager = SubscriptionManager()

    @Test
    fun `vless outbound with ws tls is mapped to server`() {
        val json = "\uFEFF" + """
            {"remarks":"Group A","meta":{"serverDescription":"desc"},"outbounds":[{"protocol":"vless","tag":"tag1",
            "settings":{"vnext":[{"address":"1.2.3.4","port":443,"users":[{"id":"uuid-1","flow":"xtls-rprx-vision"}]}]},
            "streamSettings":{"network":"ws","security":"tls",
              "wsSettings":{"path":"/ws","headers":{"Host":"cdn.example"}},
              "tlsSettings":{"serverName":"sni.example","alpn":["h2","http/1.1"],"fingerprint":"chrome","allowInsecure":true}}}]}
        """.trimIndent()

        val (servers, configs) = manager.parseJsonConfigs(json)

        assertEquals(0, manager.skippedCount)
        assertEquals(1, servers.size)
        val server = servers.single()
        assertEquals(Protocol.VLESS, server.protocol)
        assertEquals("1.2.3.4", server.address)
        assertEquals(443, server.port)
        assertEquals("uuid-1", server.uuid)
        assertEquals("xtls-rprx-vision", server.flow)
        assertEquals("tag1", server.name)
        assertEquals("Group A", server.group)
        assertEquals("desc", server.groupDescription)
        assertEquals("ws", server.network)
        assertEquals("/ws", server.path)
        assertEquals("cdn.example", server.host)
        assertEquals("tls", server.tls)
        assertEquals("sni.example", server.sni)
        assertEquals("h2,http/1.1", server.alpn)
        assertEquals("chrome", server.fingerprint)
        assertTrue(server.allowInsecure)
        // streamJson — это содержимое streamSettings, а не весь outbound.
        assertTrue(server.streamJson.contains("\"network\""))
        // Готовый конфиг группы сохраняется целиком (balancers/burstObservatory).
        assertEquals(setOf("Group A"), configs.keys)
        assertTrue(configs.getValue("Group A").contains("outbounds"))
    }

    @Test
    fun `trojan shadowsocks and socks outbounds are parsed`() {
        val json = """
            [{"remarks":"G","outbounds":[
              {"protocol":"trojan","tag":"t1","settings":{"servers":[{"address":"trojan.example","port":443,"password":"pw"}]}},
              {"protocol":"shadowsocks","tag":"ss1","settings":{"servers":[{"address":"ss.example","port":8388,"method":"aes-256-gcm","password":"p"}]}},
              {"protocol":"socks","tag":"s1","settings":{"servers":[{"address":"socks.example","port":1080,"users":[{"user":"u","pass":"p"}]}]}}
            ]}]
        """.trimIndent()

        val (servers, _) = manager.parseJsonConfigs(json)

        assertEquals(0, manager.skippedCount)
        assertEquals(listOf(Protocol.Trojan, Protocol.Shadowsocks, Protocol.Socks), servers.map { it.protocol })
        assertEquals(listOf("t1", "ss1", "s1"), servers.map { it.name })
        assertEquals("pw", servers[0].password)
        assertEquals("aes-256-gcm", servers[1].method)
        assertEquals("p", servers[1].password)
        assertEquals("u", servers[2].username)
        assertEquals("p", servers[2].password)
        assertEquals(1080, servers[2].port)
    }

    @Test
    fun `reality and grpc stream settings are mapped`() {
        val json = """
            {"remarks":"R","outbounds":[{"protocol":"vless","tag":"r",
              "settings":{"vnext":[{"address":"r.example","port":443,"users":[{"id":"id"}]}]},
              "streamSettings":{"network":"grpc","security":"reality","grpcSettings":{"serviceName":"svc"},
                "realitySettings":{"serverName":"sni.r","publicKey":"pk","shortId":"sid","fingerprint":"fp"}}}]}
        """.trimIndent()

        val server = manager.parseJsonConfigs(json).first.single()

        assertEquals("grpc", server.network)
        assertEquals("reality", server.tls)
        assertEquals("svc", server.serviceName)
        assertEquals("sni.r", server.sni)
        assertEquals("pk", server.publicKey)
        assertEquals("sid", server.shortId)
        assertEquals("fp", server.fingerprint)
        assertFalse(server.allowInsecure)
    }

    @Test
    fun `unknown protocols stubs bad ports and duplicates are skipped`() {
        val json = """
            [{"remarks":"G","outbounds":[
              {"protocol":"dns","tag":"d"},
              {"protocol":"vless","tag":"stub","settings":{"vnext":[{"address":"127.0.0.1","port":443,"users":[{"id":"x"}]}]}},
              {"protocol":"vless","tag":"p1","settings":{"vnext":[{"address":"a.example","port":1,"users":[{"id":"x"}]}]}},
              {"protocol":"vless","tag":"p2","settings":{"vnext":[{"address":"a.example","port":70000,"users":[{"id":"x"}]}]}},
              {"protocol":"vless","tag":"dup","settings":{"vnext":[{"address":"ok.example","port":443,"users":[{"id":"x"}]}]}},
              {"protocol":"vless","tag":"dup","settings":{"vnext":[{"address":"ok.example","port":443,"users":[{"id":"x"}]}]}}
            ]}]
        """.trimIndent()

        val (servers, _) = manager.parseJsonConfigs(json)

        assertEquals(1, servers.size)
        assertEquals("dup", servers.single().name)
        // протокол + адрес-заглушка + порт 1 (как адрес) + порт вне диапазона + дубликат
        assertEquals(5, manager.skippedCount)
    }

    @Test
    fun `missing remarks and tag produce fallback name and empty group`() {
        val json = """
            {"outbounds":[{"protocol":"vless",
              "settings":{"vnext":[{"address":"ok.example","port":443,"users":[{"id":"x"}]}]}}]}
        """.trimIndent()

        val (servers, configs) = manager.parseJsonConfigs(json)

        assertEquals(1, servers.size)
        assertEquals("VLESS ok.example:443", servers.single().name)
        assertEquals("", servers.single().group)
        assertTrue(configs.isEmpty())
    }

    @Test
    fun `invalid json and non-object roots return empty result`() {
        assertEquals(emptyList<Any>(), manager.parseJsonConfigs("not json").first)
        assertEquals(emptyList<Any>(), manager.parseJsonConfigs("").first)
        assertEquals(emptyList<Any>(), manager.parseJsonConfigs("42").first)
        assertEquals(emptyList<Any>(), manager.parseJsonConfigs("[1,2]").first)
        assertEquals(0, manager.skippedCount)
    }

    @Test
    fun `panel hysteria outbound keeps auth and salamander obfs`() {
        // Так Hysteria2 приходит в JSON-подписке: vless-outbound + транспорт hysteria.
        val json = """
            {"remarks":"TEST","outbounds":[{"protocol":"vless","tag":"proxy",
              "settings":{"vnext":[{"address":"ru-1.bar-com.ru","port":31245,"users":[{"id":"198c97f3"}]}]},
              "streamSettings":{"network":"hysteria","security":"tls",
                "tlsSettings":{"serverName":"bar-com.ru","alpn":["h3"]},
                "hysteriaSettings":{"version":2,"auth":"3f59f949"},
                "finalmask":{"udp":[{"type":"salamander","settings":{"password":"mask-pass"}}]}}}]}
        """.trimIndent()

        val server = manager.parseJsonConfigs(json).first.single()

        assertEquals(0, manager.skippedCount)
        assertEquals("hysteria", server.network)
        assertEquals("tls", server.tls)
        assertEquals("bar-com.ru", server.sni)
        // auth из hysteriaSettings подставляется, когда в link-полях его нет.
        assertEquals("3f59f949", server.password)
        assertEquals("salamander", server.obfs)
        assertEquals("mask-pass", server.obfsPassword)
        assertTrue(server.streamJson.contains("hysteriaSettings"))
    }

    @Test
    fun `stub config remark is collected as status note`() {
        // Remnawave JSON: примечание статуса — поле remarks всего конфига, outbound — заглушка 0.0.0.0:1.
        val json = """
            {"remarks":"HWID: превышен лимит устройств","outbounds":[
              {"protocol":"vless","settings":{"vnext":[{"address":"0.0.0.0","port":1,"users":[{"id":"00000000-0000-0000-0000-000000000000"}]}]}},
              {"protocol":"freedom","tag":"direct"}
            ]}
        """.trimIndent()

        val (servers, _) = manager.parseJsonConfigs(json)

        assertTrue(servers.isEmpty())
        assertEquals(listOf("HWID: превышен лимит устройств"), manager.statusRemarksCollected)
    }
}
