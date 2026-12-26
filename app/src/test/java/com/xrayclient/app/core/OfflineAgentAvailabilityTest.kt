package com.xrayclient.app.core

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetAddress
import java.net.ServerSocket
import java.util.concurrent.CopyOnWriteArrayList

/** Проверка доступности своей модели: HTTP 200, те же заголовки, что у загрузчика, и понятная ошибка. */
class OfflineAgentAvailabilityTest {
    private class LoopbackServer(private val status: String) : AutoCloseable {
        val requests = CopyOnWriteArrayList<List<String>>()
        private val socket = ServerSocket(0, 5, InetAddress.getByName("127.0.0.1"))
        val baseUrl: String get() = "http://127.0.0.1:${socket.localPort}"
        private val worker = Thread {
            try {
                socket.accept().use { client ->
                    client.soTimeout = 2000
                    val reader = client.getInputStream().bufferedReader(Charsets.ISO_8859_1)
                    val headers = mutableListOf<String>()
                    reader.readLine()?.let(headers::add)
                    while (true) {
                        val line = reader.readLine() ?: break
                        if (line.isEmpty()) break
                        headers.add(line)
                    }
                    requests.add(headers)
                    val out = client.getOutputStream()
                    out.write("HTTP/1.1 $status\r\nContent-Length: 2\r\nConnection: close\r\n\r\nok".toByteArray(Charsets.ISO_8859_1))
                    out.flush()
                }
            } catch (_: Exception) {
            }
        }.apply { isDaemon = true; start() }

        override fun close() { runCatching { socket.close() } }
    }

    private fun model(url: String, key: String = "", remoteModel: String = "") = AiModel(
        id = "custom-test", name = "Своя модель", params = "", sizeMb = 0, ramGb = 0,
        note = "", url = url, apiKey = key, custom = true, remoteModel = remoteModel
    )

    @Test
    fun availableModelReportsLatencyAndSendsAuthorization() = runBlocking {
        LoopbackServer("200 OK").use { server ->
            val result = OfflineAgent.checkAvailability(model("${server.baseUrl}/model.gguf", "secret"))
            assertTrue(result.exceptionOrNull()?.toString(), result.isSuccess)
            assertTrue((result.getOrThrow()) >= 0L)
            val headers = server.requests.single()
            assertTrue(headers.any { it.equals("Authorization: Bearer secret", ignoreCase = true) })
            assertTrue(headers.any { it.startsWith("User-Agent: XrayClient/1.0", ignoreCase = true) })
        }
    }

    @Test
    fun rejectedModelReturnsHttpStatus() = runBlocking {
        LoopbackServer("401 Unauthorized").use { server ->
            val result = OfflineAgent.checkAvailability(model("${server.baseUrl}/model.gguf", "wrong"))
            assertEquals("HTTP 401", result.exceptionOrNull()?.message)
        }
    }

    @Test
    fun remoteModelChecksModelsEndpointWithAuthorization() = runBlocking {
        LoopbackServer("200 OK").use { server ->
            val result = OfflineAgent.checkAvailability(model("${server.baseUrl}/v1", "secret", "qwen4"))
            assertTrue(result.exceptionOrNull()?.toString(), result.isSuccess)
            assertTrue((result.getOrThrow()) >= 0L)
            val headers = server.requests.single()
            assertTrue(headers.first().startsWith("GET /v1/models HTTP/"))
            assertTrue(headers.any { it.equals("Authorization: Bearer secret", ignoreCase = true) })
        }
    }

    @Test
    fun unavailableServerReturnsFailure() = runBlocking {
        val port = ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { it.localPort }
        val result = OfflineAgent.checkAvailability(model("http://127.0.0.1:$port/model.gguf"))
        assertTrue(result.isFailure)
    }
}
