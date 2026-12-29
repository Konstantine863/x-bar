package com.xrayclient.app.data

import com.xrayclient.app.model.Protocol
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Разбор ссылок vless/trojan/socks и текстовых списков (без сети).
 * vmess/ss/base64-тела НЕ проверяются: разбор вызывает android.util.Base64,
 * а его JVM-заглушка возвращает null (NPE), поэтому эти ветки требуют instrumentation.
 */
class SubscriptionLinkParsingTest {

    private val manager = SubscriptionManager()

    @Test
    fun `vless full query is mapped to server fields`() = runBlocking {
        val (servers, meta) = manager.parseSubscription(
            "vless://uuid-1@example.com:8443?type=ws&path=%2Fray&host=cdn.example" +
                "&security=reality&sni=sni.example&pbk=PUB&sid=ab12&fp=chrome" +
                "&allowinsecure=1&flow=xtls-rprx-vision#Node%20One"
        )

        assertEquals(SubscriptionMetadata(), meta)
        assertEquals(1, servers.size)
        assertEquals(0, manager.skippedCount)
        val server = servers.single()
        assertEquals(Protocol.VLESS, server.protocol)
        assertEquals("example.com", server.address)
        assertEquals(8443, server.port)
        assertEquals("uuid-1", server.uuid)
        assertEquals("Node One", server.name)
        assertEquals("ws", server.network)
        assertEquals("/ray", server.path)
        assertEquals("cdn.example", server.host)
        assertEquals("reality", server.tls)
        assertEquals("sni.example", server.sni)
        assertEquals("PUB", server.publicKey)
        assertEquals("ab12", server.shortId)
        assertEquals("chrome", server.fingerprint)
        assertEquals("xtls-rprx-vision", server.flow)
        assertTrue(server.allowInsecure)
    }

    @Test
    fun `vless defaults port tcp and tls when query is absent`() = runBlocking {
        val server = manager.parseSubscription("vless://u@example.com").first.single()

        assertEquals(443, server.port)
        assertEquals("tcp", server.network)
        assertEquals("none", server.tls)
        assertFalse(server.allowInsecure)
        // Имя-заглушка, если во фрагменте ничего нет.
        assertEquals("VLESS example.com:443", server.name)
    }

    @Test
    fun `vless maps xtls and none security`() = runBlocking {
        assertEquals("tls", manager.parseSubscription("vless://u@a.com:443?security=xtls").first.single().tls)
        assertEquals("none", manager.parseSubscription("vless://u@a.com:443?security=none").first.single().tls)
    }

    @Test
    fun `vless supports bracketed ipv6 and keeps literal plus in credentials`() = runBlocking {
        val server = manager.parseSubscription("vless://user%2Bname@[2001:db8::1]:443#v6").first.single()

        assertEquals("2001:db8::1", server.address)
        assertEquals(443, server.port)
        // decodeComponent: '+' в uuid — литеральный плюс, а не пробел.
        assertEquals("user+name", server.uuid)
        assertEquals("v6", server.name)
    }

    @Test
    fun `vless with empty uuid is skipped`() = runBlocking {
        val (servers, _) = manager.parseSubscription("vless://@example.com:443")

        assertTrue(servers.isEmpty())
        assertEquals(1, manager.skippedCount)
    }

    @Test
    fun `vless with broken host or empty host is skipped`() = runBlocking {
        assertTrue(manager.parseSubscription("vless://u@").first.isEmpty())
        assertEquals(1, manager.skippedCount)
        assertTrue(manager.parseSubscription("vless://u@:443").first.isEmpty())
        // skippedCount сбрасывается в начале каждого разбора.
        assertEquals(1, manager.skippedCount)
    }

    @Test
    fun `stub address and port 1 links are skipped as panel stubs`() = runBlocking {
        assertTrue(manager.parseSubscription("vless://u@127.0.0.1:443").first.isEmpty())
        assertEquals(1, manager.skippedCount)
        assertTrue(manager.parseSubscription("vless://u@0.0.0.0:8443").first.isEmpty())
        assertEquals(1, manager.skippedCount)
        assertTrue(manager.parseSubscription("vless://u@example.com:1").first.isEmpty())
        assertEquals(1, manager.skippedCount)
    }

    @Test
    fun `trojan defaults to tls port 443 and accepts explicit security`() = runBlocking {
        val default = manager.parseSubscription("trojan://pw@t.example.com#T").first.single()
        assertEquals(Protocol.Trojan, default.protocol)
        assertEquals("pw", default.password)
        assertEquals(443, default.port)
        assertEquals("tls", default.tls)
        assertEquals("T", default.name)

        assertEquals("none", manager.parseSubscription("trojan://pw@t.example.com:443?security=none").first.single().tls)
        val reality = manager.parseSubscription("trojan://pw@t.example.com:443?security=reality&sni=r.example").first.single()
        assertEquals("reality", reality.tls)
        assertEquals("r.example", reality.sni)
    }

    @Test
    fun `trojan with empty password is skipped`() = runBlocking {
        assertTrue(manager.parseSubscription("trojan://@t.example.com:443").first.isEmpty())
        assertEquals(1, manager.skippedCount)
    }

    @Test
    fun `socks uses port 1080 by default and has no credentials`() = runBlocking {
        val server = manager.parseSubscription("socks://s.example.com").first.single()

        assertEquals(Protocol.Socks, server.protocol)
        assertEquals("s.example.com", server.address)
        assertEquals(1080, server.port)
        assertEquals("", server.username)
        assertEquals("", server.password)
        assertEquals("Socks s.example.com:1080", server.name)
    }

    @Test
    fun `vmess with empty body is skipped before base64 decode`() = runBlocking {
        assertTrue(manager.parseSubscription("vmess://").first.isEmpty())
        assertEquals(1, manager.skippedCount)
    }

    @Test
    fun `hysteria2 link keeps auth sni and obfs`() = runBlocking {
        val link = "hysteria2://s3cret@h.example.com:8443/?sni=cdn.example.com&insecure=1" +
            "&obfs=salamander&obfs-password=obfs-pass#H2"
        val server = manager.parseSubscription(link).first.single()

        assertEquals(Protocol.Hysteria2, server.protocol)
        assertEquals("h.example.com", server.address)
        assertEquals(8443, server.port)
        assertEquals("s3cret", server.password)
        assertEquals("hysteria", server.network)
        assertEquals("tls", server.tls)
        assertEquals("cdn.example.com", server.sni)
        assertTrue(server.allowInsecure)
        assertEquals("salamander", server.obfs)
        assertEquals("obfs-pass", server.obfsPassword)
        assertEquals("H2", server.name)

        val hy2 = manager.parseSubscription("hy2://pw@p.example.com").first.single()
        assertEquals(Protocol.Hysteria2, hy2.protocol)
        assertEquals(443, hy2.port)
    }

    @Test
    fun `panel vless link with type hysteria becomes hysteria2 node`() = runBlocking {
        // Панель отдаёт Hysteria2 как vless://…&type=hysteria&security=tls (реальный узел BAR-COM).
        val link = "vless://198c97f3-f125-478d-97ae-f616b5db5970@ru-1.bar-com.ru:31245" +
            "?encryption=none&type=hysteria&security=tls&sni=bar-com.ru&alpn=h3#TEST"
        val server = manager.parseSubscription(link).first.single()

        assertEquals(Protocol.Hysteria2, server.protocol)
        assertEquals("ru-1.bar-com.ru", server.address)
        assertEquals(31245, server.port)
        assertEquals("198c97f3-f125-478d-97ae-f616b5db5970", server.password)
        assertEquals("hysteria", server.network)
        assertEquals("tls", server.tls)
        assertEquals("bar-com.ru", server.sni)
        assertEquals("h3", server.alpn)
        assertEquals("TEST", server.name)
    }

    @Test
    fun `unsupported and unknown schemes are skipped`() = runBlocking {
        assertTrue(manager.parseSubscription("wireguard://x@h.example.com:51820").first.isEmpty())
        assertEquals(1, manager.skippedCount)
    }

    @Test
    fun `parseText handles bom comments blank lines and skips unsupported`() = runBlocking {
        val text = "\uFEFF# comment\n\nvless://u1@a.example:443#A\n// slash comment\n" +
            "vless://u2@b.example:8443#B\nmystery://x@c.example:443"

        val servers = manager.parseText(text)

        assertEquals(listOf("A", "B"), servers.map { it.name })
        assertEquals(listOf(443, 8443), servers.map { it.port })
        assertEquals(1, manager.skippedCount)
    }

    @Test
    fun `parseText returns empty list for empty or blank input`() = runBlocking {
        assertTrue(manager.parseText("").isEmpty())
        assertTrue(manager.parseText("   \n\t ").isEmpty())
        assertEquals(0, manager.skippedCount)
    }

    @Test
    fun `parseSubscription with empty url list returns empty result`() = runBlocking {
        val (servers, meta) = manager.parseSubscription(emptyList<String>())

        assertTrue(servers.isEmpty())
        assertEquals(SubscriptionMetadata(), meta)
    }

    @Test
    fun `parseSubscription ignores blank urls`() = runBlocking {
        val (servers, _) = manager.parseSubscription(listOf("", "   "))

        assertTrue(servers.isEmpty())
    }

    @Test
    fun `multi-line input is parsed as a link list`() = runBlocking {
        val (servers, _) = manager.parseSubscription("vless://u@a.example:443#A\nvless://u@b.example:443#B")

        assertEquals(listOf("A", "B"), servers.map { it.name })
    }

    @Test
    fun `panel stub remark fragments are collected as status notes`() = runBlocking {
        // Remnawave отдаёт примечания панели к статусу (EXPIRED/LIMITED и т.п.) stub-ссылками vless://…@0.0.0.0:1#<текст>.
        val input = "vless://00000000-0000-0000-0000-000000000000@0.0.0.0:1" +
            "?encryption=none&security=none#%D0%9F%D0%BE%D0%B4%D0%BF%D0%B8%D1%81%D0%BA%D0%B0%20%D0%BE%D0%B3%D1%80%D0%B0%D0%BD%D0%B8%D1%87%D0%B5%D0%BD%D0%B0\n" +
            "vless://00000000-0000-0000-0000-000000000000@0.0.0.0:1#%D0%9F%D0%BE%D0%B4%D0%BF%D0%B8%D1%81%D0%BA%D0%B0%20%D0%B7%D0%B0%D0%BA%D0%BE%D0%BD%D1%87%D0%B8%D0%BB%D0%B0%D1%81%D1%8C\n" +
            "vless://00000000-0000-0000-0000-000000000000@0.0.0.0:1#%D0%9F%D0%BE%D0%B4%D0%BF%D0%B8%D1%81%D0%BA%D0%B0%20%D0%BE%D0%B3%D1%80%D0%B0%D0%BD%D0%B8%D1%87%D0%B5%D0%BD%D0%B0"

        val (servers, meta) = manager.parseSubscription(input)

        assertTrue(servers.isEmpty())
        assertEquals(3, manager.skippedCount)
        // Дубликаты отбрасываются, порядок сохраняется.
        assertEquals(listOf("Подписка ограничена", "Подписка закончилась"), meta.statusRemarks)
    }

    @Test
    fun `stub without fragment yields no status remarks`() = runBlocking {
        val (servers, meta) = manager.parseSubscription("vless://u@127.0.0.1:443")

        assertTrue(servers.isEmpty())
        assertEquals(1, manager.skippedCount)
        assertTrue(meta.statusRemarks.isEmpty())
    }
}
