package com.xrayclient.app.core

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.xrayclient.app.model.Protocol
import com.xrayclient.app.model.Server
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.net.InetSocketAddress
import java.net.Socket

/** Нативный smoke-тест Rust-ядра: загрузка .so, запуск SOCKS и остановка без реального upstream. */
@RunWith(AndroidJUnit4::class)
class RustXrayEngineDeviceTest {
    private val port = 19808
    private val engine = RustXrayEngine(port)

    @After
    fun cleanup() {
        engine.stop()
    }

    @Test
    fun startsSocksAndStopsWithVlessConfig() {
        val config = """{
            "log":{"loglevel":"warning"},
            "inbounds":[{"tag":"socks-in","listen":"127.0.0.1","port":$port,"protocol":"socks","settings":{"auth":"noauth","udp":true,"ip":"127.0.0.1"}}],
            "outbounds":[{"tag":"proxy","protocol":"vless","settings":{"vnext":[{"address":"127.0.0.1","port":9,"users":[{"id":"11111111-2222-4333-8444-555555555555","encryption":"none"}]}]},"streamSettings":{"network":"tcp","security":"none"}}]
        }""".trimIndent()
        assertTrue(engine.lastError(), engine.start(config))
        assertTrue(engine.isRunning())
        assertNotNull(engine.traffic())
        Socket().use { it.connect(InetSocketAddress("127.0.0.1", port), 1000) }
        engine.stop()
        assertFalse(engine.isRunning())
    }

    /** Реальный TCP через Rust SOCKS → VLESS → локальный Go Xray → эхо-сервер. */
    @Test
    fun tunnelsTcpThroughRustToGoVlessUpstream() {
        val goPort = 19809
        val goSocksPort = 19810
        val echoPort = 19811
        val uuid = "11111111-2222-4333-8444-555555555555"
        val go = XrayEngine(goSocksPort)
        val echo = java.net.ServerSocket().apply {
            reuseAddress = true
            bind(InetSocketAddress("127.0.0.1", echoPort))
        }
        val echoThread = Thread({
            try {
                echo.accept().use { client ->
                    val buf = ByteArray(64)
                    val read = client.getInputStream().read(buf)
                    if (read > 0) {
                        client.getOutputStream().write(buf, 0, read)
                        client.getOutputStream().flush()
                    }
                }
            } catch (_: Exception) {
            }
        }, "rust-test-echo").apply { isDaemon = true; start() }
        val goConfig = """{
            "log":{"loglevel":"warning"},
            "stats":{},
            "inbounds":[
                {"tag":"vless-in","listen":"127.0.0.1","port":$goPort,"protocol":"vless","settings":{"clients":[{"id":"$uuid"}],"decryption":"none"},"streamSettings":{"network":"tcp","security":"none"}},
                {"tag":"probe-socks","listen":"127.0.0.1","port":$goSocksPort,"protocol":"socks","settings":{"auth":"noauth","udp":true}}
            ],
            "outbounds":[{"tag":"direct","protocol":"freedom","settings":{"finalRules":[{"action":"allow"}]}}]
        }""".trimIndent()
        val rustConfig = """{
            "log":{"loglevel":"warning"},
            "inbounds":[{"tag":"socks-in","listen":"127.0.0.1","port":$port,"protocol":"socks","settings":{"auth":"noauth","udp":true,"ip":"127.0.0.1"}}],
            "outbounds":[{"tag":"proxy","protocol":"vless","settings":{"vnext":[{"address":"127.0.0.1","port":$goPort,"users":[{"id":"$uuid","encryption":"none"}]}]},"streamSettings":{"network":"tcp","security":"none"}}]
        }""".trimIndent()
        try {
            assertTrue("Go-сервер не запустился: ${go.lastError()}", go.start(goConfig, null))
            assertTrue(engine.lastError(), engine.start(rustConfig))
            Socket().use { socks: Socket ->
                socks.connect(InetSocketAddress("127.0.0.1", port), 3000)
                socks.soTimeout = 8000
                val input = socks.getInputStream()
                val output = socks.getOutputStream()
                output.write(byteArrayOf(5, 1, 0))
                output.flush()
                val greeting = ByteArray(2).also { readFully(input, it) }
                assertEquals("SOCKS без авторизации: ${greeting.toList()}", "[5, 0]", greeting.toList().toString())
                output.write(byteArrayOf(5, 1, 0, 1, 127, 0, 0, 1, (echoPort shr 8).toByte(), echoPort.toByte()))
                output.flush()
                val reply = ByteArray(4).also { readFully(input, it) }
                assertEquals("SOCKS CONNECT отклонён: ${reply.toList()}", 0, reply[1].toInt() and 0xff)
                val addressLength = when (reply[3].toInt() and 0xff) {
                    1 -> 4
                    4 -> 16
                    3 -> input.read()
                    else -> throw AssertionError("Неизвестный адрес SOCKS: ${reply.toList()}")
                }
                readFully(input, ByteArray(addressLength + 2))
                val payload = "ping-rust\n".toByteArray()
                output.write(payload)
                output.flush()
                val echoed = ByteArray(payload.size).also { readFully(input, it) }
                assertEquals("Через Rust→VLESS→Go вернулся другой ответ", "ping-rust\n", String(echoed))
            }
            val deadLine = System.currentTimeMillis() + 3000
            var measured = 0L
            while (System.currentTimeMillis() < deadLine && measured == 0L) {
                val (up, down) = engine.traffic()
                measured += up + down
                Thread.sleep(100)
            }
            assertTrue("Rust не учёл трафик туннеля: $measured байт", measured > 0L)
        } finally {
            engine.stop()
            go.stop()
            runCatching { echo.close() }
            echoThread.interrupt()
        }
    }

    /** Проверяет, что Rust принимает конфиг из штатного конвейера настроек X-BAR. */
    @Test
    fun startsWithAppGeneratedVlessConfig() {
        val server = Server(
            protocol = Protocol.VLESS,
            address = "127.0.0.1",
            port = 9,
            uuid = "11111111-2222-4333-8444-555555555555",
            network = "tcp",
            tls = "none"
        )
        val settings = XraySettings(socksPort = port)
        val raw = XrayCore.buildConfig(server, settings.socksPort)
        val withLocal = XrayCore.applyLocalSettings(XrayCore.ensureStats(raw), settings)
        val config = XrayCore.applySocksAuth(
            XrayCore.applyMux(withLocal, null, settings.mux, settings.muxTcp, settings.muxXudp, settings.muxQuic),
            settings.socksUser, settings.socksPass
        )
        assertTrue(engine.lastError(), engine.start(config))
        assertTrue(engine.isRunning())
        Socket().use { it.connect(InetSocketAddress("127.0.0.1", settings.socksPort), 1000) }
        engine.stop()
        assertFalse(engine.isRunning())
    }

    private fun readFully(input: java.io.InputStream, buffer: ByteArray) {
        var offset = 0
        while (offset < buffer.size) {
            val read = input.read(buffer, offset, buffer.size - offset)
            if (read < 0) throw AssertionError("Поток закрыт после $offset из ${buffer.size} байт")
            offset += read
        }
    }

    @Test
    fun rejectsBrokenConfigWithVisibleError() {
        assertFalse(engine.start("{\"inbounds\":\"broken\"}"))
        assertNotNull(engine.lastError())
        assertTrue(engine.lastError()!!.startsWith("Rust-ядро"))
    }
}
