package com.xrayclient.app.core

import com.xrayclient.app.util.AppLog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.IOException
import java.net.HttpURLConnection

/** Запрос к OpenAI-совместимому API ручной модели, без скачивания GGUF на телефон. */
object RemoteModelClient {
    private const val TAG = "RemoteModelClient"
    private const val READ_TIMEOUT_MS = 180_000
    private const val MAX_ERROR_CHARS = 300
    internal const val TRUNCATION_NOTICE =
        "\n\n⚠️ Ответ остановлен по лимиту токенов и может быть неполным. Увеличьте лимит ответа или задайте более узкий вопрос."
    internal fun chatEndpoint(url: String): String {
        val base = url.trim().trimEnd('/')
        return when {
            base.endsWith("/chat/completions") -> base
            base.endsWith("/v1") -> "$base/chat/completions"
            else -> "$base/v1/chat/completions"
        }
    }

    internal fun modelsEndpoint(url: String): String {
        val base = url.trim().trimEnd('/').removeSuffix("/chat/completions").removeSuffix("/chat")
        return if (base.endsWith("/v1")) "$base/models" else "$base/v1/models"
    }

    /** Один вопрос и диагностика — один ответ; локальный LlamaRunner для API-моделей не запускается. */
    suspend fun ask(
        model: AiModel,
        question: String,
        diagnostics: String,
        maxTokens: Int,
        answerLevel: AnswerLevel = AnswerLevel.SIMPLE
    ): Result<String> =
        withContext(Dispatchers.IO) {
            if (model.remoteModel.isBlank()) {
                return@withContext Result.failure(IllegalStateException("не указано имя модели на сервере"))
            }
            var connection: java.net.HttpURLConnection? = null
            try {
                val body = buildJsonObject {
                    put("model", kotlinx.serialization.json.JsonPrimitive(model.remoteModel))
                    put("messages", buildJsonArray {
                        add(buildJsonObject {
                            put("role", kotlinx.serialization.json.JsonPrimitive("system"))
                            put("content", kotlinx.serialization.json.JsonPrimitive(
                                AssistantResponseProfile.systemPrompt(answerLevel, local = false)
                            ))
                        })
                        add(buildJsonObject {
                            put("role", kotlinx.serialization.json.JsonPrimitive("user"))
                            put("content", kotlinx.serialization.json.JsonPrimitive(LlamaRunner.composeUserMessage(question, diagnostics)))
                        })
                    })
                    put("max_tokens", kotlinx.serialization.json.JsonPrimitive(maxTokens.coerceAtLeast(1)))
                    put("stream", kotlinx.serialization.json.JsonPrimitive(false))
                }.toString()
                val endpoint = chatEndpoint(model.url)
                val conn = OfflineAgent.openHttpConnection(endpoint, model.apiKey, READ_TIMEOUT_MS)
                connection = conn
                conn.requestMethod = "POST"
                conn.doOutput = true
                conn.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                conn.setRequestProperty("Accept", "application/json")
                AppLog.i(TAG, "запрос к API ${AppLog.maskUrl(endpoint)}, модель ${model.remoteModel}")
                val message = exchange(conn, body.toByteArray(Charsets.UTF_8))
                AppLog.i(TAG, "ответ API получен: ${message.length} симв.")
                Result.success(message)
            } catch (e: CancellationException) {
                throw e
            } catch (t: Throwable) {
                currentCoroutineContext().ensureActive()
                AppLog.e(TAG, "ошибка API модели ${model.id}: ${t.javaClass.simpleName}: ${t.message}")
                Result.failure(t)
            } finally {
                connection?.disconnect()
            }
    }

    /** Блокирующий HTTP в отдельном потоке: отмена задачи немедленно закрывает соединение. */
    private suspend fun exchange(conn: HttpURLConnection, body: ByteArray): String =
        suspendCancellableCoroutine { continuation ->
            val worker = Thread({
                continuation.resumeWith(runCatching {
                    conn.outputStream.use { it.write(body) }
                    val code = conn.responseCode
                    val response = (if (code in 200..299) conn.inputStream else conn.errorStream)
                        ?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
                    if (code !in 200..299) throw IOException(httpError(code, response))
                    val message = runCatching {
                        val choice = Json.parseToJsonElement(response).jsonObject["choices"]?.jsonArray?.first()?.jsonObject
                        ((choice?.get("message") as? JsonObject)?.get("content")?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
                            ?: choice?.get("text")?.jsonPrimitive?.contentOrNull)
                    }.getOrNull()?.trim().orEmpty()
                    if (message.isEmpty()) {
                        throw IOException("API не вернул текст ответа (проверьте лимит токенов и имя модели)")
                    }
                    val finishReason = runCatching {
                        Json.parseToJsonElement(response).jsonObject["choices"]?.jsonArray?.first()?.jsonObject?.get("finish_reason")?.jsonPrimitive?.contentOrNull
                    }.getOrNull()
                    if (finishReason == "length") message + TRUNCATION_NOTICE else message
                })
            }, "xbar-remote-model").apply { isDaemon = true; start() }
            continuation.invokeOnCancellation {
                runCatching { conn.disconnect() }
                worker.interrupt()
            }
        }

    private fun httpError(code: Int, response: String): String {
        val detail = runCatching {
            val error = Json.parseToJsonElement(response).jsonObject["error"]
            when (error) {
                is JsonObject -> error["message"]?.jsonPrimitive?.contentOrNull.orEmpty()
                is kotlinx.serialization.json.JsonPrimitive -> error.contentOrNull.orEmpty()
                else -> ""
            }
        }.getOrNull()?.takeIf { it.isNotBlank() } ?: response
        val clean = detail.replace(Regex("\\s+"), " ").trim().take(MAX_ERROR_CHARS)
        return if (clean.isEmpty()) "HTTP $code" else "HTTP $code: $clean"
    }
}
