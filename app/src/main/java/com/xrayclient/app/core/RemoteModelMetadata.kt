package com.xrayclient.app.core

import com.xrayclient.app.util.AppLog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import java.io.IOException

data class RemoteModelDefaults(val contextTokens: Int?, val maxTokens: Int?)

/** Читает опубликованные сервером значения; ничего не додумывает при их отсутствии. */
object RemoteModelMetadata {
    private const val TAG = "RemoteModelMetadata"
    private const val READ_TIMEOUT_MS = 10_000

    internal fun propsEndpoint(url: String): String {
        val base = url.trim().trimEnd('/')
            .removeSuffix("/chat/completions").removeSuffix("/chat").removeSuffix("/models")
        return base.removeSuffix("/v1") + "/props"
    }

    internal fun parseDefaults(modelsJson: String?, propsJson: String?, remoteModel: String): RemoteModelDefaults {
        val models = runCatching { Json.parseToJsonElement(modelsJson.orEmpty()).jsonObject }.getOrNull()
        val data = models?.get("data") as? JsonArray
        val matched = data?.firstOrNull {
            ((it as? JsonObject)?.get("id") as? JsonPrimitive)?.contentOrNull?.trim() == remoteModel.trim()
        } ?: data?.singleOrNull()
        val item = matched as? JsonObject
        val meta = item?.get("meta") as? JsonObject
        val itemContext = FIRST_POSITIVE.firstNotNullOfOrNull { key ->
            item?.positiveInt(key) ?: meta?.positiveInt(key)
        }
        val modelTokens = OUTPUT_FIELDS.firstNotNullOfOrNull { key -> item?.positiveInt(key) }

        val props = runCatching { Json.parseToJsonElement(propsJson.orEmpty()).jsonObject }.getOrNull()
        val generation = props?.get("default_generation_settings") as? JsonObject
        val params = generation?.get("params") as? JsonObject
        val propsContext = generation?.positiveInt("n_ctx") ?: props?.positiveInt("n_ctx")
        val propsTokens = params?.positiveInt("n_predict") ?: generation?.positiveInt("max_tokens")
        return RemoteModelDefaults(propsContext ?: itemContext, modelTokens ?: propsTokens)
    }

    private val FIRST_POSITIVE = listOf(
        "context_length", "context_window", "max_context_length", "max_model_len",
        "max_context_tokens", "context_tokens", "n_ctx"
    )
    private val OUTPUT_FIELDS = listOf(
        "max_output_tokens", "max_completion_tokens", "default_max_output_tokens",
        "default_max_tokens", "n_predict"
    )

    private fun JsonObject.positiveInt(key: String): Int? =
        (this[key] as? JsonPrimitive)?.intOrNull?.takeIf { it > 0 }

    suspend fun fetch(model: AiModel): Result<RemoteModelDefaults> = withContext(Dispatchers.IO) {
        if (model.remoteModel.isBlank()) {
            return@withContext Result.failure(IllegalStateException("не указано имя модели на сервере"))
        }
        try {
            val modelsJson = getJson(RemoteModelClient.modelsEndpoint(model.url), model.apiKey)
            val published = parseDefaults(modelsJson, null, model.remoteModel)
            val propsJson = if (published.contextTokens == null || published.maxTokens == null) {
                runCatching { getJson(propsEndpoint(model.url), model.apiKey) }.getOrNull()
            } else null
            val defaults = if (propsJson != null) parseDefaults(modelsJson, propsJson, model.remoteModel) else published
            if (defaults.contextTokens == null && defaults.maxTokens == null) {
                throw IOException("Сервер не сообщил контекст и лимит токенов — задайте значения вручную")
            }
            AppLog.i(TAG, "значения сервера ${model.id}: контекст=${defaults.contextTokens}, лимит ответа=${defaults.maxTokens}")
            Result.success(defaults)
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            currentCoroutineContext().ensureActive()
            AppLog.w(TAG, "не удалось получить значения ${model.id}: ${t.message}")
            Result.failure(t)
        }
    }

    private fun getJson(url: String, apiKey: String): String {
        val conn = OfflineAgent.openHttpConnection(url, apiKey, READ_TIMEOUT_MS)
        try {
            val code = conn.responseCode
            if (code !in 200..299) throw IOException("HTTP $code")
            return conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        } finally {
            conn.disconnect()
        }
    }
}
