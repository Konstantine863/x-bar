package com.xrayclient.app.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.navigation.NavHostController
import com.xrayclient.app.R
import com.xrayclient.app.core.RuntimeStatus
import com.xrayclient.app.core.XrayBackend
import com.xrayclient.app.data.DataStoreManager
import com.xrayclient.app.model.Features
import com.xrayclient.app.service.ProxyService
import com.xrayclient.app.ui.components.GradientTitle
import com.xrayclient.app.ui.components.XrayBackground
import com.xrayclient.app.util.AppLog
import com.xrayclient.app.util.NetPing
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.URL
import java.util.Locale

private const val TAG = "Dev"
private const val DNS_HOST = "cloudflare.com"
private const val INTERNET_TEST_URL = "https://www.gstatic.com/generate_204"
private const val SPEED_TEST_URL = "https://speed.cloudflare.com/__down?bytes=10000000"
private const val LOG_COPY_LIMIT = 200 * 1024

private data class SpeedResult(val mbps: Double, val seconds: Double)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DevScreen(navController: NavHostController) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val dataStoreManager = remember { DataStoreManager(context.applicationContext) }

    val state by RuntimeStatus.state.collectAsState()
    val serverId by RuntimeStatus.serverId.collectAsState()
    val upload by RuntimeStatus.upload.collectAsState()
    val download by RuntimeStatus.download.collectAsState()
    val error by RuntimeStatus.error.collectAsState()

    var showAllFeatures by remember { mutableStateOf(false) }
    var showRawParams by remember { mutableStateOf(false) }
    var showDisabledProviders by remember { mutableStateOf(false) }
    var forceNodeList by remember { mutableStateOf(false) }
    var forceProviderList by remember { mutableStateOf(false) }
    var forceRuleList by remember { mutableStateOf(false) }
    var forceBanner by remember { mutableStateOf(false) }
    var forceUpdateButton by remember { mutableStateOf(false) }
    var menuEnabled by remember { mutableStateOf(true) }
    var showModelProcess by remember { mutableStateOf(false) }
    var coreBackend by remember { mutableStateOf(XrayBackend.GO) }
    var speedRunning by remember { mutableStateOf(false) }
    var speedResult by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(Unit) {
        showAllFeatures = dataStoreManager.loadDevShowAllFeatures()
        showRawParams = dataStoreManager.loadDevShowRawParams()
        showDisabledProviders = dataStoreManager.loadDevShowDisabledProviders()
        forceNodeList = dataStoreManager.loadDevForceNodeList()
        forceProviderList = dataStoreManager.loadDevForceProviderList()
        forceRuleList = dataStoreManager.loadDevForceRuleList()
        forceBanner = dataStoreManager.loadDevForceBanner()
        forceUpdateButton = dataStoreManager.loadDevForceUpdateButton()
        menuEnabled = dataStoreManager.loadDevMenuEnabled()
        showModelProcess = dataStoreManager.loadDevShowModelProcess()
        coreBackend = XrayBackend.fromStored(dataStoreManager.loadCoreBackend())
    }

    fun runDnsCheck() {
        scope.launch {
            val address = withContext(Dispatchers.IO) {
                runCatching { InetAddress.getByName(DNS_HOST) }
            }
            address.fold(
                onSuccess = { addr ->
                    val ip = addr.hostAddress ?: "?"
                    AppLog.i(TAG, "DNS: $DNS_HOST -> $ip")
                    Toast.makeText(context, "DNS: $DNS_HOST → $ip", Toast.LENGTH_SHORT).show()
                },
                onFailure = { e ->
                    AppLog.e(TAG, "DNS: $DNS_HOST недоступен", e)
                    Toast.makeText(context, "DNS: ошибка ${e.javaClass.simpleName}", Toast.LENGTH_LONG).show()
                }
            )
        }
    }

    fun runInternetCheck() {
        scope.launch {
            val ms = NetPing.httpHeadLatency(INTERNET_TEST_URL, timeoutMs = 5000)
            if (ms != null) {
                AppLog.i(TAG, "интернет: HEAD $INTERNET_TEST_URL -> $ms мс")
                Toast.makeText(context, "Интернет доступен: $ms мс", Toast.LENGTH_SHORT).show()
            } else {
                AppLog.w(TAG, "интернет: HEAD $INTERNET_TEST_URL не ответил")
                Toast.makeText(context, "Интернет недоступен", Toast.LENGTH_LONG).show()
            }
        }
    }

    fun copyLog() {
        val file = AppLog.logFile(context)
        if (!file.exists() || file.length() == 0L) {
            Toast.makeText(context, context.getString(R.string.logs_empty), Toast.LENGTH_SHORT).show()
            return
        }
        scope.launch {
            val text = withContext(Dispatchers.IO) {
                runCatching {
                    val buffer = ByteArray(LOG_COPY_LIMIT)
                    val read = file.inputStream().use { it.read(buffer) }
                    String(buffer, 0, read.coerceAtLeast(0), Charsets.UTF_8)
                }.getOrDefault("")
            }
            if (text.isEmpty()) {
                Toast.makeText(context, context.getString(R.string.logs_share_failed), Toast.LENGTH_LONG).show()
                return@launch
            }
            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            clipboard.setPrimaryClip(ClipData.newPlainText("BAR-COM log", text))
            AppLog.i(TAG, "лог скопирован в буфер: ${text.length} символов")
            Toast.makeText(context, "Лог скопирован (${text.length} симв.)", Toast.LENGTH_SHORT).show()
        }
    }

    fun shareLog() {
        val file = AppLog.logFile(context)
        if (!file.exists() || file.length() == 0L) {
            Toast.makeText(context, context.getString(R.string.logs_empty), Toast.LENGTH_SHORT).show()
            return
        }
        try {
            val uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                file
            )
            val sendIntent = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_SUBJECT, context.getString(R.string.logs_share_subject))
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(
                Intent.createChooser(sendIntent, context.getString(R.string.dev_share_log))
            )
        } catch (e: Exception) {
            AppLog.e(TAG, "не удалось поделиться логом", e)
            Toast.makeText(context, context.getString(R.string.logs_share_failed), Toast.LENGTH_LONG).show()
        }
    }

    fun runSpeedTest() {
        if (speedRunning) return
        speedRunning = true
        speedResult = null
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                var connection: HttpURLConnection? = null
                try {
                    val conn = URL(SPEED_TEST_URL).openConnection() as HttpURLConnection
                    connection = conn
                    conn.requestMethod = "GET"
                    conn.connectTimeout = 15000
                    conn.readTimeout = 30000
                    val started = System.currentTimeMillis()
                    var total = 0L
                    conn.inputStream.use { input ->
                        val buffer = ByteArray(64 * 1024)
                        while (true) {
                            val read = input.read(buffer)
                            if (read < 0) break
                            total += read
                        }
                    }
                    val elapsedMs = (System.currentTimeMillis() - started).coerceAtLeast(1)
                    SpeedResult(
                        mbps = total * 8.0 / (elapsedMs * 1000.0),
                        seconds = elapsedMs / 1000.0
                    )
                } catch (t: Throwable) {
                    AppLog.e(TAG, "тест скорости: ошибка", t)
                    null
                } finally {
                    connection?.disconnect()
                }
            }
            speedRunning = false
            if (result != null) {
                val text = String.format(
                    Locale.US,
                    "%.1f Мбит/с · %.1f с",
                    result.mbps,
                    result.seconds
                )
                AppLog.i(TAG, "тест скорости: $text")
                speedResult = text
            } else {
                speedResult = "Ошибка теста скорости"
            }
        }
    }

    /** Гасит все переопределения; silent — без тоста (когда сброс идёт вслед за мастер-переключателем). */
    fun resetOverrides(silent: Boolean = false) {
        showAllFeatures = false
        showRawParams = false
        showDisabledProviders = false
        forceNodeList = false
        forceProviderList = false
        forceRuleList = false
        forceBanner = false
        forceUpdateButton = false
        showModelProcess = false
        scope.launch {
            dataStoreManager.saveDevShowAllFeatures(false)
            dataStoreManager.saveDevShowRawParams(false)
            dataStoreManager.saveDevShowDisabledProviders(false)
            dataStoreManager.saveDevForceNodeList(false)
            dataStoreManager.saveDevForceProviderList(false)
            dataStoreManager.saveDevForceRuleList(false)
            dataStoreManager.saveDevForceBanner(false)
            dataStoreManager.saveDevForceUpdateButton(false)
            dataStoreManager.saveDevShowModelProcess(false)
            AppLog.i(TAG, "все переопределения сброшены" + if (silent) " (вместе с меню разработчика)" else "")
            if (!silent) {
                Toast.makeText(context, "Переопределения сброшены", Toast.LENGTH_SHORT).show()
            }
        }
    }

    fun disableDevMode() {
        resetOverrides(silent = true)
        scope.launch {
            dataStoreManager.saveDevMode(false)
            AppLog.i(TAG, "режим разработчика выключен")
            Toast.makeText(context, "Режим разработчика выключен", Toast.LENGTH_SHORT).show()
        }
    }

    fun clearXrayAssets() {
        scope.launch {
            val dir = File(context.filesDir, "xray-assets")
            val deleted = withContext(Dispatchers.IO) { dir.deleteRecursively() }
            AppLog.i(TAG, "очистка xray-ассетов: $deleted (${dir.absolutePath})")
            Toast.makeText(
                context,
                if (deleted) "Кэш xray-ассетов очищен" else "Нечего очищать",
                Toast.LENGTH_SHORT
            ).show()
        }
    }

    fun killVpnService() {
        context.stopService(Intent(context, ProxyService::class.java))
        AppLog.i(TAG, "запрошена остановка VPN-сервиса")
        Toast.makeText(context, "VPN-сервис остановлен", Toast.LENGTH_SHORT).show()
    }

    XrayBackground {
        Scaffold(
            containerColor = Color.Transparent,
            topBar = {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent),
                    title = { GradientTitle(stringResource(R.string.dev_section_title)) },
                    navigationIcon = {
                        IconButton(onClick = { navController.popBackStack() }) {
                            Icon(
                                Icons.Default.ArrowBack,
                                contentDescription = stringResource(R.string.back)
                            )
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
                DevSectionTitle(stringResource(R.string.dev_menu_section))
                DevCard {
                    DevSwitchRow(
                        title = stringResource(R.string.dev_menu_enabled),
                        checked = menuEnabled,
                        onCheckedChange = { checked ->
                            menuEnabled = checked
                            scope.launch {
                                dataStoreManager.saveDevMenuEnabled(checked)
                                AppLog.i(TAG, "меню разработчика в настройках: $checked")
                            }
                            if (!checked) {
                                // Мастер-переключатель гасит всё, что им разрешено: иначе force*-флаги
                                // продолжают работать при скрытом меню.
                                resetOverrides(silent = true)
                                Toast.makeText(
                                    context,
                                    context.getString(R.string.dev_menu_hidden),
                                    Toast.LENGTH_LONG
                                ).show()
                            }
                        }
                    )
                }

                DevSectionTitle(stringResource(R.string.dev_core_section))
                DevCard {
                    XrayBackend.entries.forEach { backend ->
                        DevCoreRow(
                            title = stringResource(if (backend == XrayBackend.GO) R.string.dev_core_go else R.string.dev_core_rust),
                            description = stringResource(if (backend == XrayBackend.GO) R.string.dev_core_go_note else R.string.dev_core_rust_note),
                            selected = backend == coreBackend,
                            onClick = {
                                if (backend != coreBackend) {
                                    coreBackend = backend
                                    scope.launch {
                                        dataStoreManager.saveCoreBackend(backend.storedValue)
                                        AppLog.i(TAG, "Xray-ядро выбрано: ${backend.storedValue}")
                                        Toast.makeText(context, context.getString(R.string.dev_core_saved), Toast.LENGTH_SHORT).show()
                                    }
                                }
                            }
                        )
                    }
                    Text(
                        text = stringResource(R.string.dev_core_restart_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp)
                    )
                }

                DevSectionTitle(stringResource(R.string.dev_ui_overrides))
                DevCard {
                    DevSwitchRow(
                        title = stringResource(R.string.dev_show_all_features),
                        checked = showAllFeatures,
                        onCheckedChange = { checked ->
                            showAllFeatures = checked
                            scope.launch {
                                dataStoreManager.saveDevShowAllFeatures(checked)
                                AppLog.i(TAG, "показывать все функции подписки: $checked")
                            }
                        }
                    )
                    Divider()
                    DevSwitchRow(
                        title = stringResource(R.string.dev_show_raw_params),
                        checked = showRawParams,
                        onCheckedChange = { checked ->
                            showRawParams = checked
                            scope.launch {
                                dataStoreManager.saveDevShowRawParams(checked)
                                AppLog.i(TAG, "показывать сырые параметры: $checked")
                            }
                        }
                    )
                    Divider()
                    DevSwitchRow(
                        title = stringResource(R.string.dev_show_disabled_providers),
                        checked = showDisabledProviders,
                        onCheckedChange = { checked ->
                            showDisabledProviders = checked
                            scope.launch {
                                dataStoreManager.saveDevShowDisabledProviders(checked)
                                AppLog.i(TAG, "показывать отключённых провайдеров: $checked")
                            }
                        }
                    )
                }

                DevSectionTitle(stringResource(R.string.dev_diagnostics))
                DevCard {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        DevSwitchRow(
                            title = stringResource(R.string.dev_show_model_process_title),
                            checked = showModelProcess,
                            onCheckedChange = { checked ->
                                showModelProcess = checked
                                scope.launch {
                                    dataStoreManager.saveDevShowModelProcess(checked)
                                    AppLog.i(TAG, "панель процесса модели: $checked")
                                }
                            }
                        )
                        Text(
                            text = stringResource(R.string.dev_show_model_process_summary),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Divider()
                        DevInfoRow("Состояние", state.name)
                        DevInfoRow("Сервер", serverId ?: "—")
                        DevInfoRow("Загружено", formatBytes(upload))
                        DevInfoRow("Скачано", formatBytes(download))
                        error?.let { DevInfoRow("Ошибка", it) }

                        Spacer(Modifier.height(4.dp))
                        OutlinedButton(
                            onClick = { runDnsCheck() },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(stringResource(R.string.dev_dns_test))
                        }
                        OutlinedButton(
                            onClick = { runInternetCheck() },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(stringResource(R.string.dev_internet_test))
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = { copyLog() },
                                modifier = Modifier.weight(1f)
                            ) {
                                Text(stringResource(R.string.dev_copy_log))
                            }
                            OutlinedButton(
                                onClick = { shareLog() },
                                modifier = Modifier.weight(1f)
                            ) {
                                Text(stringResource(R.string.dev_share_log))
                            }
                        }
                    }
                }

                DevSectionTitle(stringResource(R.string.dev_speed_test))
                DevCard {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = { runSpeedTest() },
                            modifier = Modifier.fillMaxWidth(),
                            enabled = !speedRunning
                        ) {
                            Text(
                                stringResource(
                                    if (speedRunning) R.string.dev_speed_running else R.string.dev_speed_test
                                )
                            )
                        }
                        speedResult?.let {
                            Text(
                                text = it,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }

                DevSectionTitle(stringResource(R.string.dev_subscription))
                DevCard {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.dev_force_features),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
                        DevSwitchRow(
                            title = stringResource(R.string.feature_node_list),
                            checked = forceNodeList,
                            onCheckedChange = { checked ->
                                forceNodeList = checked
                                scope.launch {
                                    dataStoreManager.saveDevForceNodeList(checked)
                                    AppLog.i(TAG, "форсировать ${Features.NODE_LIST}: $checked")
                                }
                            }
                        )
                        DevSwitchRow(
                            title = stringResource(R.string.feature_provider_list),
                            checked = forceProviderList,
                            onCheckedChange = { checked ->
                                forceProviderList = checked
                                scope.launch {
                                    dataStoreManager.saveDevForceProviderList(checked)
                                    AppLog.i(TAG, "форсировать ${Features.PROVIDER_LIST}: $checked")
                                }
                            }
                        )
                        DevSwitchRow(
                            title = stringResource(R.string.feature_rule_list),
                            checked = forceRuleList,
                            onCheckedChange = { checked ->
                                forceRuleList = checked
                                scope.launch {
                                    dataStoreManager.saveDevForceRuleList(checked)
                                    AppLog.i(TAG, "форсировать ${Features.RULE_LIST}: $checked")
                                }
                            }
                        )
                        DevSwitchRow(
                            title = stringResource(R.string.feature_banner),
                            checked = forceBanner,
                            onCheckedChange = { checked ->
                                forceBanner = checked
                                scope.launch {
                                    dataStoreManager.saveDevForceBanner(checked)
                                    AppLog.i(TAG, "форсировать ${Features.BANNER}: $checked")
                                }
                            }
                        )
                        DevSwitchRow(
                            title = stringResource(R.string.feature_update_button),
                            checked = forceUpdateButton,
                            onCheckedChange = { checked ->
                                forceUpdateButton = checked
                                scope.launch {
                                    dataStoreManager.saveDevForceUpdateButton(checked)
                                    AppLog.i(TAG, "форсировать ${Features.UPDATE_BUTTON}: $checked")
                                }
                            }
                        )
                        OutlinedButton(
                            onClick = { resetOverrides() },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(stringResource(R.string.dev_reset_overrides))
                        }
                    }
                }

                DevSectionTitle(stringResource(R.string.dev_danger))
                DevCard {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = { disableDevMode() },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(stringResource(R.string.dev_disable))
                        }
                        OutlinedButton(
                            onClick = { clearXrayAssets() },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(stringResource(R.string.dev_clear_assets))
                        }
                        OutlinedButton(
                            onClick = { killVpnService() },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(stringResource(R.string.dev_kill_vpn))
                        }
                    }
                }
            }
        }
    }
}

/** Заголовок секции в стиле SettingsScreen. */
@Composable
private fun DevSectionTitle(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.titleSmall.copy(
            fontSize = MaterialTheme.typography.titleSmall.fontSize * 2,
            lineHeight = MaterialTheme.typography.titleSmall.lineHeight * 2
        ),
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(horizontal = 4.dp, vertical = 10.dp)
    )
}

/** Карточка секции с тем же градиентом, что и в настройках. */
@Composable
private fun DevCard(content: @Composable ColumnScope.() -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val shape = MaterialTheme.shapes.medium
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .background(color = scheme.surface, shape = shape)
            .background(
                brush = Brush.linearGradient(
                    listOf(scheme.surface.copy(alpha = 0.92f), scheme.primary.copy(alpha = 0.12f))
                ),
                shape = shape
            ),
        shape = shape,
        colors = CardDefaults.cardColors(containerColor = Color.Transparent)
    ) {
        Column(content = content)
    }
}

@Composable
private fun DevCoreRow(title: String, description: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        RadioButton(selected = selected, onClick = null)
        Column(modifier = Modifier.weight(1f).padding(start = 8.dp)) {
            Text(text = title, style = MaterialTheme.typography.bodyLarge)
            Text(text = description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun DevSwitchRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.weight(1f)
        )
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange
        )
    }
}

@Composable
private fun DevInfoRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f)
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            textAlign = TextAlign.End,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1.4f)
        )
    }
}

private fun formatBytes(bytes: Long): String = when {
    bytes >= 1024 * 1024 -> String.format(Locale.US, "%.1f МБ", bytes / 1048576.0)
    bytes >= 1024 -> String.format(Locale.US, "%.1f КБ", bytes / 1024.0)
    else -> "$bytes Б"
}
