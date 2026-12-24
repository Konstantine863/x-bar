package com.xrayclient.app.util

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetAddress
import java.net.ServerSocket
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors

/**
 * JVM-тесты NetPing. Внешняя сеть не нужна: HTTP-пути проверяются на loopback-сервере.
 */
class NetUtilsTest {

    private class LoopbackServer(
        maxRequests: Int,
        private val status: String = "200 OK",
        private val body: String = "ok",
    ) {
        val requests = CopyOnWriteArrayList<String>()
        private val socket = ServerSocket(0, 5, InetAddress.getByName("127.0.0.1"))
        val port: Int get() = socket.localPort

        private val worker = Thread {
            try {
                repeat(maxRequests) {
                    try {
                        socket.accept().use { client ->
                            client.soTimeout = 2000
                            val reader = client.getInputStream().bufferedReader(Charsets.ISO_8859_1)
                            requests.add(reader.readLine() ?: return@use)
                            while (true) {
                                val line = reader.readLine() ?: break
                                if (line.isEmpty()) break
                            }
                            val payload = body.toByteArray(Charsets.ISO_8859_1)
                            val header = "HTTP/1.1 $status\r\nContent-Length: ${payload.size}\r\nConnection: close\r\n\r\n"
                            val out = client.getOutputStream()
                            out.write(header.toByteArray(Charsets.ISO_8859_1))
                            out.write(payload)
                            out.flush()
                        }
                    } catch (_: Exception) {
                        return@repeat
                    }
                }
            } finally {
                runCatching { socket.close() }
            }
        }.apply {
            isDaemon = true
            start()
        }

        fun awaitRequests(count: Int) {
            val deadline = System.currentTimeMillis() + 2000
            while (requests.size < count && System.currentTimeMillis() < deadline) Thread.sleep(10)
        }

        fun close() {
            runCatching { socket.close() }
        }
    }

    @Test
    fun `httpHeadLatency returns null for empty url`() = runBlocking {
        assertNull(NetPing.httpHeadLatency(""))
    }

    @Test
    fun `httpHeadLatency returns null for blank url`() = runBlocking {
        assertNull(NetPing.httpHeadLatency("   "))
    }

    @Test
    fun `httpHeadLatency returns null for malformed url`() = runBlocking {
        assertNull(NetPing.httpHeadLatency("not a url"))
        assertNull(NetPing.httpHeadLatency("://missing-scheme"))
        assertNull(NetPing.httpHeadLatency("http://"))
    }

    @Test
    fun `httpHeadLatency returns null for non-http scheme`() = runBlocking {
        // URL.openConnection() не открывает соединение до responseCode, поэтому сети здесь нет.
        assertNull(NetPing.httpHeadLatency("ftp://example.com/"))
        assertNull(NetPing.httpHeadLatency("file:/tmp/ping-test"))
    }

    @Test
    fun `httpProbe double sends two GET requests and returns latency`() = runBlocking {
        val server = LoopbackServer(maxRequests = 2)
        try {
            val ms = NetPing.httpProbe(
                "http://127.0.0.1:${server.port}/ping",
                timeoutMs = 2000,
                mode = "double"
            )
            assertNotNull(ms)
            assertTrue(ms!! >= 0)
            server.awaitRequests(2)
            assertEquals(2, server.requests.size)
            assertTrue(server.requests.all { it.startsWith("GET /ping HTTP/") })
        } finally {
            server.close()
        }
    }

    @Test
    fun `httpProbe single GET returns latency for HTTP error response`() = runBlocking {
        val server = LoopbackServer(maxRequests = 1, status = "404 Not Found", body = "missing")
        try {
            val ms = NetPing.httpProbe(
                "http://127.0.0.1:${server.port}/ping",
                timeoutMs = 2000,
                mode = "single"
            )
            assertNotNull(ms)
            assertTrue(ms!! >= 0)
            server.awaitRequests(1)
            assertEquals(1, server.requests.size)
            assertTrue(server.requests[0].startsWith("GET /ping HTTP/"))
        } finally {
            server.close()
        }
    }

    @Test
    fun `httpProbe sends HEAD and returns null when nothing listens`() = runBlocking {
        val server = LoopbackServer(maxRequests = 1, body = "")
        try {
            val ms = NetPing.httpProbe(
                "http://127.0.0.1:${server.port}/ping",
                method = "head",
                timeoutMs = 2000,
                mode = "single"
            )
            assertNotNull(ms)
            server.awaitRequests(1)
            assertEquals(1, server.requests.size)
            assertTrue(server.requests[0].startsWith("HEAD /ping HTTP/"))
        } finally {
            server.close()
        }

        val closed = ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))
        val unavailablePort = closed.localPort
        closed.close()
        assertNull(
            NetPing.httpProbe(
                "http://127.0.0.1:$unavailablePort/",
                timeoutMs = 500,
                mode = "single"
            )
        )
    }

    @Test
    fun `httpProbe keepalive falls back to first latency when second request fails`() = runBlocking {
        val server = LoopbackServer(maxRequests = 1)
        try {
            val ms = NetPing.httpProbe(
                "http://127.0.0.1:${server.port}/ping",
                timeoutMs = 500,
                mode = "keepalive"
            )
            assertNotNull(ms)
            assertTrue(ms!! >= 0)
            server.awaitRequests(1)
            assertEquals(1, server.requests.size)
        } finally {
            server.close()
        }
    }

    @Test
    fun `double probes use queued leaf workers without deadlocking a smaller pool`() = runBlocking {
        val server = LoopbackServer(maxRequests = 12)
        val pool = Executors.newFixedThreadPool(2) { task ->
            Thread(task, "probe-test").apply { isDaemon = true }
        }
        val dispatcher = pool.asCoroutineDispatcher()
        try {
            val latencies = withTimeout(10_000) {
                (1..6).map {
                    async {
                        NetPing.httpProbeOn(
                            dispatcher = dispatcher,
                            url = "http://127.0.0.1:${server.port}/ping",
                            method = "GET",
                            socksPort = null,
                            timeoutMs = 2000,
                            mode = "double",
                            label = "test pool",
                        )
                    }
                }.awaitAll()
            }
            assertTrue(latencies.all { it != null })
            server.awaitRequests(12)
            assertEquals(12, server.requests.size)
        } finally {
            dispatcher.close()
            pool.shutdownNow()
            server.close()
        }
    }
}
