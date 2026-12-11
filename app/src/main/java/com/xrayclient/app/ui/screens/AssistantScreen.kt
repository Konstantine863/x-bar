package com.xrayclient.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.xrayclient.app.R
import com.xrayclient.app.core.AssistantFinding
import com.xrayclient.app.core.LlamaRunner
import com.xrayclient.app.core.LogPeriod
import com.xrayclient.app.core.ModelTier
import com.xrayclient.app.core.AiModel
import com.xrayclient.app.core.OfflineAgent
import com.xrayclient.app.util.AppForeground
import com.xrayclient.app.util.AssistantNotifier
import com.xrayclient.app.core.RulesAssistant
import com.xrayclient.app.core.Severity
import com.xrayclient.app.ui.components.GradientTitle
import com.xrayclient.app.ui.components.XrayBackground
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Locale

/**
 * Экран «Помощник»: отчёт RulesAssistant по логу/состоянию/настройкам
 * и скачивание локальной модели офлайн-агента.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AssistantScreen(onBack: () -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var findings by remember { mutableStateOf<List<AssistantFinding>?>(null) }
    var analyzing by remember { mutableStateOf(false) }

    var selectedModelId by remember { mutableStateOf(OfflineAgent.selectedId(context)) }
    var downloadedIds by remember { mutableStateOf(OfflineAgent.downloadedIds(context)) }
    var modelDownloaded by remember { mutableStateOf(OfflineAgent.isDownloaded(context)) }
    var modelBytes by remember { mutableLongStateOf(0L) }
    var downloading by remember { mutableStateOf(false) }
    var downloadedBytes by remember { mutableLongStateOf(0L) }
    var totalBytes by remember { mutableLongStateOf(0L) }
    var downloadError by remember { mutableStateOf<String?>(null) }

    var question by remember { mutableStateOf("") }
    var answer by remember { mutableStateOf<String?>(null) }
    var asking by remember { mutableStateOf(false) }
    /** Сколько ждём, прежде чем честно сказать «считаю в фоне». */
    var backgroundHint by remember { mutableStateOf(false) }
    var logPeriod by remember { mutableStateOf(LogPeriod.WEEK) }
    var modelTab by remember { mutableStateOf(ModelTab.RECOMMENDED) }

    fun refreshModelState() {
        OfflineAgent.migrateLegacyModel(context)
        downloadedIds = OfflineAgent.downloadedIds(context)
        modelDownloaded = OfflineAgent.isDownloaded(context, selectedModelId)
        val file = OfflineAgent.modelFile(context, selectedModelId)
        modelBytes = if (file.isFile) file.length() else 0L
    }

    fun runCheck() {
        if (analyzing) return
        analyzing = true
        scope.launch {
            try {
                findings = RulesAssistant.analyze(context, logPeriod)
            } catch (e: CancellationException) {
                throw e
            } catch (t: Throwable) {
                findings = listOf(
                    AssistantFinding(
                        severity = Severity.ERROR,
                        title = "Ошибка анализа",
                        detail = t.message ?: t.javaClass.simpleName,
                        hint = "Повторите проверку. Если ошибка повторяется — сообщите разработчику."
                    )
                )
            } finally {
                analyzing = false
            }
        }
    }

    fun startDownload() {
        if (downloading) return
        downloading = true
        downloadError = null
        downloadedBytes = 0L
        totalBytes = 0L
        scope.launch {
            try {
                OfflineAgent.download(context, selectedModelId) { done, total ->
                    downloadedBytes = done
                    totalBytes = total
                }.fold(
                    onSuccess = { file ->
                        modelBytes = file.length()
                        modelDownloaded = true
                    },
                    onFailure = { e ->
                        downloadError = e.message ?: e.javaClass.simpleName
                    }
                )
            } catch (e: CancellationException) {
                throw e
            } finally {
                downloading = false
                refreshModelState()
            }
        }
    }

    /** Общий запуск модели: диагностика собирается лениво, уже внутри корутины. */
    fun ask(questionText: String, diagnostics: suspend () -> String) {
        if (asking) return
        asking = true
        answer = null
        backgroundHint = false
        scope.launch {
            val hintJob = launch {
                delay(BACKGROUND_HINT_MS)
                if (asking) backgroundHint = true
            }
            var produced: String? = null
            try {
                LlamaRunner.ask(
                    context = context,
                    question = questionText,
                    diagnostics = diagnostics(),
                    maxDiagnosticsChars = LOG_TEXT_LIMIT
                ).fold(
                    onSuccess = {
                        produced = it
                        answer = it
                    },
                    onFailure = { answer = "Не удалось получить ответ: ${it.message ?: it.javaClass.simpleName}" }
                )
            } catch (e: CancellationException) {
                throw e
            } finally {
                hintJob.cancel()
                backgroundHint = false
                asking = false
            }
            produced?.let { text ->
                if (!AppForeground.isForeground) AssistantNotifier.notifyAnswer(context, text)
            }
        }
    }

    fun askModel() {
        val q = question.trim()
        if (asking || q.isEmpty()) return
        if (IDENTITY_QUESTION.containsMatchIn(q)) {
            answer = IDENTITY_ANSWER
            return
        }
        ask(questionText = q) {
            if (TECHNICAL_QUESTION.containsMatchIn(q)) {
                diagnosticsFor(context, findings, logPeriod, errorsOnly = false)
            } else {
                ""
            }
        }
    }

    /** Разбор последней ошибки: полный контекст лога и находок, без ручного ввода вопроса. */
    fun askAboutLastError() {
        if (asking) return
        question = "Объясни последнюю ошибку из лога простыми словами и что сделать?"
        ask(questionText = question) {
            diagnosticsFor(context, findings, logPeriod, errorsOnly = false, logChars = 2500, limit = 2500)
        }
    }

    /** Все ошибки выбранного периода одним запросом. */
    fun askAboutAllErrors() {
        if (asking) return
        val text = context.getString(R.string.assistant_question_errors)
        question = text
        ask(questionText = text) {
            diagnosticsFor(
                context, findings, logPeriod,
                errorsOnly = true, logChars = LOG_TEXT_LIMIT, limit = LOG_TEXT_LIMIT
            )
        }
    }

    /** Весь хвост лога периода целиком — когда нужна общая картина. */
    fun askAboutAllLogs() {
        if (asking) return
        val text = context.getString(R.string.assistant_question_all_logs)
        question = text
        ask(questionText = text) {
            diagnosticsFor(
                context, findings, logPeriod,
                errorsOnly = false, logChars = LOG_TEXT_LIMIT, limit = LOG_TEXT_LIMIT
            )
        }
    }

    LaunchedEffect(Unit) {
        refreshModelState()
        runCheck()
    }

    XrayBackground(modifier = modifier) {
        Scaffold(
            containerColor = Color.Transparent,
            topBar = {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent),
                    title = { GradientTitle("Помощник") },
                    navigationIcon = {
                        IconButton(onClick = onBack) {
                            Icon(Icons.Default.ArrowBack, contentDescription = "Назад")
                        }
                    }
                )
            }
        ) { padding ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                CheckCard(
                    analyzing = analyzing,
                    period = logPeriod,
                    onPeriodChange = { period ->
                        logPeriod = period
                        // Находки сразу пересчитываются за новый период.
                        runCheck()
                    },
                    onCheck = ::runCheck
                )

                findings?.forEach { finding -> FindingCard(finding) }

                OfflineAgentCard(
                    models = OfflineAgent.MODELS,
                    tab = modelTab,
                    onTabChange = { tab ->
                        modelTab = tab
                        // Чтобы кнопки скачивания не относились к модели из другой вкладки.
                        if (!downloading && !OfflineAgent.modelById(selectedModelId).inTab(tab)) {
                            OfflineAgent.MODELS.firstOrNull { it.inTab(tab) }?.let { model ->
                                selectedModelId = model.id
                                OfflineAgent.select(context, model.id)
                                refreshModelState()
                            }
                        }
                    },
                    selectedId = selectedModelId,
                    downloadedIds = downloadedIds,
                    modelBytes = modelBytes,
                    downloading = downloading,
                    downloadedBytes = downloadedBytes,
                    totalBytes = totalBytes,
                    error = downloadError,
                    onSelect = { id ->
                        if (!downloading) {
                            selectedModelId = id
                            OfflineAgent.select(context, id)
                            refreshModelState()
                        }
                    },
                    onDownload = ::startDownload,
                    onDelete = {
                        OfflineAgent.delete(context, selectedModelId)
                        refreshModelState()
                    }
                )

                ModelChatCard(
                    available = modelDownloaded,
                    question = question,
                    answer = answer,
                    asking = asking,
                    backgroundHint = backgroundHint,
                    onQuestionChange = { question = it },
                    onAsk = ::askModel,
                    onExplainLastError = ::askAboutLastError,
                    onSendAllErrors = ::askAboutAllErrors,
                    onSendAllLogs = ::askAboutAllLogs
                )
            }
        }
    }
}

/** Вопросы про саму модель: отвечаем из кода — маленькая модель врёт про себя. */
private val IDENTITY_QUESTION = Regex(
    "что ты за модель|что ты за ии|кто ты|какая ты модель|какая модель|" +
        "chto ty|kto ty|what model|who are you|what are you|which model",
    RegexOption.IGNORE_CASE
)

private const val IDENTITY_ANSWER =
    "Я локальный помощник BAR-COM: модель Qwen2.5 (GGUF) через llama.cpp, работает офлайн на этом телефоне. " +
        "Без доступа к интернету. Разбираю проблемы подключения по логу и настройкам приложения."

/** Находки правил + хвост лога: модель должна отвечать по реальным данным, а не вслепую. */
private val TECHNICAL_QUESTION = Regex(
    "vpn|подключ|туннел|прокси|пинг|узел|сервер|групп|лог|ошибк|не работ|блокир|tls|dns|трафик",
    RegexOption.IGNORE_CASE
)

private suspend fun diagnosticsFor(
    context: android.content.Context,
    findings: List<AssistantFinding>?,
    period: LogPeriod,
    errorsOnly: Boolean,
    logChars: Int = 900,
    limit: Int = 1200
): String {
    val parts = mutableListOf<String>()
    findings?.takeIf { it.isNotEmpty() }?.forEach { finding ->
        parts += "[${finding.severity}] ${finding.title}: ${finding.detail}. ${finding.hint}"
    }
    val log = RulesAssistant.logTextFor(context, period, errorsOnly, logChars)
    if (log.isNotBlank()) parts += "Лог:\n" + log
    return parts.joinToString("\n").take(limit)
}

@Composable
private fun CheckCard(
    analyzing: Boolean,
    period: LogPeriod,
    onPeriodChange: (LogPeriod) -> Unit,
    onCheck: () -> Unit
) {
    AssistantCard {
        Text(
            text = "Умная проверка",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold
        )
        Text(
            text = "Анализ журнала за выбранный период, состояния туннеля и подписок. " +
                "Работает офлайн, без модели.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = stringResource(R.string.assistant_log_period_label),
            style = MaterialTheme.typography.labelMedium
        )
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            LogPeriod.entries.forEach { option ->
                FilterChip(
                    selected = option == period,
                    onClick = { onPeriodChange(option) },
                    label = { Text(stringResource(logPeriodLabel(option))) }
                )
            }
        }
        Button(onClick = onCheck, enabled = !analyzing, modifier = Modifier.fillMaxWidth()) {
            Icon(Icons.Default.Refresh, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text(if (analyzing) "Проверяю…" else "Проверить")
        }
        if (analyzing) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        }
    }
}

private fun logPeriodLabel(period: LogPeriod): Int = when (period) {
    LogPeriod.HOUR -> R.string.log_period_hour
    LogPeriod.DAY -> R.string.log_period_day
    LogPeriod.WEEK -> R.string.log_period_week
    LogPeriod.ALL -> R.string.log_period_all
}

@Composable
private fun FindingCard(finding: AssistantFinding) {
    val accent = when (finding.severity) {
        Severity.ERROR -> MaterialTheme.colorScheme.error
        Severity.WARNING -> MaterialTheme.colorScheme.tertiary
        Severity.OK -> MaterialTheme.colorScheme.primary
    }
    AssistantCard {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(
                modifier = Modifier
                    .padding(top = 6.dp)
                    .size(10.dp)
                    .background(accent, CircleShape)
            )
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = finding.title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = finding.detail,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = finding.hint,
                    style = MaterialTheme.typography.bodySmall,
                    color = accent
                )
            }
        }
    }
}

@Composable
private fun OfflineAgentCard(
    models: List<AiModel>,
    tab: ModelTab,
    onTabChange: (ModelTab) -> Unit,
    selectedId: String,
    downloadedIds: Set<String>,
    modelBytes: Long,
    downloading: Boolean,
    downloadedBytes: Long,
    totalBytes: Long,
    error: String?,
    onSelect: (String) -> Unit,
    onDownload: () -> Unit,
    onDelete: () -> Unit
) {
    val selected = OfflineAgent.modelById(selectedId)
    AssistantCard {
        Text(
            text = "Офлайн-агент",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold
        )
        Text(
            text = "Модель работает на телефоне без сети. Выберите вариант под свой телефон.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            ModelTab.entries.forEach { option ->
                FilterChip(
                    selected = option == tab,
                    onClick = { onTabChange(option) },
                    label = { Text(stringResource(modelTabLabel(option))) }
                )
            }
        }

        models.filter { it.inTab(tab) }.forEach { model ->
            val downloaded = model.id in downloadedIds
            val isSelected = model.id == selectedId
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .clickable(enabled = !downloading) { onSelect(model.id) }
                    .padding(vertical = 6.dp, horizontal = 4.dp),
                verticalAlignment = Alignment.Top
            ) {
                RadioButton(
                    selected = isSelected,
                    onClick = { if (!downloading) onSelect(model.id) }
                )
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = model.name,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal
                        )
                        if (model.recommended) {
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = "рекомендуется",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        if (downloaded) {
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = "скачана",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.secondary
                            )
                        }
                    }
                    Text(
                        text = "${model.params} параметров · ~${model.sizeMb} МБ · от ${model.ramGb} ГБ ОЗУ",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = model.note,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = stringResource(
                            R.string.model_requirements,
                            model.ramGb,
                            model.chip,
                            model.freeMb
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = stringResource(R.string.model_risk, model.risk),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.tertiary
                    )
                }
            }
        }

        Text(
            text = modelStatusText(
                downloaded = selectedId in downloadedIds,
                modelBytes = modelBytes,
                downloading = downloading
            ),
            style = MaterialTheme.typography.titleSmall
        )

        if (downloading) {
            if (totalBytes > 0L) {
                val ratio = (downloadedBytes.toFloat() / totalBytes).coerceIn(0f, 1f)
                LinearProgressIndicator(
                    progress = { ratio },
                    modifier = Modifier.fillMaxWidth()
                )
            } else {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }
            Text(
                text = downloadProgressText(downloadedBytes, totalBytes),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = onDownload, enabled = !downloading) {
                val exists = selectedId in downloadedIds
                Text(if (exists) "Скачать заново" else "Скачать ${selected.name}")
            }
            if ((selectedId in downloadedIds || modelBytes > 0L) && !downloading) {
                OutlinedButton(onClick = onDelete) {
                    Icon(
                        Icons.Default.Delete,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text("Удалить")
                }
            }
        }

        error?.let {
            Text(
                text = "Не удалось скачать: $it",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error
            )
        }
    }
}

@Composable
private fun ModelChatCard(
    available: Boolean,
    question: String,
    answer: String?,
    asking: Boolean,
    backgroundHint: Boolean,
    onQuestionChange: (String) -> Unit,
    onAsk: () -> Unit,
    onExplainLastError: () -> Unit,
    onSendAllErrors: () -> Unit,
    onSendAllLogs: () -> Unit
) {
    AssistantCard {
        Text(
            text = "Спросить модель",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold
        )
        Text(
            text = if (available) {
                "Локальная модель (GGUF) отвечает без сети. Первый ответ — 5–20 с, дальше быстрее."
            } else {
                "Сначала скачайте модель выше."
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        OutlinedTextField(
            value = question,
            onValueChange = onQuestionChange,
            enabled = available && !asking,
            modifier = Modifier.fillMaxWidth(),
            minLines = 2,
            maxLines = 5,
            placeholder = { Text("Например: почему не работает YouTube через VPN?") }
        )
        Button(
            onClick = onAsk,
            enabled = available && !asking && question.isNotBlank(),
            modifier = Modifier.fillMaxWidth()
        ) {
            if (asking) {
                CircularProgressIndicator(
                    modifier = Modifier.size(18.dp),
                    strokeWidth = 2.dp,
                    color = MaterialTheme.colorScheme.onPrimary
                )
                Spacer(Modifier.width(8.dp))
                Text("Думаю…")
            } else {
                Text("Спросить")
            }
        }
        if (asking && backgroundHint) {
            Text(
                text = stringResource(R.string.assistant_background_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.secondary
            )
        }
        OutlinedButton(
            onClick = onExplainLastError,
            enabled = available && !asking,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(stringResource(R.string.assistant_explain_last_error))
        }
        OutlinedButton(
            onClick = onSendAllErrors,
            enabled = available && !asking,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(stringResource(R.string.assistant_send_errors))
        }
        OutlinedButton(
            onClick = onSendAllLogs,
            enabled = available && !asking,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(stringResource(R.string.assistant_send_all_logs))
        }
        answer?.let {
            Text(
                text = it,
                style = MaterialTheme.typography.bodyMedium
            )
        }
    }
}

@Composable
private fun AssistantCard(content: @Composable ColumnScope.() -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.9f)
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            content = content
        )
    }
}

private fun modelStatusText(downloaded: Boolean, modelBytes: Long, downloading: Boolean): String = when {
    downloading -> "Скачивание модели…"
    downloaded -> "Модель скачана · ${formatMb(modelBytes)}"
    modelBytes > 0L -> "Файл неполный (${formatMb(modelBytes)}) — скачайте заново"
    else -> "Модель не скачана"
}

private fun downloadProgressText(downloaded: Long, total: Long): String {
    if (total <= 0L) return "Скачано ${formatMb(downloaded)}"
    val percent = (downloaded * 100 / total).coerceIn(0L, 100L)
    return "$percent% · ${formatMb(downloaded)} из ${formatMb(total)}"
}

private fun formatMb(bytes: Long): String =
    String.format(Locale.getDefault(), "%.1f МБ", bytes.toDouble() / (1024.0 * 1024.0))

/** Вкладки моделей: рекомендованные — курируемая подборка из лёгких и тяжёлых. */
private enum class ModelTab { RECOMMENDED, LIGHT, HEAVY }

private fun AiModel.inTab(tab: ModelTab): Boolean = when (tab) {
    ModelTab.RECOMMENDED -> recommended
    ModelTab.LIGHT -> tier == ModelTier.LIGHT
    ModelTab.HEAVY -> tier == ModelTier.HEAVY
}

private fun modelTabLabel(tab: ModelTab): Int = when (tab) {
    ModelTab.RECOMMENDED -> R.string.model_tab_recommended
    ModelTab.LIGHT -> R.string.model_tab_light
    ModelTab.HEAVY -> R.string.model_tab_heavy
}

/** Через сколько честно сказать, что модель считает в фоне. */
private const val BACKGROUND_HINT_MS = 3_000L

/** Сколько символов лога отдаём модели: промпт всё равно обрежется в LlamaRunner. */
private const val LOG_TEXT_LIMIT = 4_000




