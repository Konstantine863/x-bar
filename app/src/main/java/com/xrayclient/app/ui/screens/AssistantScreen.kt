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
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.material3.AlertDialog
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
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.collectAsState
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.xrayclient.app.R
import com.xrayclient.app.core.AssistantDiagnostics
import com.xrayclient.app.core.AssistantFinding
import com.xrayclient.app.core.AssistantTaskManager
import com.xrayclient.app.core.LogPeriod
import com.xrayclient.app.core.ModelTier
import com.xrayclient.app.core.AiModel
import com.xrayclient.app.core.OfflineAgent
import com.xrayclient.app.core.RulesAssistant
import com.xrayclient.app.core.Severity
import com.xrayclient.app.data.DataStoreManager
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
    val dataStoreManager = remember { DataStoreManager(context.applicationContext) }

    var findings by remember { mutableStateOf<List<AssistantFinding>?>(null) }
    var analyzing by remember { mutableStateOf(false) }

    var selectedModelId by remember { mutableStateOf(OfflineAgent.selectedId(context)) }
    var models by remember { mutableStateOf(OfflineAgent.allModels(context)) }
    var downloadedIds by remember { mutableStateOf(OfflineAgent.downloadedIds(context)) }
    var modelDownloaded by remember { mutableStateOf(OfflineAgent.isDownloaded(context)) }
    var modelBytes by remember { mutableLongStateOf(0L) }
    var downloading by remember { mutableStateOf(false) }
    var downloadedBytes by remember { mutableLongStateOf(0L) }
    var totalBytes by remember { mutableLongStateOf(0L) }
    var downloadError by remember { mutableStateOf<String?>(null) }

    var question by remember { mutableStateOf("") }
    // Состояние помощника живёт в AssistantTaskManager (scope приложения): ответ
    // восстанавливается при пересоздании экрана и при возврате из фона.
    val task by AssistantTaskManager.state.collectAsState()
    var localAnswer by remember { mutableStateOf<String?>(null) }
    val asking = task.status == AssistantTaskManager.Status.RUNNING
    val answer = localAnswer ?: when (task.status) {
        AssistantTaskManager.Status.SUCCESS -> task.answer
        AssistantTaskManager.Status.ERROR ->
            task.error?.let { context.getString(R.string.assistant_answer_error, it) }
        else -> null
    }
    /** Сколько ждём, прежде чем честно сказать «считаю в фоне». */
    var backgroundHint by remember { mutableStateOf(false) }
    var logPeriod by remember { mutableStateOf(LogPeriod.WEEK) }
    var showAddModelDialog by remember { mutableStateOf(false) }
    var modelTab by remember {
        mutableStateOf(
            if (OfflineAgent.downloadedIds(context).isNotEmpty()) ModelTab.DOWNLOADED
            else ModelTab.RECOMMENDED
        )
    }
    // Панель сырых строк процесса модели — только при включённом переключателе в режиме
    // разработчика (FR-014); по умолчанию выключена, обычному пользователю не видна.
    var showProcessLog by remember { mutableStateOf(false) }

    fun refreshModelState() {
        OfflineAgent.migrateLegacyModel(context)
        models = OfflineAgent.allModels(context)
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

    // Через BACKGROUND_HINT_MS честно говорим, что модель считает в фоне.
    LaunchedEffect(asking) {
        backgroundHint = false
        if (asking) {
            delay(BACKGROUND_HINT_MS)
            backgroundHint = true
        }
    }

    /**
     * Общий запуск локальной модели: запрос уходит через AssistantTaskManager.askAsync —
     * вычисление диагностики и запуск выполняются в application-scoped корутине менеджера,
     * поэтому уход с экрана или Back во время чтения логов не теряет запрос. Генерация
     * продолжается в foreground-сервисе — переживает уход в фон и пересоздание экрана.
     * Повторная отправка блокируется (в экране и single-flight'ом менеджера).
     */
    fun ask(questionText: String, maxTokens: Int = 192, diagnostics: suspend () -> String) {
        if (asking) return
        localAnswer = null
        AssistantTaskManager.askAsync(
            context = context,
            question = questionText,
            maxTokens = maxTokens,
            diagnostics = diagnostics
        )
    }

    fun askModel() {
        val q = question.trim()
        if (asking || q.isEmpty()) return
        if (IDENTITY_QUESTION.containsMatchIn(q)) {
            localAnswer = IDENTITY_ANSWER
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
            diagnosticsFor(context, findings, logPeriod, errorsOnly = false, budgetChars = 2500)
        }
    }

    /** Все ошибки выбранного периода одним запросом. */
    fun askAboutAllErrors() {
        if (asking) return
        val text = context.getString(R.string.assistant_question_errors)
        question = text
        // FR-007: анализ логов не должен обрезаться лимитом 192 токена — явный бюджет генерации.
        ask(questionText = text, maxTokens = ANALYSIS_MAX_TOKENS) {
            diagnosticsFor(
                context, findings, logPeriod,
                errorsOnly = true, budgetChars = ANALYSIS_DIAGNOSTICS_BUDGET
            )
        }
    }

    /** Весь хвост лога периода целиком — когда нужна общая картина. */
    fun askAboutAllLogs() {
        if (asking) return
        val text = context.getString(R.string.assistant_question_all_logs)
        question = text
        ask(questionText = text, maxTokens = ANALYSIS_MAX_TOKENS) {
            diagnosticsFor(
                context, findings, logPeriod,
                errorsOnly = false, budgetChars = ANALYSIS_DIAGNOSTICS_BUDGET
            )
        }
    }

    LaunchedEffect(Unit) {
        refreshModelState()
        runCheck()
        showProcessLog = dataStoreManager.loadDevShowModelProcess()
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
                    models = models,
                    tab = modelTab,
                    onTabChange = { tab ->
                        modelTab = tab
                        if (!downloading) {
                            val visible = modelsForTab(models, tab, downloadedIds)
                            if (visible.none { it.id == selectedModelId }) {
                                visible.firstOrNull()?.let { model ->
                                    selectedModelId = model.id
                                    OfflineAgent.select(context, model.id)
                                    refreshModelState()
                                }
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
                    onAddModel = { showAddModelDialog = true },
                    onDelete = {
                        OfflineAgent.delete(context, selectedModelId)
                        refreshModelState()
                    }
                )

                if (showAddModelDialog) {
                    AddCustomModelDialog(
                        onDismiss = { showAddModelDialog = false },
                        onSave = { name, url, apiKey ->
                            OfflineAgent.addCustomModel(context, name, url, apiKey).fold(
                                onSuccess = { model ->
                                    showAddModelDialog = false
                                    selectedModelId = model.id
                                    OfflineAgent.select(context, model.id)
                                    refreshModelState()
                                    null
                                },
                                onFailure = { e ->
                                    e.message ?: "Не удалось добавить модель"
                                }
                            )
                        }
                    )
                }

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

                // Панель процесса: только разработчику с включённым переключателем и только
                // когда есть строки процесса — пустой блок экран не занимает (FR-016).
                if (showProcessLog && task.processLog.isNotEmpty()) {
                    ProcessLogCard(lines = task.processLog)
                }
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
    "vpn|подключ|туннел|прокси|пинг|узел|сервер|групп|лог|ошибк|не работ|блокир|tls|dns|трафик|amnezia|амнез|wireguard|\\bwg\\b",
    RegexOption.IGNORE_CASE
)

private suspend fun diagnosticsFor(
    context: android.content.Context,
    findings: List<AssistantFinding>?,
    period: LogPeriod,
    errorsOnly: Boolean,
    budgetChars: Int = ASK_DIAGNOSTICS_BUDGET
): String {
    // Лог уже берётся с конца лога (takeLast в RulesAssistant.logTextFor);
    // AssistantDiagnostics сохраняет находки и добавляет явный маркер усечения.
    val log = RulesAssistant.logTextFor(context, period, errorsOnly, budgetChars)
    return AssistantDiagnostics.build(findings, log, budgetChars)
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
    onAddModel: () -> Unit,
    onDelete: () -> Unit
) {
    val context = LocalContext.current
    val selected = OfflineAgent.modelById(context, selectedId)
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

        val visibleModels = modelsForTab(models, tab, downloadedIds)
        if (visibleModels.isEmpty() && tab == ModelTab.DOWNLOADED) {
            Text(
                text = stringResource(R.string.model_tab_downloaded_empty),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        visibleModels.forEach { model ->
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
                    if (model.custom) {
                        Text(
                            text = model.note,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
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
        }

        OutlinedButton(onClick = onAddModel, enabled = !downloading, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.model_add_manual))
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
            if ((selectedId in downloadedIds || modelBytes > 0L || selected.custom) && !downloading) {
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

/**
 * Сырые строки процесса llama.cpp — диагностическая панель режима разработчика (FR-016).
 * Ограниченный буфер последних строк, прокручивается с автоскроллом к хвосту; итоговый
 * ответ модели не обрезаем и не меняем.
 */
@Composable
private fun ProcessLogCard(lines: List<String>) {
    val scrollState = rememberScrollState()
    // Появились новые строки — прокручиваем панель к последним (scrollTo ограничивает максимумом).
    LaunchedEffect(lines) { scrollState.scrollTo(Int.MAX_VALUE) }
    AssistantCard {
        Text(
            text = stringResource(R.string.assistant_process_title),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold
        )
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 240.dp)
                .verticalScroll(scrollState)
        ) {
            Text(
                text = lines.joinToString("\n"),
                style = MaterialTheme.typography.bodySmall,
                fontFamily = FontFamily.Monospace,
                color = MaterialTheme.colorScheme.onSurfaceVariant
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

internal enum class ModelTab { RECOMMENDED, LIGHT, HEAVY, DOWNLOADED }

private fun AiModel.inTab(tab: ModelTab): Boolean = when (tab) {
    ModelTab.RECOMMENDED -> recommended
    ModelTab.LIGHT -> tier == ModelTier.LIGHT
    ModelTab.HEAVY -> tier == ModelTier.HEAVY
    ModelTab.DOWNLOADED -> false
}

internal fun modelsForTab(
    models: List<AiModel>,
    tab: ModelTab,
    downloadedIds: Set<String>
): List<AiModel> =
    if (tab == ModelTab.DOWNLOADED) models.filter { it.id in downloadedIds }
    else models.filter { it.inTab(tab) }

private fun modelTabLabel(tab: ModelTab): Int = when (tab) {
    ModelTab.RECOMMENDED -> R.string.model_tab_recommended
    ModelTab.LIGHT -> R.string.model_tab_light
    ModelTab.HEAVY -> R.string.model_tab_heavy
    ModelTab.DOWNLOADED -> R.string.model_tab_downloaded
}

@Composable
private fun AddCustomModelDialog(
    onDismiss: () -> Unit,
    onSave: (name: String, url: String, apiKey: String) -> String?
) {
    var name by remember { mutableStateOf("") }
    var url by remember { mutableStateOf("") }
    var apiKey by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.model_add_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it; error = null },
                    label = { Text(stringResource(R.string.model_name_hint)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = url,
                    onValueChange = { url = it; error = null },
                    label = { Text(stringResource(R.string.model_url_hint)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = apiKey,
                    onValueChange = { apiKey = it },
                    label = { Text(stringResource(R.string.model_api_hint)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                error?.let {
                    Text(
                        text = it,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val err = onSave(name, url, apiKey)
                if (err != null) error = err
            }) {
                Text(stringResource(R.string.model_add_save))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Отмена") }
        }
    )
}

/** Через сколько честно сказать, что модель считает в фоне. */
private const val BACKGROUND_HINT_MS = 3_000L

/** Бюджет диагностики для обычного вопроса (симв.): находки + свежий хвост лога. */
private const val ASK_DIAGNOSTICS_BUDGET = 1_200

/** Бюджет диагностики «все ошибки»/«все логи»: промпт + ответ помещаются в контекст модели. */
private const val ANALYSIS_DIAGNOSTICS_BUDGET = 6_000

/** Лимит генерации для анализа логов: дефолтные 192 токена не обрезают ответ (FR-007). */
private const val ANALYSIS_MAX_TOKENS = 768
