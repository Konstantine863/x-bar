package com.xrayclient.app.core

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.util.concurrent.CopyOnWriteArrayList

class RemoteModelMetadataTest {
    private class MetadataServer(private val routes: Map<String, Pair<Int, String>>) : AutoCloseable {
        val paths = CopyOnWriteArrayList<String>()
        val authorization = CopyOnWriteArrayList<String>()
        private val socket = ServerSocket(0, 5, InetAddress.getByName("127.0.0.1"))
        val baseUrl: String get() = "http://127.0.0.1:${socket.localPort}"
        private val worker = Thread {
            try {
                while (!socket.isClosed) {
                    socket.accept().use { client ->
                        client.soTimeout = 3000
                        val input = client.getInputStream()
                        val head = ByteArrayOutputStream()
                        while (!String(head.toByteArray(), Charsets.ISO_8859_1).endsWith("\r\n\r\n")) {
                            val next = input.read()
                            if (next < 0) break
                            head.write(next)
                        }
                        val lines = String(head.toByteArray(), Charsets.ISO_8859_1).split("\r\n")
                        val path = lines.firstOrNull()?.split(' ')?.getOrNull(1).orEmpty()
                        paths.add(path)
                        authorization.add(lines.firstOrNull { it.startsWith("Authorization:", ignoreCase = true) }.orEmpty())
                        val (code, body) = routes[path] ?: (404 to "{}")
                        val payload = body.toByteArray(Charsets.UTF_8)
                        val out = client.getOutputStream()
                        out.write(("HTTP/1.1 $code X\r\nContent-Type: application/json\r\nContent-Length: ${payload.size}\r\nConnection: close\r\n\r\n").toByteArray(Charsets.ISO_8859_1))
                        out.write(payload)
                        out.flush()
                    }
                }
            } catch (_: Exception) {
            }
        }.apply { isDaemon = true; start() }
        override fun close() { runCatching { socket.close() } }
    }

    private fun apiModel(baseUrl: String) = AiModel(
        id = "custom-api", name = "qwen4 local", params = "", sizeMb = 0, ramGb = 0,
        note = "", url = baseUrl, apiKey = "secret", custom = true, remoteModel = "qwen4"
    )

    @Test
    fun parsesModelMetadataWithoutServerPropsWhenBothValuesAreReported() = runBlocking {
        val models = "{\"data\":[{\"id\":\"other\",\"context_length\":8192},{\"id\":\"qwen4\",\"context_length\":131072,\"max_output_tokens\":4096}]}"
        MetadataServer(mapOf("/v1/models" to (200 to models))).use { server ->
            val result = RemoteModelMetadata.fetch(apiModel("${server.baseUrl}/v1")).getOrThrow()
            assertEquals(131072, result.contextTokens)
            assertEquals(4096, result.maxTokens)
            assertEquals(listOf("/v1/models"), server.paths.toList())
            assertEquals("Authorization: Bearer secret", server.authorization.single())
        }
    }

    @Test
    fun readsRuntimeContextAndOnlyPositiveDefaultOutputFromProps() = runBlocking {
        val models = "{\"data\":[{\"id\":\"qwen4\",\"context_length\":1048576,\"meta\":{\"n_ctx\":1048576}}]}"
        val unlimitedProps = "{\"default_generation_settings\":{\"n_ctx\":65536,\"params\":{\"n_predict\":-1}}}"
        MetadataServer(mapOf("/v1/models" to (200 to models), "/props" to (200 to unlimitedProps))).use { server ->
            val defaults = RemoteModelMetadata.fetch(apiModel("${server.baseUrl}/v1")).getOrThrow()
            assertEquals(65536, defaults.contextTokens)
            assertNull(defaults.maxTokens)
            assertEquals(listOf("/v1/models", "/props"), server.paths.toList())
        }
        val limitedProps = "{\"default_generation_settings\":{\"n_ctx\":8192,\"params\":{\"n_predict\":512}}}"
        MetadataServer(mapOf("/v1/models" to (200 to models), "/props" to (200 to limitedProps))).use { server ->
            val defaults = RemoteModelMetadata.fetch(apiModel("${server.baseUrl}/v1/chat/completions")).getOrThrow()
            assertEquals(8192, defaults.contextTokens)
            assertEquals(512, defaults.maxTokens)
        }
    }

    @Test
    fun unknownMetadataFailsWithoutInventingDefaults() = runBlocking {
        val models = "{\"data\":[{\"id\":\"qwen4\",\"object\":\"model\"}]}"
        MetadataServer(mapOf("/v1/models" to (200 to models))).use { server ->
            val result = RemoteModelMetadata.fetch(apiModel("${server.baseUrl}/v1"))
            assertTrue(result.isFailure)
            assertTrue(result.exceptionOrNull()?.message.orEmpty().contains("вручную"))
            assertEquals(listOf("/v1/models", "/props"), server.paths.toList())
        }
    }

    @Test
    fun rejectedModelsRequestIsAnError() = runBlocking {
        MetadataServer(mapOf("/v1/models" to (401 to "{\"error\":{\"message\":\"bad key\"}}"))).use { server ->
            val result = RemoteModelMetadata.fetch(apiModel("${server.baseUrl}/v1"))
            assertTrue(result.isFailure)
            assertTrue(result.exceptionOrNull()?.message.orEmpty().contains("HTTP 401"))
            assertEquals(listOf("/v1/models"), server.paths.toList())
        }
    }
}
