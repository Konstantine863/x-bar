package com.xrayclient.app.core

import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import com.xrayclient.app.service.AssistantInferenceService
import com.xrayclient.app.util.AppForeground
import com.xrayclient.app.util.AppLog
import com.xrayclient.app.util.AssistantNotifier
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Состояние запроса локального помощника, не привязанное к Compose-экрану:
 * генерация выполняется в foreground-сервисе AssistantInferenceService и переживает
 * уход приложения в фон и пересоздание экрана. Single-flight: одновременно один запрос.
 *
 * Последний результат сохраняется в filesDir/assistant/last_result.json — его
 * восстанавливаем при холодном старте по нажатию на уведомление.
 */
object AssistantTaskManager {

    private const val TAG = "AssistantTaskManager"
    private const val RESULT_DIR = "assistant"
    private const val RESULT_FILE = "last_result.json"

    /** Буфер процесса: последние ~200 строк или ~16 КБ — что наступит раньше (FR-016). */
    private const val PROCESS_LOG_MAX_LINES = 200
    private const val PROCESS_LOG_MAX_CHARS = 16 * 1024

    enum class Status { IDLE, RUNNING, SUCCESS, ERROR }

    data class State(
        val status: Status = Status.IDLE,
        val requestId: Long = 0L,
        val question: String = "",
        val answer: String? = null,
        val error: String? = null,
        /** Диагностика, переданная модели (находки правил + хвост лога); для отладки. */
        val diagnostics: String = "",
        /** Ограниченный буфер сырых строк процесса llama.cpp (режим разработчика, FR-016). */
        val processLog: List<String> = emptyList()
    )

    private data class PendingRequest(
        val requestId: Long,
        val question: String,
        val diagnostics: String,
        val answerLevel: AnswerLevel = AnswerLevel.SIMPLE,
        val longAnswer: Boolean = false,
        /** Модель, выбранная при старте: удаление из списка не подменит её другим движком. */
        val model: AiModel? = null
    )

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()

    private var appContext: Context? = null

    @Volatile
    private var pending: PendingRequest? = null

    @Volatile
    private var lastRequestId = 0L

    /**
     * Scope приложения: запрос, запущенный через askAsync, доживает до foreground-сервиса
     * даже если экран (и его rememberCoroutineScope) уничтожен — уход с экрана или Back
     * во время вычисления диагностики не теряет запрос.
     */
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /**
     * Single-flight в окне «запланирован, но ещё не запущен»: пока askAsync вычисляет
     * диагностику, повторный вызов игнорируется (атомарно, без гонок между потоками).
     */
    private val askScheduled = AtomicBoolean(false)

    /**
     * Ограниченный буфер строк процесса: вызывается из IO-потока LlamaRunner, поэтому
     * синхронизирован; при переполнении отбрасываются самые старые строки.
     */
    private val processBuffer = ArrayDeque<String>()
    private var processBufferChars = 0

    private fun appendProcessLine(line: String) = synchronized(processBuffer) {
        processBuffer.addLast(line)
        processBufferChars += line.length + 1
        while (processBuffer.size > PROCESS_LOG_MAX_LINES ||
            processBufferChars > PROCESS_LOG_MAX_CHARS
        ) {
            processBufferChars -= processBuffer.removeFirst().length + 1
        }
        _state.value = _state.value.copy(processLog = processBuffer.toList())
    }

    private fun clearProcessBuffer() = synchronized(processBuffer) {
        processBuffer.clear()
        processBufferChars = 0
    }

    /**
     * Точка входа из UI-колбэка: вычисление diagnostics() и start() выполняются в
     * application-scoped корутине (appScope), поэтому уход с экрана или нажатие Back
     * во время чтения логов не теряет запрос. Повторный вызов, пока запрос запланирован
     * или выполняется, игнорируется (single-flight). Возвращает true, если запрос принят.
     */
    fun askAsync(
        context: Context,
        question: String,
        answerLevel: AnswerLevel = AnswerLevel.SIMPLE,
        longAnswer: Boolean = false,
        diagnostics: suspend () -> String
    ): Boolean {
        if (_state.value.status == Status.RUNNING) return false
        if (!askScheduled.compareAndSet(false, true)) return false
        val ctx = context.applicationContext
        val requestId = ++lastRequestId
        appScope.launch {
            try {
                // Ошибка диагностики не роняет приложение: показываем её как ошибку запроса.
                runCatching { diagnostics() }.fold(
                    onSuccess = { diag -> start(ctx, question, diag, answerLevel, longAnswer) },
                    onFailure = { t ->
                        AppLog.w(TAG, "запрос #$requestId: не удалось вычислить диагностику: ${t.message}")
                        fail(ctx, PendingRequest(requestId, question.trim(), "", answerLevel, longAnswer), t.message ?: t.javaClass.simpleName)
                    }
                )
            } finally {
                askScheduled.set(false)
            }
        }
        return true
    }

    /**
     * Сохраняет запрос и запускает foreground-сервис. Если запрос уже выполняется —
     * новый игнорируется (single-flight). Возвращает true, если запрос принят.
     */
    fun start(
        context: Context,
        question: String,
        diagnostics: String,
        answerLevel: AnswerLevel = AnswerLevel.SIMPLE,
        longAnswer: Boolean = false
    ): Boolean {
        if (_state.value.status == Status.RUNNING) return false
        val ctx = context.applicationContext
        appContext = ctx
        val request = PendingRequest(
            ++lastRequestId, question.trim(), diagnostics, answerLevel, longAnswer,
            OfflineAgent.modelById(ctx, OfflineAgent.selectedId(ctx))
        )
        pending = request
        // Буфер процесса принадлежит запросу: новый запрос начинает его с нуля (FR-016).
        clearProcessBuffer()
        _state.value = State(
            status = Status.RUNNING,
            requestId = request.requestId,
            question = request.question,
            diagnostics = request.diagnostics
        )
        return try {
            ContextCompat.startForegroundService(
                ctx,
                Intent(ctx, AssistantInferenceService::class.java)
            )
            AppLog.i(TAG, "запрос #${request.requestId} запущен в сервисе")
            true
        } catch (t: Throwable) {
            // Сервис не стартовал: сбрасываем состояние, чтобы UI не завис в «выполняется».
            pending = null
            fail(ctx, request, t.message ?: t.javaClass.simpleName)
            false
        }
    }

    /**
     * Выполняет сохранённый запрос через API ручной модели или локальный LlamaRunner. Вызывается из
     * AssistantInferenceService на Dispatchers.IO; повторный вызов без запроса — no-op.
     */
    suspend fun executePending(context: Context) {
        val request = pending ?: return
        pending = null
        appContext = context.applicationContext
        val model = request.model ?: OfflineAgent.modelById(context, OfflineAgent.selectedId(context))
        val remote = model.custom && model.remoteModel.isNotBlank()
        val maxTokens = AssistantResponseProfile.generationLimit(
            level = request.answerLevel,
            longAnswer = request.longAnswer,
            configuredMaxTokens = if (remote) model.maxTokens else null,
            contextTokens = if (remote) model.contextTokens else null
        )
        val contextSize = if (remote) {
            model.contextTokens ?: AssistantResponseProfile.DEFAULT_CONTEXT_TOKENS
        } else {
            AssistantResponseProfile.DEFAULT_CONTEXT_TOKENS
        }
        AppLog.i(TAG, "запрос #${request.requestId}: профиль=${request.answerLevel.storedValue}, лимит=$maxTokens, контекст=$contextSize, API=$remote")
        val result = if (remote) {
            RemoteModelClient.ask(model, request.question, request.diagnostics, maxTokens, request.answerLevel)
        } else {
            LlamaRunner.ask(
                context = context,
                question = request.question,
                diagnostics = request.diagnostics,
                system = AssistantResponseProfile.systemPrompt(request.answerLevel, local = true),
                maxTokens = maxTokens,
                contextSize = contextSize,
                onProcessLine = ::appendProcessLine
            )
        }
        result.fold(
            onSuccess = { complete(request, it) },
            onFailure = { fail(context.applicationContext, request, it.message ?: it.javaClass.simpleName) }
        )
    }

    /** Возвращает текущее состояние и сбрасывает его в IDLE. */
    fun consume(): State {
        val current = _state.value
        clear()
        return current
    }

    /** Сбрасывает состояние в IDLE (новый запрос или очистка экрана). */
    fun clear() {
        pending = null
        _state.value = State()
    }

    /**
     * Восстанавливает последний результат из файла (холодный старт по нажатию на
     * уведомление). Не перетирает выполняющийся запрос. Возвращает true, если
     * состояние восстановлено.
     */
    fun restoreLastResult(context: Context): Boolean {
        if (_state.value.status == Status.RUNNING) return false
        return runCatching {
            val file = File(File(context.filesDir, RESULT_DIR), RESULT_FILE)
            if (!file.isFile) return@runCatching false
            val json = JSONObject(file.readText())
            val answer = json.optString("answer").takeIf { it.isNotEmpty() }
            val error = json.optString("error").takeIf { it.isNotEmpty() }
            if (answer == null && error == null) return@runCatching false
            _state.value = State(
                status = if (answer != null) Status.SUCCESS else Status.ERROR,
                requestId = json.optLong("requestId"),
                question = json.optString("question"),
                answer = answer,
                error = error
            )
            AppLog.i(TAG, "последний результат восстановлен из файла")
            true
        }.getOrElse {
            AppLog.w(TAG, "не удалось восстановить последний результат: ${it.message}")
            false
        }
    }

    private fun complete(request: PendingRequest, answer: String) {
        _state.value = State(
            status = Status.SUCCESS,
            requestId = request.requestId,
            question = request.question,
            answer = answer,
            diagnostics = request.diagnostics,
            // Буфер процесса сохраняем: панель разработчика видит его до следующего запроса.
            processLog = _state.value.processLog
        )
        persist(request, answer = answer, error = null)
        val ctx = appContext
        // Уведомление — только когда приложение свёрнуто: на переднем плане ответ виден в чате.
        if (ctx != null && !AppForeground.isForeground) {
            AssistantNotifier.notifyAnswer(ctx, request.requestId, request.question, answer)
        }
        AppLog.i(TAG, "запрос #${request.requestId} завершён: ${answer.length} симв.")
    }

    private fun fail(context: Context, request: PendingRequest, error: String) {
        appContext = context
        _state.value = State(
            status = Status.ERROR,
            requestId = request.requestId,
            question = request.question,
            error = error,
            diagnostics = request.diagnostics,
            processLog = _state.value.processLog
        )
        persist(request, answer = null, error = error)
        AppLog.w(TAG, "запрос #${request.requestId} завершился ошибкой: $error")
    }

    private fun persist(request: PendingRequest, answer: String?, error: String?) {
        val ctx = appContext ?: return
        runCatching {
            val dir = File(ctx.filesDir, RESULT_DIR)
            if (!dir.exists()) dir.mkdirs()
            val json = JSONObject()
                .put("requestId", request.requestId)
                .put("question", request.question)
                .put("answer", answer ?: JSONObject.NULL)
                .put("error", error ?: JSONObject.NULL)
                .put("finishedAt", System.currentTimeMillis())
            File(dir, RESULT_FILE).writeText(json.toString())
        }.onFailure {
            AppLog.w(TAG, "не удалось сохранить последний результат: ${it.message}")
        }
    }
}
