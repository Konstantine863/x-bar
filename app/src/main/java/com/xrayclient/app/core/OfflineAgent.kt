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
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/**
 * Локальная LLM для офлайн-режима: список моделей, выбор и скачивание.
 * Анализ правил (RulesAssistant) работает без модели.
 */
data class AiModel(
    val id: String,
    val name: String,
    val params: String,
    val sizeMb: Int,
    val ramGb: Int,
    val note: String,
    val url: String,
    val recommended: Boolean = false
)

object OfflineAgent {

    private const val TAG = "OfflineAgent"
    private const val MIN_MODEL_BYTES = 50L * 1024 * 1024
    private const val BUFFER_BYTES = 64 * 1024
    private const val TIMEOUT_MS = 30_000

    /** Модели GGUF, проверенные с llama.cpp; каждая качается отдельным файлом. */
    val MODELS: List<AiModel> = listOf(
        AiModel(
            id = "qwen2.5-0.5b",
            name = "Qwen2.5 0.5B",
            params = "0,5 млрд",
            sizeMb = 470,
            ramGb = 2,
            note = "Самая быстрая, для слабых телефонов. Отвечает коротко, иногда путается.",
            url = "https://huggingface.co/Qwen/Qwen2.5-0.5B-Instruct-GGUF/resolve/main/" +
                "qwen2.5-0.5b-instruct-q4_k_m.gguf?download=true"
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
            recommended = true
        ),
        AiModel(
            id = "qwen2.5-3b",
            name = "Qwen2.5 3B",
            params = "3 млрд",
            sizeMb = 2000,
            ramGb = 6,
            note = "Лучшее качество для сложных вопросов, но медленнее и греет телефон.",
            url = "https://huggingface.co/Qwen/Qwen2.5-3B-Instruct-GGUF/resolve/main/" +
                "qwen2.5-3b-instruct-q4_k_m.gguf?download=true"
        )
    )

    fun modelById(id: String): AiModel = MODELS.firstOrNull { it.id == id } ?: MODELS[1]

    private fun dir(context: Context): File =
        File(context.applicationContext.filesDir, "assistant").apply { mkdirs() }

    private fun selectedFile(context: Context): File = File(dir(context), "selected.txt")

    /** Выбранная модель; при первом запуске — рекомендованная. */
    fun selectedId(context: Context): String {
        val saved = runCatching { selectedFile(context).readText().trim() }.getOrNull()
        return saved?.takeIf { id -> MODELS.any { it.id == id } } ?: MODELS.first { it.recommended }.id
    }

    fun select(context: Context, id: String) {
        if (MODELS.none { it.id == id }) return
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
        MODELS.filter { isDownloaded(context, it.id) }.map { it.id }.toSet()

    /**
     * Скачивает модель во временный .part и переименовывает по завершении.
     * Отмена корутины удаляет .part и обрывает соединение.
     */
    suspend fun download(
        context: Context,
        id: String,
        onProgress: (downloaded: Long, total: Long) -> Unit
    ): Result<File> = withContext(Dispatchers.IO) {
        val model = modelById(id)
        val target = modelFile(context, model.id)
        val part = File(target.parentFile, target.name + ".part")
        if (part.exists()) part.delete()

        var connection: HttpURLConnection? = null
        var cancelHandle: DisposableHandle? = null
        try {
            val conn = (URL(model.url).openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = true
                connectTimeout = TIMEOUT_MS
                readTimeout = TIMEOUT_MS
                setRequestProperty("User-Agent", "XrayClient/1.0 (Android)")
            }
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

    fun delete(context: Context, id: String = selectedId(context)) {
        val target = modelFile(context, id)
        val part = File(target.parentFile, target.name + ".part")
        val targetRemoved = target.isFile && target.delete()
        val partRemoved = part.isFile && part.delete()
        if (targetRemoved || partRemoved) AppLog.i(TAG, "модель удалена: $id")
    }
}
