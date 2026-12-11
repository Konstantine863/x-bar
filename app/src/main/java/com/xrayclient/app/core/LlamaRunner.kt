package com.xrayclient.app.core

import android.content.Context
import com.xrayclient.app.util.AppLog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader

/**
 * Локальный запуск GGUF-модели через llama.cpp (бинарь llama-completion из APK).
 *
 * Бинарь и его .so лежат в nativeLibraryDir: только оттуда Android разрешает exec.
 * Требуется android:extractNativeLibs="true" — иначе файлов на диске нет.
 */
object LlamaRunner {

    private const val TAG = "LlamaRunner"
    private const val BINARY = "libllama_completion.so"
    private const val IM_START = "<|im_start|>"
    private const val IM_END = "<|im_end|>"

    /** Сколько символов диагностики передавать модели (контекст 2048 токенов). */
    private const val MAX_DIAGNOSTICS_CHARS = 1200
    private const val DEFAULT_SYSTEM =
        "Ты — локальный ИИ-помощник приложения BAR-COM (VPN-клиент для Android). " +
            "Работаешь офлайн на телефоне пользователя: модель Qwen2.5 (GGUF) через llama.cpp, без доступа к интернету " +
            "и без чужих данных. Помогаешь разбирать проблемы подключения по логу и настройкам приложения. " +
            "Отвечай кратко, по-русски, по делу. Не выдумывай факты: если данных в контексте не хватает — так и скажи."

    /** Строки логгера llama.cpp и служебный вывод загрузки модели. */
    private val SERVICE_LINE = Regex(
        """^\s*\d+(?:\.\d+)+\s+[IWE]\s+""" +
            """|^\s*(?:llama_|ggml_|load_tensors|print_info|common_|main:|build:|system_info|sampler|generate:|encoding:)"""
    )

    /** Параметры сэмплера и подсказки интерактивного режима llama-completion. */
    private val NOISE_LINE = Regex(
        """^\s*(?:repeat_|dry_|top_|mirostat\b|xtc_|typical_|min_p\b|temp\s*=)""" +
            """|^\s*[a-z_]{2,}\s*=\s*[-0-9.]+\s*,""" +
            """|^\s*-\s*(?:To return control|If you want to submit)""" +
            """|^\s*>\s*(?:EOF by user)?\s*$""" +
            """|^\s*(?:system|user)\s*$"""
    )

    fun binary(context: Context): File =
        File(context.applicationInfo.nativeLibraryDir, BINARY)

    fun isAvailable(context: Context): Boolean =
        binary(context).exists() && OfflineAgent.isDownloaded(context)

    /**
     * Один вопрос — один ответ. Модель загружается каждым запуском (~2–5 с для 0.5B),
     * поэтому вызывать на IO-диспетчере и не чаще одного запроса за раз.
     */
    suspend fun ask(
        context: Context,
        question: String,
        diagnostics: String = "",
        system: String = DEFAULT_SYSTEM,
        maxTokens: Int = 192,
        threads: Int = 4,
        /** Сколько символов диагностики отдать модели: для «всех логов» нужно больше 1200. */
        maxDiagnosticsChars: Int = MAX_DIAGNOSTICS_CHARS,
        onChunk: (String) -> Unit = {}
    ): Result<String> = withContext(Dispatchers.IO) {
        val binary = binary(context)
        if (!binary.exists()) {
            return@withContext Result.failure(IllegalStateException("нет бинаря llama-completion в APK"))
        }
        val model = OfflineAgent.modelFile(context)
        if (!OfflineAgent.isDownloaded(context)) {
            return@withContext Result.failure(IllegalStateException("модель не скачана"))
        }

        val prompt = chatPrompt(system, composeUserMessage(question, diagnostics, maxDiagnosticsChars))
        val command = listOf(
            binary.absolutePath,
            "-m", model.absolutePath,
            "-p", prompt,
            "-n", maxTokens.toString(),
            "-t", threads.toString(),
            "-c", "4096",
            "-no-cnv",
            "--no-warmup",
            "--no-display-prompt"
        )
        AppLog.i(TAG, "запуск: ${command.joinToString(" ").take(300)}")

        val process = try {
            ProcessBuilder(command)
                .directory(context.filesDir)
                .redirectErrorStream(true)
                .apply {
                    environment()["LD_LIBRARY_PATH"] =
                        context.applicationInfo.nativeLibraryDir
                }
                .start()
        } catch (t: Throwable) {
            AppLog.e(TAG, "не удалось запустить бинарь", t)
            return@withContext Result.failure(t)
        }

        val output = StringBuilder()
        try {
            process.outputStream.close()
            BufferedReader(InputStreamReader(process.inputStream)).use { reader ->
                while (true) {
                    ensureActive()
                    val line = reader.readLine() ?: break
                    // llama.cpp печатает служебные строки: "0.00.002.949 I llama_completion: ...",
                    // "load_tensors:", "llama_perf_*", "print_info:", "common_init_from_params".
                    if (SERVICE_LINE.containsMatchIn(line)) continue
                    output.append(if (output.isEmpty()) line else "\n$line")
                    onChunk(line)
                }
            }
            process.waitFor()
        } finally {
            runCatching { process.destroy() }
        }

        val text = clean(output.toString())
        AppLog.i(TAG, "готово: ${text.length} симв.")
        if (text.isBlank()) {
            Result.failure(IllegalStateException("модель не ответила"))
        } else {
            Result.success(text)
        }
    }

    /** Chat-шаблон Qwen2.5 (ChatML): модель не видит служебных токенов в ответе. */
    /** Вопрос пользователя + сжатая диагностика (находки правил и хвост лога). */
    private fun composeUserMessage(question: String, diagnostics: String, limit: Int): String {
        val ctx = diagnostics.trim()
        if (ctx.isEmpty()) return question.trim()
        val trimmed = if (ctx.length <= limit) ctx else ctx.takeLast(limit)
        return buildString {
            append(question.trim()).append("\n\n")
            append("Данные диагностики приложения (могут помочь ответить):\n")
            append(trimmed)
        }
    }

    private fun chatPrompt(system: String, question: String): String = buildString {
        append(IM_START).append("system\n").append(system.trim()).append(IM_END).append('\n')
        append(IM_START).append("user\n").append(question.trim()).append(IM_END).append('\n')
        append(IM_START).append("assistant\n")
    }

    /** Оставляем только ответ ассистента: без эха шаблона, параметров сэмплера и REPL-подсказок. */
    private fun clean(raw: String): String {
        var text = raw.replace("\u0000", "").replace("\r", "")

        // llama-completion работает в интерактивном режиме: ответ идёт после приглашения "> ".
        val eof = text.lastIndexOf("> EOF by user")
        if (eof > 0) text = text.substring(0, eof)
        val prompt = text.lastIndexOf("\n> ")
        if (prompt > 0) text = text.substring(prompt + 1)

        val assistantMarker = "$IM_START" + "assistant"
        val start = text.lastIndexOf(assistantMarker)
        if (start >= 0) text = text.substring(start + assistantMarker.length)
        text = text.substringAfterLast("assistant\n", text)
        text = text.replace(Regex("<\\|[^|>]*\\|>"), " ")
        text = text.substringBefore(IM_END)

        return text.lines()
            .filterNot { NOISE_LINE.containsMatchIn(it) }
            .joinToString("\n")
            .replace("[end of text]", "")
            .replace(Regex("^\\s*(Assistant|Assistant:|Ассистент:)\\s*"), "")
            .trim(' ', ':', '\n', '>')
    }
}


