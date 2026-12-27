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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.NetworkCheck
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
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.xrayclient.app.R
import com.xrayclient.app.core.AssistantDiagnostics
import com.xrayclient.app.core.AssistantFinding
import com.xrayclient.app.core.AssistantTaskManager
import com.xrayclient.app.core.AnswerLevel
import com.xrayclient.app.core.AssistantResponseProfile
import com.xrayclient.app.core.LogPeriod
import com.xrayclient.app.core.ModelTier
import com.xrayclient.app.core.AiModel
import com.xrayclient.app.core.OfflineAgent
import com.xrayclient.app.core.RemoteModelMetadata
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
    var checkingModelId by remember { mutableStateOf<String?>(null) }
    var modelCheck by remember { mutableStateOf<ModelCheckUi?>(null) }
    var answerLevel by remember { mutableStateOf(AnswerLevel.SIMPLE) }
    var editingModelId by remember { mutableStateOf<String?>(null) }
    var loadingDefaultsFor by remember { mutableStateOf<String?>(null) }
    var metadataNotice by remember { mutableStateOf<ModelMetadataUi?>(null) }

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
        mutableStateOf(visibleModelTabs(models, downloadedIds).first())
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
        modelCheck = null
    }

    fun selectFirstInTabIfSelectedHidden() {
        if (downloading || checkingModelId != null) return
        val visible = modelsForTab(models, modelTab, downloadedIds)
        if (visible.none { it.id == selectedModelId }) {
            visible.firstOrNull()?.let { model ->
                selectedModelId = model.id
                OfflineAgent.select(context, model.id)
                refreshModelState()
            }
        }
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
        if (downloading || checkingModelId != null) return
        val selected = models.firstOrNull { it.id == selectedModelId }
        if (selected?.custom == true && selected.remoteModel.isNotBlank()) return
        downloading = true
        downloadError = null
        modelCheck = null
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

    fun checkModel(targetId: String) {
        if (downloading || checkingModelId != null) return
        val model = models.firstOrNull { it.id == targetId }?.takeIf { it.custom } ?: return
        checkingModelId = model.id
        modelCheck = null
        scope.launch {
            try {
                val result = OfflineAgent.checkAvailability(model)
                modelCheck = result.fold(
                    onSuccess = { ms -> ModelCheckUi(model.id, true, modelAvailabilityMessage(ms)) },
                    onFailure = { e -> ModelCheckUi(model.id, false, "Модель недоступна: ${modelCheckError(e)}") }
                )
            } finally {
                if (checkingModelId == model.id) checkingModelId = null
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
    val selectedModel = models.firstOrNull { it.id == selectedModelId }
    val selectedApiModel = selectedModel?.takeIf { it.custom && it.remoteModel.isNotBlank() }

    // Для ручной API-модели без сохранённого контекста один раз запрашиваем /models и /props.
    // Автозагрузка дополняет только пустые поля; ручные значения не перезаписываются.
    LaunchedEffect(selectedApiModel?.id, selectedApiModel?.contextTokens) {
        val api = selectedApiModel ?: return@LaunchedEffect
        if (api.contextTokens != null) return@LaunchedEffect
        loadingDefaultsFor = api.id
        metadataNotice = null
        try {
            RemoteModelMetadata.fetch(api).fold(
                onSuccess = { defaults ->
                    OfflineAgent.savePublishedLimits(context, api.id, defaults).fold(
                        onSuccess = { updated ->
                            refreshModelState()
                            val loaded = buildList {
                                if (updated.contextTokens != api.contextTokens) {
                                    updated.contextTokens?.let { add("контекст ${formatTokenCount(it)}") }
                                }
                                if (updated.maxTokens != api.maxTokens) {
                                    updated.maxTokens?.let { add("лимит ответа ${formatTokenCount(it)}") }
                                }
                            }
                            metadataNotice = if (loaded.isNotEmpty()) {
                                ModelMetadataUi(
                                    modelId = api.id,
                                    message = "Параметры API получены с сервера: ${loaded.joinToString(", ")}." +
                                        if (updated.maxTokens == null && defaults.maxTokens == null) {
                                            " Лимит ответа сервер не опубликовал — его можно задать вручную кнопкой с карандашом рядом с моделью."
                                        } else "",
                                    warning = false
                                )
                            } else {
                                ModelMetadataUi(
                                    api.id,
                                    "Сервер не сообщил подходящих значений параметров — задайте их вручную кнопкой с карандашом рядом с моделью.",
                                    warning = true
                                )
                            }
                        },
                        onFailure = { t ->
                            metadataNotice = ModelMetadataUi(
                                api.id,
                                "Не удалось сохранить параметры API: ${modelCheckError(t)}. Их можно задать вручную кнопкой с карандашом рядом с моделью.",
                                warning = true
                            )
                        }
                    )
                },
                onFailure = { t ->
                    metadataNotice = ModelMetadataUi(
                        api.id,
                    "Не удалось загрузить параметры API: ${modelCheckError(t)}. Их можно задать вручную кнопкой с карандашом рядом с моделью.",
                        warning = true
                    )
                }
            )
        } finally {
            if (loadingDefaultsFor == api.id) loadingDefaultsFor = null
        }
    }

    /** Бюджет лога зависит от профиля и лимитов выбранной модели, а не только от размера экрана. */
    fun diagnosticsBudget(baseBudget: Int, longAnswer: Boolean): Int {
        val output = AssistantResponseProfile.generationLimit(
            answerLevel, longAnswer,
            configuredMaxTokens = selectedApiModel?.maxTokens,
            contextTokens = selectedApiModel?.contextTokens
        )
        return AssistantResponseProfile.diagnosticsBudgetChars(baseBudget, selectedApiModel?.contextTokens, output)
    }

    fun ask(questionText: String, longAnswer: Boolean = false, diagnostics: suspend () -> String) {
        if (asking) return
        localAnswer = null
        AssistantTaskManager.askAsync(
            context = context,
            question = questionText,
            answerLevel = answerLevel,
            longAnswer = longAnswer,
            diagnostics = diagnostics
        )
    }

    fun askModel() {
        val q = question.trim()
        if (asking || q.isEmpty()) return
        val technical = shouldAttachConnectionDiagnostics(q)
        val budget = diagnosticsBudget(ASK_DIAGNOSTICS_BUDGET, longAnswer = false)
        ask(questionText = q) {
            if (technical) {
                diagnosticsFor(context, findings, logPeriod, errorsOnly = false, budgetChars = budget)
            } else {
                ""
            }
        }
    }

    /** Разбор последней ошибки: полный контекст лога и находок, без ручного ввода вопроса. */
    fun askAboutLastError() {
        if (asking) return
        question = "Объясни последнюю ошибку из лога простыми словами и что сделать?"
        val budget = diagnosticsBudget(LAST_ERROR_DIAGNOSTICS_BUDGET, longAnswer = false)
        ask(questionText = question) {
            diagnosticsFor(context, findings, logPeriod, errorsOnly = false, budgetChars = budget)
        }
    }

    /** Все ошибки выбранного периода одним запросом. */
    fun askAboutAllErrors() {
        if (asking) return
        val text = context.getString(R.string.assistant_question_errors)
        question = text
        val budget = diagnosticsBudget(ANALYSIS_DIAGNOSTICS_BUDGET, longAnswer = true)
        ask(questionText = text, longAnswer = true) {
            diagnosticsFor(
                context, findings, logPeriod,
                errorsOnly = true, budgetChars = budget
            )
        }
    }

    /** Весь хвост лога периода целиком — когда нужна общая картина. */
    fun askAboutAllLogs() {
        if (asking) return
        val text = context.getString(R.string.assistant_question_all_logs)
        question = text
        val budget = diagnosticsBudget(ANALYSIS_DIAGNOSTICS_BUDGET, longAnswer = true)
        ask(questionText = text, longAnswer = true) {
            diagnosticsFor(
                context, findings, logPeriod,
                errorsOnly = false, budgetChars = budget
            )
        }
    }

    LaunchedEffect(Unit) {
        refreshModelState()
        runCheck()
        showProcessLog = dataStoreManager.loadDevShowModelProcess()
        answerLevel = dataStoreManager.loadAssistantAnswerLevel()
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
                        selectFirstInTabIfSelectedHidden()
                    },
                    selectedId = selectedModelId,
                    downloadedIds = downloadedIds,
                    modelBytes = modelBytes,
                    downloading = downloading,
                    checkingId = checkingModelId,
                    checkResult = modelCheck,
                    loadingDefaults = loadingDefaultsFor == selectedModelId,
                    metadataNotice = metadataNotice?.takeIf { it.modelId == selectedModelId },
                    downloadedBytes = downloadedBytes,
                    totalBytes = totalBytes,
                    error = downloadError,
                    onSelect = { id ->
                        if (!downloading && checkingModelId == null) {
                            selectedModelId = id
                            OfflineAgent.select(context, id)
                            refreshModelState()
                        }
                    },
                    onDownload = ::startDownload,
                    onCheck = { id -> checkModel(id) },
                    onAddModel = { showAddModelDialog = true },
                    onEditModel = { id ->
                        if (id == selectedModelId) metadataNotice = null
                        editingModelId = id
                    },
                    onDelete = {
                        OfflineAgent.delete(context, selectedModelId)
                        refreshModelState()
                        val tabs = visibleModelTabs(models, downloadedIds)
                        if (modelTab !in tabs) modelTab = tabs.first()
                        selectFirstInTabIfSelectedHidden()
                    }
                )

                if (showAddModelDialog) {
                    AddCustomModelDialog(
                        onDismiss = { showAddModelDialog = false },
                        onSave = { name, url, apiKey, remoteModel ->
                            OfflineAgent.addCustomModel(context, name, url, apiKey, remoteModel).fold(
                                onSuccess = { model ->
                                    showAddModelDialog = false
                                    selectedModelId = model.id
                                    OfflineAgent.select(context, model.id)
                                    refreshModelState()
                                    modelTab = ModelTab.CUSTOM
                                    null
                                },
                                onFailure = { e ->
                                    e.message ?: "Не удалось добавить модель"
                                }
                            )
                        }
                    )
                }

                val editingManualModel = models.firstOrNull { it.id == editingModelId }?.takeIf { it.custom }
                if (editingManualModel != null) {
                    EditCustomModelDialog(
                        model = editingManualModel,
                        onDismiss = { editingModelId = null },
                        onSave = { name, url, apiKey, remoteModel, contextTokens, maxTokens ->
                            OfflineAgent.updateCustomModel(
                                context, editingManualModel.id, name, url, apiKey, remoteModel,
                                contextTokens, maxTokens
                            ).fold(
                                onSuccess = {
                                    editingModelId = null
                                    refreshModelState()
                                    null
                                },
                                onFailure = { it.message ?: "Не удалось сохранить модель" }
                            )
                        }
                    )
                }

                val remoteModel = selectedApiModel?.remoteModel.orEmpty()
                ModelChatCard(
                    available = modelDownloaded || remoteModel.isNotBlank(),
                    remote = remoteModel.isNotBlank(),
                    question = question,
                    answer = answer,
                    asking = asking,
                    backgroundHint = backgroundHint,
                    answerLevel = answerLevel,
                    onAnswerLevelChange = { level ->
                        answerLevel = level
                        scope.launch { dataStoreManager.saveAssistantAnswerLevel(level) }
                    },
                    remoteMaxTokens = selectedApiModel?.maxTokens,
                    remoteContextTokens = selectedApiModel?.contextTokens,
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

/** Логи X-BAR подмешиваем к свободному вопросу только при явной связи с VPN или приложением. */
private val TECHNICAL_QUESTION = Regex(
    "vpn|x[- ]?bar|туннел|прокси|\\bproxy\\b|amnezia|амнез|wireguard|\\bwg\\b|vless|vmess|trojan|shadowsocks|hysteria|xray|sing-box|split.?tunnel|socks|подписк|маршрутиз|tun-режим|\\btun\\b|\\bdns\\b|\\btls\\b",
    RegexOption.IGNORE_CASE
)

internal fun shouldAttachConnectionDiagnostics(question: String): Boolean =
    TECHNICAL_QUESTION.containsMatchIn(question)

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

private data class ModelCheckUi(val modelId: String, val available: Boolean, val message: String)

internal fun modelAvailabilityMessage(elapsedMs: Long): String = "Модель доступна · пинг $elapsedMs\u00A0мс"
private data class ModelMetadataUi(val modelId: String, val message: String, val warning: Boolean)

@Composable
private fun OfflineAgentCard(
    models: List<AiModel>,
    tab: ModelTab,
    onTabChange: (ModelTab) -> Unit,
    selectedId: String,
    downloadedIds: Set<String>,
    modelBytes: Long,
    downloading: Boolean,
    checkingId: String?,
    checkResult: ModelCheckUi?,
    loadingDefaults: Boolean,
    metadataNotice: ModelMetadataUi?,
    downloadedBytes: Long,
    totalBytes: Long,
    error: String?,
    onSelect: (String) -> Unit,
    onDownload: () -> Unit,
    onCheck: (String) -> Unit,
    onAddModel: () -> Unit,
    onEditModel: (String) -> Unit,
    onDelete: () -> Unit
) {
    val context = LocalContext.current
    val selected = OfflineAgent.modelById(context, selectedId)
    val remote = selected.custom && selected.remoteModel.isNotBlank()
    val busy = downloading || checkingId != null
    AssistantCard {
        Text(
            text = "Офлайн-агент",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold
        )
        Text(
            text = if (remote) {
                "Своя модель отвечает через API — скачивать её на телефон не нужно."
            } else {
                "Модель работает на телефоне без сети. Выберите вариант под свой телефон."
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            visibleModelTabs(models, downloadedIds).forEach { option ->
                FilterChip(
                    selected = option == tab,
                    onClick = { onTabChange(option) },
                    enabled = !busy,
                    label = { Text(stringResource(modelTabLabel(option))) }
                )
            }
        }

        val visibleModels = modelsForTab(models, tab, downloadedIds)
        visibleModels.forEach { model ->
            val downloaded = model.id in downloadedIds
            val isSelected = model.id == selectedId
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .clickable(enabled = !busy) { onSelect(model.id) }
                    .padding(vertical = 6.dp, horizontal = 4.dp),
                verticalAlignment = Alignment.Top
            ) {
                RadioButton(
                    selected = isSelected,
                    onClick = { if (!busy) onSelect(model.id) }
                )
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Row(modifier = Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = model.name,
                                modifier = Modifier.weight(1f, fill = false),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal
                            )
                            if (model.recommended && !model.custom) {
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
                            if (model.custom && model.remoteModel.isNotBlank()) {
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = "через API",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.secondary
                                )
                            }
                        }
                        if (model.custom) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                IconButton(onClick = { onEditModel(model.id) }, enabled = !busy) {
                                    Icon(
                                        imageVector = Icons.Default.Edit,
                                        contentDescription = "Редактировать модель ${model.name}",
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                                IconButton(onClick = { onCheck(model.id) }, enabled = !busy) {
                                    if (checkingId == model.id) {
                                        CircularProgressIndicator(
                                            modifier = Modifier
                                                .size(18.dp)
                                                .semantics { contentDescription = "Проверяем связь с моделью ${model.name}" },
                                            strokeWidth = 2.dp
                                        )
                                    } else {
                                        Icon(
                                            imageVector = Icons.Default.NetworkCheck,
                                            contentDescription = "Проверить связь с моделью ${model.name}",
                                            modifier = Modifier.size(20.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                    if (model.custom) {
                        Text(
                            text = model.note,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        checkResult?.takeIf { it.modelId == model.id }?.let { result ->
                            val successColor = if (MaterialTheme.colorScheme.background.luminance() < 0.5f) {
                                Color(0xFF66BB6A)
                            } else {
                                Color(0xFF2E7D32)
                            }
                            Text(
                                text = result.message,
                                style = MaterialTheme.typography.bodySmall,
                                color = if (result.available) successColor else MaterialTheme.colorScheme.error
                            )
                        }
                        if (isSelected && loadingDefaults) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = "Получаем параметры API с сервера…",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        if (isSelected) metadataNotice?.let { notice ->
                            Text(
                                text = notice.message,
                                style = MaterialTheme.typography.bodySmall,
                                color = if (notice.warning) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.secondary
                            )
                        }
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

        OutlinedButton(onClick = onAddModel, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.model_add_manual))
        }

        Text(
            text = modelStatusText(
                downloaded = selectedId in downloadedIds,
                modelBytes = modelBytes,
                downloading = downloading,
                remoteModel = if (remote) selected.remoteModel else ""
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
            if (!remote) {
                Button(onClick = onDownload, enabled = !busy) {
                    val exists = selectedId in downloadedIds
                    Text(if (exists) "Скачать заново" else "Скачать ${selected.name}")
                }
            }
            if ((selectedId in downloadedIds || modelBytes > 0L || selected.custom) && !busy) {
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
    remote: Boolean,
    question: String,
    answer: String?,
    asking: Boolean,
    backgroundHint: Boolean,
    answerLevel: AnswerLevel,
    onAnswerLevelChange: (AnswerLevel) -> Unit,
    remoteMaxTokens: Int?,
    remoteContextTokens: Int?,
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
            text = if (remote) {
                "Личный помощник через API: задайте любой вопрос по любой теме или поручите разбор ошибок и логов X-BAR."
            } else if (available) {
                "Личный помощник отвечает без сети на любые вопросы. Первый ответ — 5–20 с, дальше быстрее."
            } else {
                "Сначала скачайте модель выше."
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = "Формат ответа",
            style = MaterialTheme.typography.labelMedium
        )
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            AnswerLevel.entries.forEach { level ->
                FilterChip(
                    selected = level == answerLevel,
                    onClick = { onAnswerLevelChange(level) },
                    enabled = !asking,
                    label = {
                        Text(if (level == AnswerLevel.SIMPLE) "Простой ответ" else "Экспертный ответ")
                    }
                )
            }
        }
        Text(
            text = if (answerLevel == AnswerLevel.SIMPLE) {
                "Простыми словами: короче и без лишних терминов."
            } else {
                "Подробно и технически: причины, детали и конкретные проверки."
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = modelLimitSummary(answerLevel, remoteMaxTokens, remoteContextTokens),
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
            placeholder = { Text("Задайте любой вопрос, например: «Почему небо голубое?»") }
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

private fun formatTokenCount(value: Int): String {
    val mod100 = value % 100
    val mod10 = value % 10
    val word = when {
        mod100 in 11..14 -> "токенов"
        mod10 == 1 -> "токен"
        mod10 in 2..4 -> "токена"
        else -> "токенов"
    }
    return "$value $word"
}

private fun modelLimitSummary(level: AnswerLevel, configuredMax: Int?, configuredContext: Int?): String {
    val context = configuredContext ?: AssistantResponseProfile.DEFAULT_CONTEXT_TOKENS
    val output = AssistantResponseProfile.generationLimit(level, false, configuredMax, configuredContext)
    val contextOrigin = if (configuredContext != null) "из настроек модели" else "значение X-BAR по умолчанию"
    val outputOrigin = if (configuredMax != null) "из настроек модели" else {
        "профиль «${if (level == AnswerLevel.SIMPLE) "Простой" else "Экспертный"}»"
    }
    val longHint = if (configuredMax == null) {
        "; для анализа всех ошибок или журнала профиль выделяет больше"
    } else {
        "; лимит модели действует и для анализа логов"
    }
    return "Контекст: ${formatTokenCount(context)} ($contextOrigin).\n" +
        "Лимит ответа: до ${formatTokenCount(output)} ($outputOrigin$longHint)."
}

/** Одна форма для названия, подключения и лимитов ручной модели; ключ не показывается открытым текстом. */
@Composable
private fun EditCustomModelDialog(
    model: AiModel,
    onDismiss: () -> Unit,
    onSave: (name: String, url: String, apiKey: String, remoteModel: String, contextTokens: Int?, maxTokens: Int?) -> String?
) {
    val scope = rememberCoroutineScope()
    var name by remember(model.id) { mutableStateOf(model.name) }
    var url by remember(model.id) { mutableStateOf(model.url) }
    var remoteModel by remember(model.id) { mutableStateOf(model.remoteModel) }
    var apiKey by remember(model.id) { mutableStateOf(model.apiKey) }
    var contextText by remember(model.id) { mutableStateOf(model.contextTokens?.toString().orEmpty()) }
    var maxText by remember(model.id) { mutableStateOf(model.maxTokens?.toString().orEmpty()) }
    var fetching by remember { mutableStateOf(false) }
    var fetchedMessage by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    val scrollState = rememberScrollState()
    val isApi = remoteModel.isNotBlank()

    // Результат запроса и ошибка находятся внизу формы: показываем их, не заставляя искать прокруткой.
    LaunchedEffect(fetchedMessage, error) {
        if (fetchedMessage != null || error != null) {
            withFrameNanos { }
            scrollState.animateScrollTo(scrollState.maxValue)
        }
    }

    fun fetchDefaults() {
        if (fetching) return
        if (remoteModel.isBlank()) {
            error = "Укажите ID модели на сервере"
            return
        }
        fetching = true
        fetchedMessage = null
        error = null
        val draft = model.copy(
            name = name.trim(), url = url.trim(), apiKey = apiKey.trim(), remoteModel = remoteModel.trim()
        )
        scope.launch {
            try {
                RemoteModelMetadata.fetch(draft).fold(
                    onSuccess = { defaults ->
                        defaults.contextTokens?.let { contextText = it.toString() }
                        defaults.maxTokens?.let { maxText = it.toString() }
                        val known = buildList {
                            defaults.contextTokens?.let { add("контекст ${formatTokenCount(it)}") }
                            defaults.maxTokens?.let { add("лимит ответа ${formatTokenCount(it)}") }
                        }
                        fetchedMessage = "Получено с сервера: ${known.joinToString(", ")}." +
                            if (defaults.maxTokens == null) " Лимит ответа не опубликован — оставьте пустым для профиля X-BAR или задайте вручную." else ""
                    },
                    onFailure = { t -> error = "Не удалось получить значения: ${modelCheckError(t)}" }
                )
            } finally {
                fetching = false
            }
        }
    }

    fun submit() {
        val contextValue = if (!isApi || contextText.isBlank()) null else contextText.trim().toIntOrNull()
        val maxValue = if (!isApi || maxText.isBlank()) null else maxText.trim().toIntOrNull()
        if (isApi && ((contextText.isNotBlank() && contextValue == null) || (maxText.isNotBlank() && maxValue == null))) {
            error = "Введите целое число или оставьте поле пустым"
            return
        }
        val saveError = onSave(name, url, apiKey, remoteModel, contextValue, maxValue)
        if (saveError != null) error = saveError
    }

    AlertDialog(
        onDismissRequest = { if (!fetching) onDismiss() },
        title = { Text(if (isApi) "Редактировать API-модель" else "Редактировать модель") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(scrollState),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    "Меняются только параметры этой ручной модели. URL и ключ используются также для проверки связи и загрузки контекста.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it; error = null },
                    label = { Text(stringResource(R.string.model_name_hint)) },
                    singleLine = true,
                    enabled = !fetching,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = url,
                    onValueChange = { url = it; error = null; fetchedMessage = null },
                    label = { Text(stringResource(R.string.model_url_hint)) },
                    singleLine = true,
                    enabled = !fetching,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = remoteModel,
                    onValueChange = { remoteModel = it; error = null; fetchedMessage = null },
                    label = { Text(stringResource(R.string.model_remote_hint)) },
                    singleLine = true,
                    enabled = !fetching,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = apiKey,
                    onValueChange = { apiKey = it; error = null; fetchedMessage = null },
                    label = { Text(stringResource(R.string.model_api_hint)) },
                    singleLine = true,
                    enabled = !fetching,
                    visualTransformation = PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth()
                )
                if (isApi) {
                    Text(
                        "Для API-модели контекст загружается с сервера автоматически, если не задан. Пустой контекст — ${AssistantResponseProfile.DEFAULT_CONTEXT_TOKENS} токенов X-BAR; пустой лимит ответа — профиль ответа. Значения можно задать вручную, например 1048576 и 131072.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = contextText,
                        onValueChange = { contextText = it; error = null; fetchedMessage = null },
                        label = { Text("Контекст модели, токенов") },
                        singleLine = true,
                        enabled = !fetching,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = maxText,
                        onValueChange = { maxText = it; error = null; fetchedMessage = null },
                        label = { Text("Лимит ответа, токенов") },
                        singleLine = true,
                        enabled = !fetching,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedButton(
                        onClick = ::fetchDefaults,
                        enabled = !fetching,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        if (fetching) {
                            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                            Spacer(Modifier.width(8.dp))
                        }
                        Text(if (fetching) "Запрашиваем сервер…" else "Получить с сервера")
                    }
                    fetchedMessage?.let {
                        Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
                    }
                }
                error?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = ::submit, enabled = !fetching) { Text("Сохранить") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !fetching) { Text("Отмена") }
        }
    )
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

private fun modelStatusText(downloaded: Boolean, modelBytes: Long, downloading: Boolean, remoteModel: String = ""): String = when {
    remoteModel.isNotBlank() -> "Модель работает через API · $remoteModel"
    downloading -> "Скачивание модели…"
    downloaded -> "Модель скачана · ${formatMb(modelBytes)}"
    modelBytes > 0L -> "Файл неполный (${formatMb(modelBytes)}) — скачайте заново"
    else -> "Модель не скачана"
}

private fun modelCheckError(error: Throwable): String = when (error) {
    is java.net.SocketTimeoutException -> "истекло время ожидания"
    is java.net.UnknownHostException -> "сервер не найден"
    is java.net.ConnectException -> "не удалось подключиться к серверу"
    else -> error.message ?: error.javaClass.simpleName
}

private fun downloadProgressText(downloaded: Long, total: Long): String {
    if (total <= 0L) return "Скачано ${formatMb(downloaded)}"
    val percent = (downloaded * 100 / total).coerceIn(0L, 100L)
    return "$percent% · ${formatMb(downloaded)} из ${formatMb(total)}"
}

private fun formatMb(bytes: Long): String =
    String.format(Locale.getDefault(), "%.1f МБ", bytes.toDouble() / (1024.0 * 1024.0))

/** Категории в порядке приоритета; CUSTOM и DOWNLOADED показываются только при наличии моделей. */
internal enum class ModelTab { CUSTOM, DOWNLOADED, RECOMMENDED, LIGHT, HEAVY }

private fun AiModel.inTab(tab: ModelTab): Boolean = when (tab) {
    ModelTab.CUSTOM -> custom
    ModelTab.RECOMMENDED -> !custom && recommended
    ModelTab.LIGHT -> !custom && tier == ModelTier.LIGHT
    ModelTab.HEAVY -> !custom && tier == ModelTier.HEAVY
    ModelTab.DOWNLOADED -> false
}

internal fun visibleModelTabs(
    models: List<AiModel>,
    downloadedIds: Set<String>
): List<ModelTab> = ModelTab.entries.filter { tab ->
    when (tab) {
        ModelTab.CUSTOM -> models.any { it.custom }
        ModelTab.DOWNLOADED -> models.any { it.id in downloadedIds }
        else -> true
    }
}

internal fun modelsForTab(
    models: List<AiModel>,
    tab: ModelTab,
    downloadedIds: Set<String>
): List<AiModel> =
    if (tab == ModelTab.DOWNLOADED) models.filter { it.id in downloadedIds }
    else models.filter { it.inTab(tab) }

private fun modelTabLabel(tab: ModelTab): Int = when (tab) {
    ModelTab.CUSTOM -> R.string.model_tab_custom
    ModelTab.RECOMMENDED -> R.string.model_tab_recommended
    ModelTab.LIGHT -> R.string.model_tab_light
    ModelTab.HEAVY -> R.string.model_tab_heavy
    ModelTab.DOWNLOADED -> R.string.model_tab_downloaded
}

@Composable
private fun AddCustomModelDialog(
    onDismiss: () -> Unit,
    onSave: (name: String, url: String, apiKey: String, remoteModel: String) -> String?
) {
    var name by remember { mutableStateOf("") }
    var url by remember { mutableStateOf("") }
    var remoteModel by remember { mutableStateOf("") }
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
                    value = remoteModel,
                    onValueChange = { remoteModel = it; error = null },
                    label = { Text(stringResource(R.string.model_remote_hint)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = apiKey,
                    onValueChange = { apiKey = it },
                    label = { Text(stringResource(R.string.model_api_hint)) },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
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
                val err = onSave(name, url, apiKey, remoteModel)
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

/** Базовый бюджет разбора последней ошибки (симв.), если позволяет контекст модели. */
private const val LAST_ERROR_DIAGNOSTICS_BUDGET = 2_500
