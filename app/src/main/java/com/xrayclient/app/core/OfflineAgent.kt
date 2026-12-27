package com.xrayclient.app.core

import android.content.Context
import com.xrayclient.app.util.AppLog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.DisposableHandle
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID

/**
 * Локальная LLM для офлайн-режима: список моделей, выбор и скачивание.
 * Анализ правил (RulesAssistant) работает без модели.
 */
/** Лёгкие — до 2 млрд параметров (слабые телефоны), тяжёлые — от 3 млрд. */
enum class ModelTier { LIGHT, HEAVY }

data class AiModel(
    val id: String,
    val name: String,
    val params: String,
    val sizeMb: Int,
    val ramGb: Int,
    val note: String,
    val url: String,
    val recommended: Boolean = false,
    val tier: ModelTier = ModelTier.LIGHT,
    /** Требование к чипу. */
    val chip: String = "4 ядра, arm64",
    /** Сколько места нужно освободить под файл модели, МБ. */
    val freeMb: Int = sizeMb + 200,
    /** Что будет, если телефон слабее требований. */
    val risk: String = "",
    /** API-ключ для скачивания модели (заголовок Authorization). */
    val apiKey: String = "",
    /** Модель добавлена пользователем вручную по URL. */
    val custom: Boolean = false,
    /** Имя модели на OpenAI-совместимом сервере; задано только у ручной API-модели. */
    val remoteModel: String = "",
    /** Настроенный контекст API-модели; null — значение X-BAR по умолчанию. */
    val contextTokens: Int? = null,
    /** Настроенный лимит ответа API-модели; null — лимит профиля ответа X-BAR. */
    val maxTokens: Int? = null
)

object OfflineAgent {

    private const val TAG = "OfflineAgent"
    private const val MIN_MODEL_BYTES = 50L * 1024 * 1024
    private const val BUFFER_BYTES = 64 * 1024
    private const val TIMEOUT_MS = 30_000
    private const val CUSTOM_FILE = "custom_models.json"
    private const val MAX_CONTEXT_TOKENS = 100_000_000
    private const val MAX_OUTPUT_TOKENS = 10_000_000

    /**
     * Модели GGUF, проверенные с llama.cpp; каждая качается одним файлом.
     * Все — семейства Qwen2.5: llama.cpp в APK запускается с ChatML-шаблоном Qwen2.5,
     * поэтому другие семейства (Llama, Gemma, Phi) без смены шаблона отвечают мусором.
     * 7B нет одиночным GGUF у Qwen, поэтому взяты сборки bartowski.
     */
    val MODELS: List<AiModel> = listOf(
        AiModel(
            id = "qwen2.5-0.5b",
            name = "Qwen2.5 0.5B",
            params = "0,5 млрд",
            sizeMb = 470,
            ramGb = 2,
            note = "Самая быстрая, для слабых телефонов. Отвечает коротко.",
            url = "https://huggingface.co/Qwen/Qwen2.5-0.5B-Instruct-GGUF/resolve/main/" +
                "qwen2.5-0.5b-instruct-q4_k_m.gguf?download=true",
            chip = "любой arm64, 4 ядра",
            freeMb = 700,
            risk = "На сложных вопросах путается и выдумывает — проверяйте ответ."
        ),
        AiModel(
            id = "qwen2.5-coder-0.5b",
            name = "Qwen2.5 Coder 0.5B",
            params = "0,5 млрд",
            sizeMb = 470,
            ramGb = 2,
            note = "Компактная модель для кода; лог VPN разбирает хуже обычной Qwen2.5.",
            url = "https://huggingface.co/Qwen/Qwen2.5-Coder-0.5B-Instruct-GGUF/resolve/main/" +
                "qwen2.5-coder-0.5b-instruct-q4_k_m.gguf?download=true",
            chip = "любой arm64, 4 ядра",
            freeMb = 700,
            risk = "На бытовых вопросах слабее обычной 0.5B; на слабом телефоне всё равно путается."
        ),
        AiModel(
            id = "qwen2.5-1.5b",
            name = "Qwen2.5 1.5B",
            params = "1,5 млрд",
            sizeMb = 1120,
            ramGb = 4,
            note = "Рекомендуется: понятные ответы и разбор лога за 5–10 секунд.",
            url = "https://huggingface.co/Qwen/Qwen2.5-1.5B-Instruct-GGUF/resolve/main/" +
                "qwen2.5-1.5b-instruct-q4_k_m.gguf?download=true",
            recommended = true,
            chip = "arm64, 4+ ядра",
            freeMb = 1600,
            risk = "Меньше 4 ГБ ОЗУ: Android может закрыть приложение во время ответа."
        ),
        AiModel(
            id = "qwen2.5-coder-1.5b",
            name = "Qwen2.5 Coder 1.5B",
            params = "1,5 млрд",
            sizeMb = 1065,
            ramGb = 4,
            note = "Кодовый вариант 1.5B: быстрый, но под VPN-диагностику хуже.",
            url = "https://huggingface.co/Qwen/Qwen2.5-Coder-1.5B-Instruct-GGUF/resolve/main/" +
                "qwen2.5-coder-1.5b-instruct-q4_k_m.gguf?download=true",
            recommended = true,
            chip = "arm64, 4+ ядра",
            freeMb = 1500,
            risk = "Меньше 4 ГБ ОЗУ: ответ может оборваться из-за нехватки памяти."
        ),
        AiModel(
            id = "qwen2.5-3b",
            name = "Qwen2.5 3B",
            params = "3 млрд",
            sizeMb = 2000,
            ramGb = 6,
            note = "Лучшее качество для сложных вопросов, но медленнее и греет телефон.",
            url = "https://huggingface.co/Qwen/Qwen2.5-3B-Instruct-GGUF/resolve/main/" +
                "qwen2.5-3b-instruct-q4_k_m.gguf?download=true",
            recommended = true,
            tier = ModelTier.HEAVY,
            chip = "arm64, 8 ядер",
            freeMb = 2600,
            risk = "Греет телефон, ответ 20–60 с; на 4 ГБ ОЗУ система может убить процесс."
        ),
        AiModel(
            id = "qwen2.5-coder-3b",
            name = "Qwen2.5 Coder 3B",
            params = "3 млрд",
            sizeMb = 2007,
            ramGb = 6,
            note = "Кодовый вариант 3B для технических вопросов и конфигов.",
            url = "https://huggingface.co/Qwen/Qwen2.5-Coder-3B-Instruct-GGUF/resolve/main/" +
                "qwen2.5-coder-3b-instruct-q4_k_m.gguf?download=true",
            tier = ModelTier.HEAVY,
            chip = "arm64, 8 ядер",
            freeMb = 2600,
            risk = "На 4 ГБ ОЗУ не хватит памяти; разбор обычных логов хуже, чем у 3B Instruct."
        ),
        AiModel(
            id = "qwen2.5-7b",
            name = "Qwen2.5 7B",
            params = "7 млрд",
            sizeMb = 4466,
            ramGb = 8,
            note = "Максимальное качество ответов, только для флагманов.",
            url = "https://huggingface.co/bartowski/Qwen2.5-7B-Instruct-GGUF/resolve/main/" +
                "Qwen2.5-7B-Instruct-Q4_K_M.gguf?download=true",
            recommended = true,
            tier = ModelTier.HEAVY,
            chip = "флагманский arm64, 8 ядер",
            freeMb = 5200,
            risk = "Нужно 8+ ГБ ОЗУ и ~5 ГБ свободно, иначе Android убьёт процесс; ответ 1–3 мин."
        ),
        AiModel(
            id = "qwen2.5-coder-7b",
            name = "Qwen2.5 Coder 7B",
            params = "7 млрд",
            sizeMb = 4466,
            ramGb = 8,
            note = "Кодовый вариант 7B: лучший для разбора конфигов, самый тяжёлый.",
            url = "https://huggingface.co/bartowski/Qwen2.5-Coder-7B-Instruct-GGUF/resolve/main/" +
                "Qwen2.5-Coder-7B-Instruct-Q4_K_M.gguf?download=true",
            tier = ModelTier.HEAVY,
            chip = "флагманский arm64, 8 ядер",
            freeMb = 5200,
            risk = "Самый тяжёлый вариант: на телефоне с 6 ГБ ОЗУ почти наверняка не запустится."
        )
    )

    private fun dir(context: Context): File =
        File(context.applicationContext.filesDir, "assistant").apply { mkdirs() }

    private fun customFile(context: Context): File = File(dir(context), CUSTOM_FILE)

    /** Встроенные модели + добавленные пользователем вручную. */
    fun allModels(context: Context): List<AiModel> = (loadCustom(context) + MODELS).distinctBy { it.id }

    fun modelById(context: Context, id: String): AiModel =
        allModels(context).firstOrNull { it.id == id } ?: MODELS[1]

    private fun loadCustom(context: Context): List<AiModel> = runCatching {
        if (customFile(context).isFile) parseCustomModels(customFile(context).readText()) else emptyList()
    }.getOrElse { emptyList() }

    internal fun parseCustomModels(raw: String): List<AiModel> {
        if (raw.isBlank()) return emptyList()
        val array = runCatching { Json.parseToJsonElement(raw) as? JsonArray }.getOrNull() ?: return emptyList()
        return array.mapNotNull { el ->
            val obj = el as? JsonObject ?: return@mapNotNull null
            val id = obj["id"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
            val name = obj["name"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
            val url = obj["url"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
            val apiKey = obj["apiKey"]?.jsonPrimitive?.contentOrNull.orEmpty()
            val remoteModel = obj["remoteModel"]?.jsonPrimitive?.contentOrNull.orEmpty().trim()
            val contextTokens = positiveInt(obj, "contextTokens")
            val maxTokens = positiveInt(obj, "maxTokens")
            if (!id.matches(Regex("[A-Za-z0-9._-]+"))) return@mapNotNull null
            if (name.isEmpty() || !isHttpUrl(url)) return@mapNotNull null
            if (remoteModel.any { it.isISOControl() } || remoteModel.length > 200) return@mapNotNull null
            AiModel(
                id = id, name = name, params = "", sizeMb = 0, ramGb = 0,
                note = "Добавлена вручную", url = url, recommended = false,
                chip = "—", freeMb = 0, risk = "", apiKey = apiKey, custom = true,
                remoteModel = remoteModel, contextTokens = contextTokens, maxTokens = maxTokens
            )
        }
    }

    private fun positiveInt(obj: JsonObject, key: String): Int? =
        (obj[key] as? JsonPrimitive)?.takeIf { !it.isString }?.intOrNull?.takeIf { it > 0 }

    internal fun remoteLimitsError(contextTokens: Int?, maxTokens: Int?): String? = when {
        contextTokens != null && contextTokens !in 1..MAX_CONTEXT_TOKENS ->
            "Контекст: введите целое положительное число не больше $MAX_CONTEXT_TOKENS"
        maxTokens != null && maxTokens !in 1..MAX_OUTPUT_TOKENS ->
            "Лимит ответа: введите целое положительное число не больше $MAX_OUTPUT_TOKENS"
        maxTokens != null && maxTokens >= (contextTokens ?: AssistantResponseProfile.DEFAULT_CONTEXT_TOKENS) ->
            "Лимит ответа должен быть меньше контекста модели"
        else -> null
    }

    private fun saveCustom(context: Context, models: List<AiModel>) {
        val array = JsonArray(models.map { m ->
            val fields = mutableMapOf(
                "id" to JsonPrimitive(m.id),
                "name" to JsonPrimitive(m.name),
                "url" to JsonPrimitive(m.url),
                "apiKey" to JsonPrimitive(m.apiKey),
                "remoteModel" to JsonPrimitive(m.remoteModel)
            )
            m.contextTokens?.let { fields["contextTokens"] = JsonPrimitive(it) }
            m.maxTokens?.let { fields["maxTokens"] = JsonPrimitive(it) }
            JsonObject(fields)
        })
        customFile(context).writeText(array.toString())
    }

    private fun isHttpUrl(value: String): Boolean =
        value.startsWith("http://", ignoreCase = true) || value.startsWith("https://", ignoreCase = true)

    /** Добавляет модель по URL (GGUF для телефона или API с именем модели на сервере). */
    fun addCustomModel(context: Context, name: String, url: String, apiKey: String, remoteModel: String = ""): Result<AiModel> {
        customModelError(name, url, remoteModel, null, null)?.let {
            return Result.failure(IllegalArgumentException(it))
        }
        val model = AiModel(
            id = "custom-" + UUID.randomUUID().toString().take(8),
            name = name.trim().take(80),
            params = "", sizeMb = 0, ramGb = 0,
            note = "Добавлена вручную", url = url.trim(), recommended = false,
            chip = "—", freeMb = 0, risk = "",
            apiKey = apiKey.trim(), custom = true, remoteModel = remoteModel.trim()
        )
        return runCatching {
            saveCustom(context, loadCustom(context) + model)
            AppLog.i(TAG, "модель добавлена вручную: ${model.id}, \"${model.name}\", url=${AppLog.maskUrl(model.url)}")
            model
        }
    }

    private fun customModelError(
        name: String, url: String, remoteModel: String, contextTokens: Int?, maxTokens: Int?
    ): String? {
        val cleanRemote = remoteModel.trim()
        if (name.isBlank() || !isHttpUrl(url.trim())) {
            return "Укажите название и URL модели (http:// или https://)"
        }
        if (cleanRemote.any { it.isISOControl() } || cleanRemote.length > 200) {
            return "Имя модели на сервере слишком длинное или содержит недопустимые символы"
        }
        if (cleanRemote.isNotEmpty()) return remoteLimitsError(contextTokens, maxTokens)
        return if (contextTokens != null || maxTokens != null) {
            "Контекст и лимит ответа задаются только для API-модели"
        } else null
    }

    /** Проверяет и применяет изменения черновика карточки, сохраняя её id и тип. */
    internal fun editedCustomModel(
        existing: AiModel, name: String, url: String, apiKey: String, remoteModel: String,
        contextTokens: Int?, maxTokens: Int?
    ): Result<AiModel> {
        customModelError(name, url, remoteModel, contextTokens, maxTokens)?.let {
            return Result.failure(IllegalArgumentException(it))
        }
        val cleanRemote = remoteModel.trim()
        val isApi = cleanRemote.isNotEmpty()
        return Result.success(existing.copy(
            name = name.trim().take(80), url = url.trim(), apiKey = apiKey.trim(),
            remoteModel = cleanRemote, contextTokens = if (isApi) contextTokens else null,
            maxTokens = if (isApi) maxTokens else null
        ))
    }

    /** Редактирует только добавленную вручную карточку; встроенные и скачанные файлы не затрагиваются. */
    fun updateCustomModel(
        context: Context, id: String, name: String, url: String, apiKey: String,
        remoteModel: String, contextTokens: Int?, maxTokens: Int?
    ): Result<AiModel> {
        val stored = loadCustom(context)
        val existing = stored.firstOrNull { it.id == id }
            ?: return Result.failure(IllegalArgumentException("Ручная модель не найдена"))
        val updated = editedCustomModel(existing, name, url, apiKey, remoteModel, contextTokens, maxTokens)
            .getOrElse { return Result.failure(it) }
        return runCatching {
            saveCustom(context, stored.map { if (it.id == id) updated else it })
            AppLog.i(TAG, "модель изменена вручную: $id, \"${updated.name}\", API=${updated.remoteModel.isNotBlank()}, контекст=${updated.contextTokens ?: "авто"}, ответ=${updated.maxTokens ?: "авто"}")
            updated
        }
    }

    /** Дополняет только незаданные лимиты опубликованными сервером; ручной выбор не перезаписывает. */
    internal fun withPublishedLimits(model: AiModel, defaults: RemoteModelDefaults): AiModel {
        if (!model.custom || model.remoteModel.isBlank()) return model
        val publishedContext = defaults.contextTokens?.takeIf { it in 1..MAX_CONTEXT_TOKENS }
        val context = model.contextTokens ?: publishedContext?.takeIf { candidate ->
            model.maxTokens?.let { candidate > it } ?: true
        }
        val max = model.maxTokens ?: defaults.maxTokens?.takeIf {
            it in 1..MAX_OUTPUT_TOKENS && it < (context ?: AssistantResponseProfile.DEFAULT_CONTEXT_TOKENS)
        }
        return model.copy(contextTokens = context, maxTokens = max)
    }

    /** Сохраняет автоматически полученные значения для выбранной ручной API-модели. */
    fun savePublishedLimits(context: Context, id: String, defaults: RemoteModelDefaults): Result<AiModel> {
        val stored = loadCustom(context)
        val existing = stored.firstOrNull { it.id == id }
            ?: return Result.failure(IllegalArgumentException("Ручная модель не найдена"))
        val updated = withPublishedLimits(existing, defaults)
        if (updated == existing) return Result.success(existing)
        return runCatching {
            saveCustom(context, stored.map { if (it.id == id) updated else it })
            AppLog.i(TAG, "значения API-модели $id сохранены автоматически: контекст=${updated.contextTokens ?: "авто"}, ответ=${updated.maxTokens ?: "авто"}")
            updated
        }
    }

    private fun selectedFile(context: Context): File = File(dir(context), "selected.txt")

    /** Выбранная модель; при первом запуске — рекомендованная. */
    fun selectedId(context: Context): String {
        val saved = runCatching { selectedFile(context).readText().trim() }.getOrNull()
        val models = allModels(context)
        return saved?.takeIf { id -> models.any { it.id == id } }
            ?: models.firstOrNull { it.recommended }?.id ?: MODELS.first { it.recommended }.id
    }

    fun select(context: Context, id: String) {
        if (allModels(context).none { it.id == id }) return
        runCatching { selectedFile(context).writeText(id) }
        AppLog.i(TAG, "выбрана модель: $id")
    }

    fun modelFile(context: Context, id: String = selectedId(context)): File = File(dir(context), "$id.gguf")

    /**
     * Старые версии хранили один файл assistant/model.gguf (0.5B).
     * Переносим его под имя модели, чтобы не качать заново.
     */
    fun migrateLegacyModel(context: Context) {
        val legacy = File(dir(context), "model.gguf")
        val target = File(dir(context), "qwen2.5-0.5b.gguf")
        if (!legacy.isFile || target.isFile) return
        if (legacy.length() < MIN_MODEL_BYTES) return
        if (legacy.renameTo(target)) {
            AppLog.i(TAG, "старая модель перенесена: ${target.name}, ${target.length()} байт")
        } else {
            AppLog.w(TAG, "не удалось перенести старую модель ${legacy.absolutePath}")
        }
    }

    fun isDownloaded(context: Context, id: String = selectedId(context)): Boolean =
        modelFile(context, id).let { it.isFile && it.length() > MIN_MODEL_BYTES }

    fun downloadedIds(context: Context): Set<String> =
        allModels(context).filter { isDownloaded(context, it.id) }.map { it.id }.toSet()

    /**
     * Скачивает модель во временный .part и переименовывает по завершении.
     * Отмена корутины удаляет .part и обрывает соединение.
     */
    suspend fun download(
        context: Context,
        id: String,
        onProgress: (downloaded: Long, total: Long) -> Unit
    ): Result<File> = withContext(Dispatchers.IO) {
        val model = modelById(context, id)
        val target = modelFile(context, model.id)
        val part = File(target.parentFile, target.name + ".part")
        if (part.exists()) part.delete()

        var connection: HttpURLConnection? = null
        var cancelHandle: DisposableHandle? = null
        try {
            val conn = openModelConnection(model)
            connection = conn
            cancelHandle = currentCoroutineContext()[Job]?.invokeOnCompletion { cause ->
                // Отмена отрывает блокирующий read() сразу, а не через 30 с.
                if (cause is CancellationException) runCatching { conn.disconnect() }
            }

            val code = conn.responseCode
            if (code != HttpURLConnection.HTTP_OK) throw IOException("HTTP $code")
            val total = conn.contentLengthLong.takeIf { it > 0 } ?: -1L
            AppLog.i(TAG, "скачивание ${model.id}: HTTP 200, размер $total байт")

            var downloaded = 0L
            onProgress(0L, total)
            conn.inputStream.use { input ->
                part.outputStream().use { output ->
                    val buffer = ByteArray(BUFFER_BYTES)
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val read = input.read(buffer)
                        if (read < 0) break
                        output.write(buffer, 0, read)
                        downloaded += read
                        onProgress(downloaded, total)
                    }
                }
            }

            if (total > 0L && downloaded != total) {
                throw IOException("получено $downloaded из $total байт")
            }
            if (!part.renameTo(target)) {
                part.copyTo(target, overwrite = true)
                part.delete()
            }
            onProgress(downloaded, if (total > 0L) total else downloaded)
            AppLog.i(TAG, "модель скачана: ${target.absolutePath}, ${target.length()} байт")
            Result.success(target)
        } catch (e: CancellationException) {
            AppLog.i(TAG, "скачивание модели отменено")
            part.delete()
            throw e
        } catch (t: Throwable) {
            // Если корутину отменили во время блокирующего чтения, это не сетевая ошибка.
            currentCoroutineContext().ensureActive()
            AppLog.e(TAG, "не удалось скачать модель: ${t.javaClass.simpleName}: ${t.message}", t)
            part.delete()
            Result.failure(t)
        } finally {
            cancelHandle?.dispose()
            connection?.disconnect()
        }
    }

    private fun openModelConnection(model: AiModel): HttpURLConnection =
        openHttpConnection(model.url, model.apiKey)

    internal fun openHttpConnection(url: String, apiKey: String, readTimeoutMs: Int = TIMEOUT_MS): HttpURLConnection =
        (URL(url).openConnection() as HttpURLConnection).apply {
            instanceFollowRedirects = true
            connectTimeout = TIMEOUT_MS
            readTimeout = readTimeoutMs
            setRequestProperty("User-Agent", "XrayClient/1.0 (Android)")
            if (apiKey.isNotBlank()) {
                setRequestProperty("Authorization", "Bearer $apiKey")
            }
        }

    /** Проверяет URL модели теми же GET и заголовками, что и загрузчик, не читая тело файла. */
    suspend fun checkAvailability(model: AiModel): Result<Long> = withContext(Dispatchers.IO) {
        var connection: HttpURLConnection? = null
        try {
            val startedAt = System.nanoTime()
            val conn = if (model.remoteModel.isNotBlank()) {
                openHttpConnection(RemoteModelClient.modelsEndpoint(model.url), model.apiKey)
            } else {
                openModelConnection(model)
            }
            connection = conn
            val code = conn.responseCode
            if (code != HttpURLConnection.HTTP_OK) throw IOException("HTTP $code")
            val elapsedMs = (System.nanoTime() - startedAt) / 1_000_000
            AppLog.i(TAG, "проверка модели ${model.id}: HTTP 200, $elapsedMs мс")
            Result.success(elapsedMs)
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            AppLog.e(TAG, "модель ${model.id} недоступна: ${t.javaClass.simpleName}: ${t.message}", t)
            Result.failure(t)
        } finally {
            connection?.disconnect()
        }
    }

    fun delete(context: Context, id: String = selectedId(context)) {
        val target = modelFile(context, id)
        val part = File(target.parentFile, target.name + ".part")
        val targetRemoved = target.isFile && target.delete()
        val partRemoved = part.isFile && part.delete()
        if (targetRemoved || partRemoved) AppLog.i(TAG, "модель удалена: $id")
        if (loadCustom(context).any { it.id == id }) {
            runCatching { saveCustom(context, loadCustom(context).filterNot { it.id == id }) }
            AppLog.i(TAG, "ручная модель удалена из списка: $id")
        }
    }
}
