package com.xrayclient.app.core

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** Запрос логов к ручной OpenAI-совместимой модели без локального GGUF. */
class RemoteModelClientTest {
    private data class CapturedRequest(val requestLine: String, val headers: List<String>, val body: String)

    private class LoopbackServer(private val status: String, private val responseBody: String) : AutoCloseable {
        val requests = CopyOnWriteArrayList<CapturedRequest>()
        private val socket = ServerSocket(0, 5, InetAddress.getByName("127.0.0.1"))
        val baseUrl: String get() = "http://127.0.0.1:${socket.localPort}"
        private val worker = Thread {
            try {
                socket.accept().use { client ->
                    client.soTimeout = 3000
                    val input = client.getInputStream()
                    val head = ByteArrayOutputStream()
                    while (!String(head.toByteArray(), Charsets.ISO_8859_1).endsWith("\r\n\r\n")) {
                        val next = input.read()
                        if (next < 0) break
                        head.write(next)
                    }
                    val lines = String(head.toByteArray(), Charsets.ISO_8859_1).split("\r\n").filter { it.isNotEmpty() }
                    val length = lines.firstOrNull { it.startsWith("Content-Length:", ignoreCase = true) }
                        ?.substringAfter(':')?.trim()?.toIntOrNull() ?: 0
                    val body = ByteArray(length)
                    var offset = 0
                    while (offset < length) {
                        val read = input.read(body, offset, length - offset)
                        if (read < 0) break
                        offset += read
                    }
                    requests.add(CapturedRequest(lines.first(), lines.drop(1), String(body, 0, offset, Charsets.UTF_8)))
                    val payload = responseBody.toByteArray(Charsets.UTF_8)
                    val out = client.getOutputStream()
                    out.write(("HTTP/1.1 $status\r\nContent-Type: application/json; charset=utf-8\r\n" +
                        "Content-Length: ${payload.size}\r\nConnection: close\r\n\r\n").toByteArray(Charsets.ISO_8859_1))
                    out.write(payload)
                    out.flush()
                }
            } catch (_: Exception) {
            }
        }.apply { isDaemon = true; start() }

        override fun close() { runCatching { socket.close() } }
    }

    private fun model(baseUrl: String) = AiModel(
        id = "custom-api", name = "Qwen4 local", params = "", sizeMb = 0, ramGb = 0,
        note = "Добавлена вручную", url = baseUrl, apiKey = "secret", custom = true, remoteModel = "qwen4"
    )

    @Test
    fun endpointAcceptsBaseOrFullOpenAiPath() {
        assertEquals("http://host:8081/v1/chat/completions", RemoteModelClient.chatEndpoint("http://host:8081/v1/"))
        assertEquals("http://host:8081/v1/chat/completions", RemoteModelClient.chatEndpoint("http://host:8081"))
        assertEquals("http://host:8081/v1/chat/completions", RemoteModelClient.chatEndpoint("http://host:8081/v1/chat/completions"))
        assertEquals("http://host:8081/v1/models", RemoteModelClient.modelsEndpoint("http://host:8081/v1"))
        assertEquals("http://host:8081/v1/models", RemoteModelClient.modelsEndpoint("http://host:8081/v1/chat/completions"))
    }

    @Test
    fun askSendsQuestionAndDiagnosticsAndReturnsUtf8Answer() = runBlocking {
        val reply = "Проверьте журнал: ошибка TUN."
        val response = buildJsonObject {
            put("choices", buildJsonArray {
                add(buildJsonObject {
                    put("message", buildJsonObject {
                        put("role", JsonPrimitive("assistant"))
                        put("content", JsonPrimitive(reply))
                        put("reasoning_content", JsonPrimitive("служебные размышления"))
                    })
                    put("finish_reason", JsonPrimitive("stop"))
                })
            })
        }.toString()
        LoopbackServer("200 OK", response).use { server ->
            val result = RemoteModelClient.ask(
                model("${server.baseUrl}/v1"), "Почему не работает VPN?", "Ошибка: TUN не создан", 768, AnswerLevel.EXPERT
            )
            assertEquals(reply, result.getOrThrow())
            val request = server.requests.single()
            assertTrue(request.requestLine.startsWith("POST /v1/chat/completions HTTP/"))
            assertTrue(request.headers.any { it.equals("Authorization: Bearer secret", ignoreCase = true) })
            assertTrue(request.headers.any { it.equals("Content-Type: application/json; charset=utf-8", ignoreCase = true) })
            val body = Json.parseToJsonElement(request.body).jsonObject
            assertEquals("qwen4", body["model"]?.jsonPrimitive?.contentOrNull)
            assertEquals("768", body["max_tokens"]?.jsonPrimitive?.contentOrNull)
            assertEquals("false", body["stream"]?.jsonPrimitive?.contentOrNull)
            val messages = body["messages"]!!.jsonArray
            assertEquals(2, messages.size)
            assertEquals("system", messages[0].jsonObject["role"]?.jsonPrimitive?.contentOrNull)
            assertEquals("user", messages[1].jsonObject["role"]?.jsonPrimitive?.contentOrNull)
            assertEquals(AssistantResponseProfile.systemPrompt(AnswerLevel.EXPERT, local = false), messages[0].jsonObject["content"]?.jsonPrimitive?.contentOrNull)
            val prompt = messages[1].jsonObject["content"]?.jsonPrimitive?.contentOrNull.orEmpty()
            assertTrue(prompt.contains("Почему не работает VPN?"))
            assertTrue(prompt.contains("Ошибка: TUN не создан"))
        }
    }

    @Test
    fun lengthFinishReasonMarksAnswerAsIncomplete() = runBlocking {
        val response = "{\"choices\":[{\"message\":{\"content\":\"Ответ оборвался на полуслове\"},\"finish_reason\":\"length\"}]}"
        LoopbackServer("200 OK", response).use { server ->
            val result = RemoteModelClient.ask(model("${server.baseUrl}/v1"), "Вопрос", "Логи", 192)
            assertEquals("Ответ оборвался на полуслове" + RemoteModelClient.TRUNCATION_NOTICE, result.getOrThrow())
        }
    }

    @Test
    fun apiErrorExplainsRejectedKeyWithoutRetry() = runBlocking {
        LoopbackServer("401 Unauthorized", "{\"error\":{\"message\":\"Invalid API key\"}}").use { server ->
            val result = RemoteModelClient.ask(model("${server.baseUrl}/v1"), "Вопрос", "Логи", 192)
            assertEquals("HTTP 401: Invalid API key", result.exceptionOrNull()?.message)
            assertEquals(1, server.requests.size)
        }
    }

    @Test
    fun emptyContentIsFailureNotAnEmptyAnswer() = runBlocking {
        val response = "{\"choices\":[{\"message\":{\"content\":\"\",\"reasoning_content\":\"черновик\"},\"finish_reason\":\"length\"}]}"
        LoopbackServer("200 OK", response).use { server ->
            val result = RemoteModelClient.ask(model("${server.baseUrl}/v1"), "Вопрос", "Логи", 768)
            assertTrue(result.isFailure)
            assertTrue(result.exceptionOrNull()?.message.orEmpty().contains("не вернул текст ответа"))
        }
    }

    @Test
    fun cancellationDisconnectsPendingRequest() = runBlocking {
        val accepted = CountDownLatch(1)
        val released = CountDownLatch(1)
        val socket = ServerSocket(0, 5, InetAddress.getByName("127.0.0.1"))
        Thread {
            try {
                socket.accept().use { client ->
                    client.soTimeout = 5000
                    accepted.countDown()
                    while (client.getInputStream().read() != -1) {
                    }
                }
            } catch (_: Exception) {
            } finally {
                released.countDown()
            }
        }.apply { isDaemon = true; start() }
        try {
            val job = launch(Dispatchers.Default) {
                RemoteModelClient.ask(model("http://127.0.0.1:${socket.localPort}/v1"), "Вопрос", "Логи", 192)
            }
            assertTrue(accepted.await(2, TimeUnit.SECONDS))
            withTimeout(3000) { job.cancelAndJoin() }
            assertTrue(job.isCancelled)
            assertTrue(released.await(2, TimeUnit.SECONDS))
        } finally {
            runCatching { socket.close() }
        }
    }
}
