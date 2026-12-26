package com.xrayclient.app.core

import android.content.Context
import android.os.Build
import com.xrayclient.app.util.AppLog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import java.util.concurrent.TimeUnit

/** Единственный процесс llama.cpp: второй запуск отклоняется, старый владелец не может снять регистрацию нового. */
internal class SingleProcessOwner(
    private val terminateTimeoutMs: Long = 1000L,
    private val forceTerminate: (Process) -> Unit = { target ->
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) target.destroyForcibly() else target.destroy()
    },
) {
    private val lock = Any()
    private var process: Process? = null

    fun launch(factory: () -> Process): Process? = synchronized(lock) {
        if (process != null) return null
        factory().also { process = it }
    }

    fun release(started: Process) {
        synchronized(lock) {
            if (process === started && !isAlive(started)) process = null
        }
    }

    fun terminateRunning() {
        val current = synchronized(lock) { process } ?: return
        terminate(current)
        synchronized(lock) {
            if (process === current && !isAlive(current)) process = null
        }
    }

    private fun terminate(target: Process) {
        if (!isAlive(target)) return
        runCatching { target.destroy() }
        if (waitForExit(target)) return
        // destroyForcibly появился в API 26; на более старых Android остаётся destroy().
        runCatching { forceTerminate(target) }
        waitForExit(target)
    }

    private fun waitForExit(target: Process): Boolean {
        val deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(terminateTimeoutMs)
        while (isAlive(target)) {
            val remaining = deadline - System.nanoTime()
            if (remaining <= 0L) return false
            try {
                Thread.sleep(TimeUnit.NANOSECONDS.toMillis(remaining).coerceIn(1L, 20L))
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
                return !isAlive(target)
            }
        }
        return true
    }

    // exitValue() есть на всех поддерживаемых API, в отличие от Process.isAlive()/waitFor(timeout).
    private fun isAlive(target: Process): Boolean = runCatching {
        target.exitValue()
        false
    }.getOrDefault(true)
}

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

    /** Грубая оценка: ~2 символа русского текста на токен (с запасом). */
    internal const val CHARS_PER_TOKEN = 2

    /** Запас под шаблон ChatML и сэмплер, в токенах. */
    internal const val TOKEN_MARGIN = 64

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
        /** Контекст модели в токенах; при нехватке под prompt + ответ увеличивается. */
        contextSize: Int = 4096,
        threads: Int = 4,
        onChunk: (String) -> Unit = {},
        /** Сырые строки stdout/stderr процесса llama.cpp до фильтрации служебных (FR-015). */
        onProcessLine: (String) -> Unit = {}
    ): Result<String> = withContext(Dispatchers.IO) {
        val binary = binary(context)
        if (!binary.exists()) {
            return@withContext Result.failure(IllegalStateException("нет бинаря llama-completion в APK"))
        }
        val model = OfflineAgent.modelFile(context)
        if (!OfflineAgent.isDownloaded(context)) {
            return@withContext Result.failure(IllegalStateException("модель не скачана"))
        }

        val prompt = chatPrompt(system, composeUserMessage(question, diagnostics))
        // Бюджет потоков оставляет запас CPU для VPN-пути: connect/switch/ping не должны
        // ждать генерацию и не должны голодать из-за модели (FR-017).
        val effectiveThreads = resolveInferenceThreads(
            availableCores = Runtime.getRuntime().availableProcessors(),
            requestedThreads = threads
        )
        val command = buildCommand(
            binaryPath = binary.absolutePath,
            modelPath = model.absolutePath,
            prompt = prompt,
            maxTokens = maxTokens,
            contextSize = contextSize,
            threads = effectiveThreads
        )
        AppLog.i(TAG, "запуск: ${command.joinToString(" ").take(300)}")

        val process = try {
            processOwner.launch {
                ProcessBuilder(command)
                    .directory(context.filesDir)
                    .redirectErrorStream(true)
                    .apply {
                        environment()["LD_LIBRARY_PATH"] =
                            context.applicationInfo.nativeLibraryDir
                    }
                    .start()
            }
        } catch (t: Throwable) {
            AppLog.e(TAG, "не удалось запустить бинарь", t)
            return@withContext Result.failure(t)
        }
        if (process == null) {
            AppLog.w(TAG, "запуск отклонён: llama-completion уже выполняется")
            return@withContext Result.failure(IllegalStateException("llama-completion уже запущен"))
        }

        val output = StringBuilder()
        try {
            process.outputStream.close()
            BufferedReader(InputStreamReader(process.inputStream)).use { reader ->
                while (true) {
                    ensureActive()
                    val line = reader.readLine() ?: break
                    // Сырые строки уходят наблюдателю процесса ДО фильтрации служебных;
                    // ошибка наблюдателя не должна ломать генерацию (FR-015).
                    runCatching { onProcessLine(line) }
                    // llama.cpp печатает служебные строки: "0.00.002.949 I llama_completion: ...",
                    // "load_tensors:", "llama_perf_*", "print_info:", "common_init_from_params".
                    if (SERVICE_LINE.containsMatchIn(line)) continue
                    output.append(if (output.isEmpty()) line else "\n$line")
                    onChunk(line)
                }
            }
            process.waitFor()
        } finally {
            processOwner.terminateRunning()
            processOwner.release(process)
        }

        val text = clean(output.toString())
        AppLog.i(TAG, "готово: ${text.length} симв.")
        if (text.isBlank()) {
            Result.failure(IllegalStateException("модель не ответила"))
        } else {
            Result.success(text)
        }
    }

    /**
     * Чистая сборка команды запуска llama-completion — тестируется на JVM.
     * Контекст гарантированно вмещает prompt + лимит ответа: если -c мало,
     * он увеличивается, а prompt/ответ не обрезаются молча.
     */
    internal fun buildCommand(
        binaryPath: String,
        modelPath: String,
        prompt: String,
        maxTokens: Int,
        contextSize: Int,
        threads: Int
    ): List<String> {
        val needed = prompt.length / CHARS_PER_TOKEN + maxTokens + TOKEN_MARGIN
        val context = maxOf(contextSize, needed)
        return listOf(
            binaryPath,
            "-m", modelPath,
            "-p", prompt,
            "-n", maxTokens.toString(),
            "-t", threads.toString(),
            "-c", context.toString(),
            "-no-cnv",
            "--no-warmup",
            "--no-display-prompt"
        )
    }

    /** Chat-шаблон Qwen2.5 (ChatML): модель не видит служебных токенов в ответе. */
    /**
     * Бюджет потоков для локальной генерации: не более половины доступных ядер,
     * минимум 1 поток и не больше запрошенного — CPU остаётся на VPN-путь (FR-017).
     * Чистая функция, покрыта unit-тестом LlamaRunnerThreadsTest.
     */
    internal fun resolveInferenceThreads(availableCores: Int, requestedThreads: Int): Int =
        maxOf(1, minOf(requestedThreads, maxOf(1, availableCores / 2)))

    /**
     * Вопрос пользователя + диагностика (находки правил и хвост лога).
     * Бюджет диагностики уже применён в AssistantDiagnostics — здесь не обрезаем.
     */
    internal fun composeUserMessage(question: String, diagnostics: String): String {
        val ctx = diagnostics.trim()
        if (ctx.isEmpty()) return question.trim()
        return buildString {
            append(question.trim()).append("\n\n")
            append("Данные диагностики приложения (могут помочь ответить):\n")
            append(ctx)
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

    private val processOwner = SingleProcessOwner()

    /** Останавливает текущий llama-completion и при необходимости добивает его после таймаута. */
    fun destroyRunningProcess() {
        processOwner.terminateRunning()
    }
}
