package com.xrayclient.app.ui.screens

import android.content.Intent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.TextButton
import com.xrayclient.app.service.ProxyService
import com.xrayclient.app.core.XrayBackend
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.outlined.OpenInNew
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.annotation.StringRes
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.FileProvider
import androidx.navigation.NavController
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.xrayclient.app.R
import com.xrayclient.app.data.DataStoreManager
import com.xrayclient.app.data.SettingsMerge
import com.xrayclient.app.model.Features
import com.xrayclient.app.model.Managed
import com.xrayclient.app.model.Provider
import com.xrayclient.app.ui.components.GradientTitle
import com.xrayclient.app.ui.components.XrayBackground
import com.xrayclient.app.ui.theme.BackgroundStyle
import com.xrayclient.app.ui.tv.LocalTvMode
import com.xrayclient.app.ui.tv.TvModeSetting
import com.xrayclient.app.ui.tv.tvFocus
import com.xrayclient.app.ui.theme.XrayTheme
import com.xrayclient.app.ui.theme.ThemeCategory
import com.xrayclient.app.ui.theme.ThemeManager
import com.xrayclient.app.update.UpdateManager
import com.xrayclient.app.util.AppLog
import com.xrayclient.app.util.BackupManager
import com.xrayclient.app.util.openUrl
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val TAG = "Settings"

/** Варианты периода хранения логов в днях. */
private val LOG_RETENTION_OPTIONS = listOf(1, 3, 7, 14, 30)
private const val DEV_CODE = "68680648"
private const val DEV_TAPS_REQUIRED = 10

/** Хвост лога для TV-шеринга: EXTRA_TEXT уходит через binder (~1 МБ лимит транзакции). */
private const val TV_LOG_SHARE_MAX_CHARS = 128 * 1024

private enum class TunnelScreen { INBOUNDS, VPN, MUX, PER_APP, ROUTING, PING, BACKGROUND }

/** Пресеты цвета шрифта; argb = null — цвет из темы. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TextColorSelector(
    titleRes: Int,
    selected: Int?,
    onSelect: (Int?) -> Unit
) {
    Column(modifier = Modifier.padding(16.dp)) {
        Text(
            text = stringResource(titleRes),
            style = MaterialTheme.typography.bodyLarge
        )
        Spacer(Modifier.height(8.dp))
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            TEXT_COLORS.forEach { preset ->
                val isSelected = if (preset.argb == null) selected == null else selected == preset.argb
                FilterChip(
                    selected = isSelected,
                    onClick = { onSelect(preset.argb) },
                    label = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (preset.argb != null) {
                                Box(
                                    modifier = Modifier
                                        .size(12.dp)
                                        .clip(CircleShape)
                                        .background(Color(preset.argb))
                                )
                                Spacer(Modifier.width(6.dp))
                            }
                            Text(stringResource(preset.labelRes))
                        }
                    }
                )
            }
        }
    }
}

private data class TextColorPreset(val argb: Int?, val labelRes: Int)

private val TEXT_COLORS = listOf(
    TextColorPreset(null, R.string.text_color_theme),
    TextColorPreset(0xFFFFFFFF.toInt(), R.string.text_color_white),
    TextColorPreset(0xFF121212.toInt(), R.string.text_color_black),
    TextColorPreset(0xFFBDBDBD.toInt(), R.string.text_color_gray),
    TextColorPreset(0xFFB39DDB.toInt(), R.string.text_color_purple),
    TextColorPreset(0xFF90CAF9.toInt(), R.string.text_color_blue),
    TextColorPreset(0xFFA5D6A7.toInt(), R.string.text_color_green),
    TextColorPreset(0xFFFFCC80.toInt(), R.string.text_color_amber),
    TextColorPreset(0xFFF48FB1.toInt(), R.string.text_color_pink)
)

@Composable
fun SettingsScreen(
    navController: NavController,
    darkMode: Boolean,
    onDarkModeChange: (Boolean) -> Unit,
    themeName: String,
    onThemeSelected: (String) -> Unit,
    background: BackgroundStyle,
    onBackgroundChange: (BackgroundStyle) -> Unit,
    fontScale: Float,
    onFontScaleChange: (Float) -> Unit,
    textColor: Int?,
    onTextColorChange: (Int?) -> Unit,
    menuTextColor: Int?,
    onMenuTextColorChange: (Int?) -> Unit
) {
    var screen by remember { mutableStateOf<TunnelScreen?>(null) }
    // Сохраняем раскрытые разделы и прокрутку, пока открыт вложенный экран настроек.
    var expandedSections by remember { mutableStateOf(setOf<String>()) }
    val scrollState = rememberScrollState()
    // Системный Назад закрывает вложенный экран, а не выбрасывает список настроек из композиции.
    BackHandler(enabled = screen != null) { screen = null }
    val current = screen
    if (current != null) {
        val back: () -> Unit = { screen = null }
        when (current) {
            TunnelScreen.INBOUNDS -> InboundsScreen(onBack = back)
            TunnelScreen.VPN -> VpnSettingsScreen(onBack = back)
            TunnelScreen.MUX -> MuxScreen(onBack = back)
            TunnelScreen.PER_APP -> AppProxyScreen(onBack = back)
            TunnelScreen.ROUTING -> RoutingScreen(onBack = back)
            TunnelScreen.PING -> PingScreen(onBack = back)
            TunnelScreen.BACKGROUND -> BackgroundScreen(
                onBack = back,
                background = background,
                onBackgroundChange = onBackgroundChange
            )
        }
    } else {
        SettingsContent(
            navController = navController,
            darkMode = darkMode,
            onDarkModeChange = onDarkModeChange,
            themeName = themeName,
            onThemeSelected = onThemeSelected,
            background = background,
            fontScale = fontScale,
            onFontScaleChange = onFontScaleChange,
            textColor = textColor,
            onTextColorChange = onTextColorChange,
            menuTextColor = menuTextColor,
            onMenuTextColorChange = onMenuTextColorChange,
            onOpenTunnel = { screen = it },
            expandedSections = expandedSections,
            onExpandedSectionsChange = { expandedSections = it },
            scrollState = scrollState
        )
    }
}

@Suppress("DEPRECATION")
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun SettingsContent(
    navController: NavController,
    darkMode: Boolean,
    onDarkModeChange: (Boolean) -> Unit,
    themeName: String,
    onThemeSelected: (String) -> Unit,
    background: BackgroundStyle,
    fontScale: Float,
    onFontScaleChange: (Float) -> Unit,
    textColor: Int?,
    onTextColorChange: (Int?) -> Unit,
    menuTextColor: Int?,
    onMenuTextColorChange: (Int?) -> Unit,
    onOpenTunnel: (TunnelScreen) -> Unit,
    expandedSections: Set<String>,
    onExpandedSectionsChange: (Set<String>) -> Unit,
    scrollState: ScrollState
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val dataStoreManager = remember { DataStoreManager(context.applicationContext) }
    // На ТВ прячем настройки, не применимые к телевизору: уведомления, бэкап, отправка логов, внешние ссылки.
    val isTv = LocalTvMode.current

    var autoStart by remember { mutableStateOf(false) }
    var watchdogEnabled by remember { mutableStateOf(false) }
    var notifSpeed by remember { mutableStateOf(false) }
    var notifTraffic by remember { mutableStateOf(false) }
    var notifConnection by remember { mutableStateOf(false) }
    var notifDuration by remember { mutableStateOf(false) }
    var notifIp by remember { mutableStateOf(false) }
    // null — пользователь тип пинга не выбирал (действует подписка или дефолт).
    var pingMethod by remember { mutableStateOf<String?>(null) }
    var pingViaProxy by remember { mutableStateOf(DataStoreManager.DEFAULT_PING_VIAPROXY) }
    var pingTimeout by remember { mutableStateOf(DataStoreManager.DEFAULT_PING_TIMEOUT) }
    // null — сортировка не выбрана пользователем.
    var sortType by remember { mutableStateOf<String?>(null) }
    var collapse by remember { mutableStateOf(true) }
    var tvMode by remember { mutableStateOf(TvModeSetting.AUTO) }
    // null — интервал не задан пользователем (брать из подписки).
    var autoUpdateMinutes by remember { mutableStateOf<Int?>(null) }
    var pingOnOpen by remember { mutableStateOf(false) }
    var pingOnStartup by remember { mutableStateOf(false) }
    var pingOnConnect by remember { mutableStateOf(false) }
    var pingOnUpdate by remember { mutableStateOf(false) }
    var muxEnable by remember { mutableStateOf(true) }
    var hideConnectButton by remember { mutableStateOf(false) }
    var socksPort by remember { mutableStateOf("10808") }
    var httpOn by remember { mutableStateOf(false) }
    var httpPort by remember { mutableStateOf("10809") }
    var muxTcp by remember { mutableStateOf("8") }
    var muxXudp by remember { mutableStateOf("8") }
    var muxQuic by remember { mutableStateOf("skip") }
    var fragment by remember { mutableStateOf(false) }
    var fragmentPackets by remember { mutableStateOf("tlshello") }
    var fragmentLength by remember { mutableStateOf("100-200") }
    var fragmentInterval by remember { mutableStateOf("10-20") }
    var logRetentionDays by remember { mutableStateOf(AppLog.DEFAULT_RETENTION_DAYS) }
    var lan by remember { mutableStateOf(false) }
    var perAppVpnSelected by remember { mutableStateOf(0) }
    var perAppDirectSelected by remember { mutableStateOf(0) }
    var showThemeDialog by remember { mutableStateOf(false) }
    var devMode by remember { mutableStateOf(false) }
    var devMenuEnabled by remember { mutableStateOf(true) }
    var usageStatsEnabled by remember { mutableStateOf(false) }
    var showDevDialog by remember { mutableStateOf(false) }
    var showLicensesDialog by remember { mutableStateOf(false) }
    var devCode by remember { mutableStateOf("") }
    var aboutClicks by remember { mutableIntStateOf(0) }
    var hwid by remember { mutableStateOf<String?>(null) }
    var coreBackend by remember { mutableStateOf(XrayBackend.GO) }
    LaunchedEffect(Unit) {
        hwid = runCatching { DataStoreManager(context.applicationContext).getOrCreateHwid() }.getOrNull()
        coreBackend = XrayBackend.fromStored(dataStoreManager.loadCoreBackend())
    }
    val lifecycleOwner = LocalLifecycleOwner.current
    LaunchedEffect(lifecycleOwner) {
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            usageStatsEnabled = dataStoreManager.loadUsageStatsEnabled()
        }
    }
    var providers by remember { mutableStateOf<List<Provider>>(emptyList()) }

    // 10 подряд нажатий на «О приложении»; пауза 3 с обнуляет счётчик.
    LaunchedEffect(aboutClicks) {
        if (aboutClicks > 0) {
            delay(3000)
            aboutClicks = 0
        }
    }
    // Разделы настроек свёрнуты по умолчанию: раскрывается только тот, что нужен.
    fun toggleSection(key: String) {
        val updated = if (key in expandedSections) expandedSections - key else expandedSections + key
        onExpandedSectionsChange(
            if (key == "app" && key in updated) updated + "interface" + "notification" else updated
        )
    }

    @Composable
    fun Section(key: String, titleRes: Int, content: @Composable () -> Unit) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .clickable { toggleSection(key) }
                .padding(horizontal = 4.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = stringResource(titleRes),
                style = MaterialTheme.typography.titleSmall.copy(
                    fontSize = MaterialTheme.typography.titleSmall.fontSize * 2,
                    lineHeight = MaterialTheme.typography.titleSmall.lineHeight * 2
                ),
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f)
            )
            Icon(
                imageVector = if (key in expandedSections) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurface
            )
        }
        // Раскрываем без expand/shrink-анимации: при ней старые строки остаются
        // в слое и «наползают» на новые (прозрачный фон экрана не затирает область).
        if (key in expandedSections) {
            content()
        }
    }

    suspend fun reloadProviders() {
        providers = dataStoreManager.loadProviders()
    }

    suspend fun reloadSettings() {
        autoStart = dataStoreManager.loadAutoStart()
        watchdogEnabled = dataStoreManager.loadWatchdogEnabled()
        dataStoreManager.loadNotificationLines().also { lines ->
            notifSpeed = lines.speed
            notifTraffic = lines.traffic
            notifConnection = lines.connection
            notifDuration = lines.duration
            notifIp = lines.ip
        }
        pingMethod = dataStoreManager.loadPingMethodOrNull()
        pingViaProxy = dataStoreManager.loadPingViaProxyMode()
        pingTimeout = dataStoreManager.loadPingTimeout()
        sortType = dataStoreManager.loadSortTypeOrNull()
        collapse = dataStoreManager.loadCollapse()
        tvMode = dataStoreManager.loadTvMode()
        autoUpdateMinutes = dataStoreManager.loadAutoUpdateMinutesOrNull()
        pingOnOpen = dataStoreManager.loadPingOnOpen()
        pingOnStartup = dataStoreManager.loadPingOnStartup()
        pingOnConnect = dataStoreManager.loadPingOnConnect()
        pingOnUpdate = dataStoreManager.loadPingOnUpdate()
        muxEnable = dataStoreManager.loadMux()
        hideConnectButton = dataStoreManager.loadHideConnectButton()
        socksPort = dataStoreManager.loadSocksPort()
        httpOn = dataStoreManager.loadHttpInbound()
        httpPort = dataStoreManager.loadHttpPort()
        muxTcp = dataStoreManager.loadMuxTcp()
        muxXudp = dataStoreManager.loadMuxXudp()
        muxQuic = dataStoreManager.loadMuxQuic()
        fragment = dataStoreManager.loadFragment()
        fragmentPackets = dataStoreManager.loadFragmentPackets()
        fragmentLength = dataStoreManager.loadFragmentLength()
        fragmentInterval = dataStoreManager.loadFragmentInterval()
        logRetentionDays = dataStoreManager.loadLogRetentionDays()
        lan = dataStoreManager.loadLan()
        perAppVpnSelected = dataStoreManager.loadPerAppVpnList().size
        perAppDirectSelected = dataStoreManager.loadPerAppDirectList().size
        devMode = dataStoreManager.loadDevMode()
        devMenuEnabled = dataStoreManager.loadDevMenuEnabled()
        reloadProviders()
    }

    LaunchedEffect(Unit) {
        reloadSettings()
    }

    fun selectSortType(type: String) {
        sortType = type
        scope.launch {
            dataStoreManager.saveSortType(type)
            AppLog.i(TAG, "сортировка: $type")
        }
    }

    val versionName = remember {
        val packageInfo = context.packageManager.getPackageInfo(context.packageName, 0)
        packageInfo.versionName ?: context.getString(R.string.unknown)
    }

    // Версию ядра отдаёт gomobile-обёртка; если ABI не подошла — показываем «н/д».
    val xrayVersion = remember {
        runCatching { libv2ray.Libv2ray.checkVersionX() }.getOrElse {
            AppLog.w(TAG, "checkVersionX недоступен: ${it.message}")
            context.getString(R.string.unknown)
        }
    }

    val logFile = remember { AppLog.logFile(context) }
    val logPath = remember { logFile.absolutePath }

    fun shareLog() {
        try {
            if (!logFile.exists() || logFile.length() == 0L) {
                Toast.makeText(
                    context,
                    context.getString(R.string.logs_empty),
                    Toast.LENGTH_SHORT
                ).show()
                return
            }
            // На ТВ FileProvider-ссылка (EXTRA_STREAM) не работает — нет приёмников потока.
            // Отправляем текст лога через тот же ACTION_SEND-chooser; хвост ограничен,
            // чтобы не упереться в лимит TransactionTooLargeException.
            val sendIntent = if (isTv) {
                Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_TEXT, logFile.readText().takeLast(TV_LOG_SHARE_MAX_CHARS))
                    putExtra(Intent.EXTRA_SUBJECT, context.getString(R.string.logs_share_subject))
                }
            } else {
                val uri = FileProvider.getUriForFile(
                    context,
                    "${context.packageName}.fileprovider",
                    logFile
                )
                Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_STREAM, uri)
                    putExtra(Intent.EXTRA_SUBJECT, context.getString(R.string.logs_share_subject))
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
            }
            context.startActivity(
                Intent.createChooser(sendIntent, context.getString(R.string.logs_share))
            )
        } catch (e: Exception) {
            Toast.makeText(
                context,
                context.getString(R.string.logs_share_failed),
                Toast.LENGTH_LONG
            ).show()
        }
    }

    fun clearLog() {
        try {
            logFile.parentFile?.mkdirs()
            logFile.writeText("")
            Toast.makeText(
                context,
                context.getString(R.string.logs_cleared),
                Toast.LENGTH_SHORT
            ).show()
        } catch (e: Exception) {
            Toast.makeText(
                context,
                context.getString(R.string.logs_clear_failed),
                Toast.LENGTH_LONG
            ).show()
        }
    }

    // Экспорт: системный диалог выбора файла, запись JSON на IO-потоке.
    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            try {
                val providersCount = dataStoreManager.loadProviders().size
                val serversCount = dataStoreManager.loadServers().size
                val text = BackupManager.export(context)
                withContext(Dispatchers.IO) {
                    context.contentResolver.openOutputStream(uri)?.use { out ->
                        out.write(text.toByteArray(Charsets.UTF_8))
                    } ?: throw IllegalStateException(context.getString(R.string.backup_export_failed))
                }
                Toast.makeText(
                    context,
                    context.getString(R.string.backup_exported, providersCount, serversCount),
                    Toast.LENGTH_SHORT
                ).show()
                AppLog.i(TAG, "экспорт: провайдеров=$providersCount, узлов=$serversCount, символов=${text.length}")
            } catch (e: Exception) {
                AppLog.e(TAG, "экспорт не удался", e)
                Toast.makeText(context, R.string.backup_export_failed, Toast.LENGTH_LONG).show()
            }
        }
    }

    // Импорт: читаем выбранный файл, применяем и перечитываем состояния экрана.
    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            try {
                val text = withContext(Dispatchers.IO) {
                    context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
                        ?: throw IllegalStateException("Не удалось открыть файл")
                }
                val result = BackupManager.import(context, text)
                Toast.makeText(
                    context,
                    context.getString(R.string.backup_imported, result.providers, result.servers),
                    Toast.LENGTH_SHORT
                ).show()
                AppLog.i(
                    TAG,
                    "импорт: провайдеров=${result.providers}, узлов=${result.servers}, настроек=${result.settings}"
                )
                reloadSettings()
            } catch (e: Exception) {
                AppLog.e(TAG, "импорт не удался: ${e.message}", e)
                Toast.makeText(
                    context,
                    context.getString(R.string.backup_failed, e.message ?: e.javaClass.simpleName),
                    Toast.LENGTH_LONG
                ).show()
            }
        }
    }

    XrayBackground {
    Scaffold(
        containerColor = Color.Transparent,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent),
                title = { GradientTitle(stringResource(R.string.settings_title)) },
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
                .verticalScroll(scrollState)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
        Section("app", R.string.app_settings_title) {
        SettingsSectionTitle(stringResource(R.string.section_interface))
            SettingsCard {
                SettingsSwitchRow(
                    title = stringResource(R.string.dark_mode),
                    note = stringResource(R.string.dark_mode_description),
                    checked = darkMode,
                    onCheckedChange = onDarkModeChange
                )
                Divider()
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { showThemeDialog = true }
                        .padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Default.Palette, contentDescription = null)
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.theme_selection),
                            style = MaterialTheme.typography.bodyLarge
                        )
                        Text(
                            text = ThemeManager.displayNameRes(themeName)
                                ?.let { stringResource(it) } ?: themeName,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Divider()
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(
                        text = stringResource(R.string.font_size_title),
                        style = MaterialTheme.typography.bodyLarge
                    )
                    Spacer(Modifier.height(8.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        listOf(
                            0.9f to R.string.font_size_small,
                            1f to R.string.font_size_normal,
                            1.15f to R.string.font_size_large,
                            1.3f to R.string.font_size_xl
                        ).forEach { (scale, labelRes) ->
                            FilterChip(
                                selected = kotlin.math.abs(fontScale - scale) < 0.01f,
                                onClick = { onFontScaleChange(scale) },
                                label = { Text(stringResource(labelRes)) }
                            )
                        }
                    }
                }
                Divider()
                TextColorSelector(
                    titleRes = R.string.text_color_title,
                    selected = textColor,
                    onSelect = onTextColorChange
                )
                Divider()
                TextColorSelector(
                    titleRes = R.string.text_color_menu_title,
                    selected = menuTextColor,
                    onSelect = onMenuTextColorChange
                )
                Divider()
                SettingsNavigateRow(
                    title = stringResource(R.string.background_title),
                    note = backgroundLabel(background),
                    onClick = { onOpenTunnel(TunnelScreen.BACKGROUND) }
                )
            }

            // hide-settings из подписки относится только к JSON-конфигу подключения (кнопка «›»),
            // разделы настроек приложения остаются доступны.
            // На ТВ нет шторки уведомлений — строки уведомлений не применимы.
            if (!isTv) {
            SettingsSectionTitle(stringResource(R.string.section_notification))
            SettingsCard {
                SettingsSwitchRow(
                    title = stringResource(R.string.notif_line_connection),
                    note = stringResource(R.string.notif_line_connection_note),
                    checked = notifConnection,
                    onCheckedChange = { checked ->
                        notifConnection = checked
                        scope.launch { dataStoreManager.saveNotificationLine("connection", checked) }
                    }
                )
                Divider()
                SettingsSwitchRow(
                    title = stringResource(R.string.notif_line_speed),
                    note = stringResource(R.string.notif_line_speed_note),
                    checked = notifSpeed,
                    onCheckedChange = { checked ->
                        notifSpeed = checked
                        scope.launch { dataStoreManager.saveNotificationLine("speed", checked) }
                    }
                )
                Divider()
                SettingsSwitchRow(
                    title = stringResource(R.string.notif_line_traffic),
                    note = stringResource(R.string.notif_line_traffic_note),
                    checked = notifTraffic,
                    onCheckedChange = { checked ->
                        notifTraffic = checked
                        scope.launch { dataStoreManager.saveNotificationLine("traffic", checked) }
                    }
                )
                Divider()
                SettingsSwitchRow(
                    title = stringResource(R.string.notif_line_duration),
                    note = stringResource(R.string.notif_line_duration_note),
                    checked = notifDuration,
                    onCheckedChange = { checked ->
                        notifDuration = checked
                        scope.launch { dataStoreManager.saveNotificationLine("duration", checked) }
                    }
                )
                Divider()
                SettingsSwitchRow(
                    title = stringResource(R.string.notif_line_ip),
                    note = stringResource(R.string.notif_line_ip_note),
                    checked = notifIp,
                    onCheckedChange = { checked ->
                        notifIp = checked
                        scope.launch { dataStoreManager.saveNotificationLine("ip", checked) }
                    }
                )
            }
            }

            SettingsSectionTitle(stringResource(R.string.section_behavior))
            SettingsCard {
                SettingsSwitchRow(
                    title = stringResource(R.string.auto_start),
                    note = stringResource(R.string.auto_start_description),
                    checked = autoStart,
                    onCheckedChange = { checked ->
                        autoStart = checked
                        scope.launch { dataStoreManager.saveAutoStart(checked) }
                    }
                )
                Divider()
                SettingsSwitchRow(
                    title = stringResource(R.string.watchdog_title),
                    note = stringResource(R.string.watchdog_note),
                    checked = watchdogEnabled,
                    onCheckedChange = { checked ->
                        watchdogEnabled = checked
                        scope.launch { dataStoreManager.saveWatchdogEnabled(checked) }
                    }
                )
                // На ТВ нет кнопки «подключиться» на главном экране — настройка не применима.
                if (!isTv) {
                Divider()
                SettingsSwitchRow(
                    title = stringResource(R.string.hide_connect_title),
                    note = stringResource(R.string.hide_connect_note),
                    checked = hideConnectButton,
                    onCheckedChange = { checked ->
                        hideConnectButton = checked
                        scope.launch { dataStoreManager.saveHideConnectButton(checked) }
                    }
                )
                }
            }

            // На ТВ системный выбор файла для экспорта/импорта ненадёжен — раздел не применим.
            if (!isTv) {
            SettingsSectionTitle(stringResource(R.string.section_backup))
            SettingsCard {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = { exportLauncher.launch("barcom-backup.json") },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(stringResource(R.string.backup_export))
                    }
                    Divider()
                    OutlinedButton(
                        onClick = { importLauncher.launch(arrayOf("application/json")) },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(stringResource(R.string.backup_import))
                    }
                }
            }
            }

            SettingsSectionTitle(stringResource(R.string.tv_mode_section))
            SettingsCard {
                listOf(
                    Triple(TvModeSetting.AUTO, R.string.tv_mode_auto, R.string.tv_mode_auto_desc),
                    Triple(TvModeSetting.ON, R.string.tv_mode_on, R.string.tv_mode_on_desc),
                    Triple(TvModeSetting.OFF, R.string.tv_mode_off, R.string.tv_mode_off_desc)
                ).forEach { (option, labelRes, descRes) ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .tvFocus()
                            .clickable {
                                tvMode = option
                                scope.launch { dataStoreManager.saveTvMode(option) }
                            }
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(
                            selected = tvMode == option,
                            onClick = {
                                tvMode = option
                                scope.launch { dataStoreManager.saveTvMode(option) }
                            }
                        )
                        Spacer(Modifier.width(8.dp))
                        Column {
                            Text(
                                text = stringResource(labelRes),
                                style = MaterialTheme.typography.bodyLarge
                            )
                            Text(
                                text = stringResource(descRes),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

        }

            Section("subs", R.string.section_subs) {
            SettingsCard {
                // Функции, реально переданные подпиской (в т.ч. автообновление подписки).
                val transmittedKeys = Features.ORDER.filter { key ->
                    providers.any { it.featureTransmitted(key) }
                }
                transmittedKeys.forEachIndexed { index, key ->
                    val titleRes = when (key) {
                        Features.AUTO_UPDATE -> R.string.feature_auto_update
                        Features.NODE_LIST -> R.string.feature_node_list
                        Features.PROVIDER_LIST -> R.string.feature_provider_list
                        Features.RULE_LIST -> R.string.feature_rule_list
                        Features.BANNER -> R.string.feature_banner
                        Features.UPDATE_BUTTON -> R.string.feature_update_button
                        else -> null
                    } ?: return@forEachIndexed
                    val enabled = providers.any { it.isFeatureEnabled(key) }
                    if (index > 0) Divider()
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(titleRes),
                                style = MaterialTheme.typography.bodyLarge
                            )
                            Text(
                                text = stringResource(R.string.feature_transmitted),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = enabled,
                            onCheckedChange = { checked ->
                                scope.launch {
                                    val affected = dataStoreManager.loadProviders()
                                        .filter { it.featureTransmitted(key) }
                                    affected.forEach { provider ->
                                        if (checked) {
                                            dataStoreManager.enableFeature(provider.id, key)
                                        } else {
                                            dataStoreManager.disableFeature(provider.id, key)
                                        }
                                    }
                                    AppLog.i(
                                        TAG,
                                        "Функция $key ${if (checked) "включена" else "выключена"} " +
                                            "у ${affected.size} провайдер(ов)"
                                    )
                                    reloadProviders()
                                }
                            }
                        )
                    }
                }

                if (transmittedKeys.isNotEmpty()) Divider()

                // Сортировка провайдеров: явный выбор пользователя важнее подписки, а служебное
                // «without» из подписки — не значение, а дефолт (в строке «из подписки» не показываем).
                val subscriptionSort = providers.firstNotNullOfOrNull { provider ->
                    provider.param(Managed.SUBSCRIPTIONS_SORT_TYPE)
                }
                val subSort = SettingsMerge.sortFromSubscription(sortType, subscriptionSort)
                val effectiveSort = SettingsMerge.sortType(sortType, subscriptionSort)
                Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                    Text(
                        text = stringResource(R.string.sort_title),
                        style = MaterialTheme.typography.bodyLarge
                    )
                    val subSortLabel = when (subSort) {
                        SettingsMerge.SORT_ALPHABET -> R.string.sort_alphabet
                        SettingsMerge.SORT_PING -> R.string.sort_ping
                        else -> null
                    }
                    if (subSortLabel != null) {
                        Text(
                            text = stringResource(
                                R.string.param_from_subscription,
                                stringResource(subSortLabel)
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    listOf(
                        SettingsMerge.SORT_WITHOUT to R.string.sort_without,
                        SettingsMerge.SORT_ALPHABET to R.string.sort_alphabet,
                        SettingsMerge.SORT_PING to R.string.sort_ping
                    ).forEach { (key, labelRes) ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { selectSortType(key) }
                                .padding(vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(
                                selected = effectiveSort == key,
                                onClick = { selectSortType(key) }
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = stringResource(labelRes),
                                style = MaterialTheme.typography.bodyLarge
                            )
                        }
                    }
                }

                Divider()
                // Тайминг автообновления: свой интервал быстрее/реже, чем в подписке.
                Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                    Text(
                        text = stringResource(R.string.auto_update_interval),
                        style = MaterialTheme.typography.bodyLarge
                    )
                    // Значение из подписки может не совпадать с пунктами списка:
                    // тогда действует «Из подписки» (интервал берётся из Profile-Update-Interval).
                    val autoInterval = autoUpdateMinutes
                        ?.takeIf { it == 15 || it == 60 || it == 240 } ?: 0
                    listOf(
                        0 to R.string.auto_interval_from_sub,
                        15 to R.string.auto_interval_15,
                        60 to R.string.auto_interval_60,
                        240 to R.string.auto_interval_240
                    ).forEach { (minutes, labelRes) ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    autoUpdateMinutes = minutes
                                    scope.launch { dataStoreManager.saveAutoUpdateMinutes(minutes) }
                                }
                                .padding(vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            // null — пользователь ещё не выбирал: действует вариант «Из подписки» (0).
                            RadioButton(
                                selected = autoInterval == minutes,
                                onClick = {
                                    autoUpdateMinutes = minutes
                                    scope.launch { dataStoreManager.saveAutoUpdateMinutes(minutes) }
                                }
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = stringResource(labelRes),
                                style = MaterialTheme.typography.bodyLarge
                            )
                        }
                    }
                }

                Divider()
                SettingsSwitchRow(
                    title = stringResource(R.string.collapse_title),
                    note = stringResource(R.string.collapse_note),
                    checked = collapse,
                    onCheckedChange = { checked ->
                        collapse = checked
                        scope.launch { dataStoreManager.saveCollapse(checked) }
                    }
                )
            }
                val applicable = Managed.ORDER.filter { key ->
                    key in Managed.APPLIED && providers.any { provider ->
                        provider.param(key)?.let { paramIsBooleanLike(it) } == true
                    }
                }
                Managed.Category.ORDER
                    .filter { it != Managed.Category.CONNECTION }
                    .forEach { cat ->
                        val keys = applicable.filter { Managed.category(it) == cat }
                        if (keys.isNotEmpty()) {
                            SettingsSectionTitle(stringResource(categoryTitle(cat)))
                    SettingsCard {
                        keys.forEachIndexed { index, key ->
                            val titleRes = Managed.labelRes(key) ?: return@forEachIndexed
                            val enabled = providers.any { it.isParamEnabled(key) }
                            if (index > 0) Divider()
                            SettingsSwitchRow(
                                title = stringResource(titleRes),
                                checked = enabled,
                                onCheckedChange = { checked ->
                                    scope.launch {
                                        val affected = dataStoreManager.loadProviders()
                                            .filter { key in it.params }
                                        affected.forEach { provider ->
                                            if (checked) {
                                                dataStoreManager.enableParam(provider.id, key)
                                            } else {
                                                dataStoreManager.disableParam(provider.id, key)
                                            }
                                        }
                                        AppLog.i(
                                            TAG,
                                            "Параметр $key ${if (checked) "включён" else "выключен"} " +
                                                "у ${affected.size} провайдер(ов)"
                                        )
                                        reloadProviders()
                                    }
                                }
                            )
                        }
                    }
                        }
                    }
            }

            Section("ping", R.string.section_ping) {
            SettingsCard {
                val methodLabel = when (pingMethod) {
                    "proxy-get" -> R.string.ping_method_proxy_get
                    "tcp" -> R.string.ping_method_tcp
                    "icmp" -> R.string.ping_method_icmp
                    "tunnel" -> R.string.ping_method_tunnel
                    else -> R.string.ping_method_proxy_head
                }
                val modeLabel = if (pingViaProxy == "keepalive") {
                    R.string.ping_viaproxy_keepalive
                } else {
                    R.string.ping_viaproxy_double
                }
                SettingsNavigateRow(
                    title = stringResource(R.string.settings_ping_row),
                    note = stringResource(
                        R.string.ping_summary,
                        stringResource(methodLabel),
                        stringResource(modeLabel),
                        pingTimeout
                    ),
                    onClick = { onOpenTunnel(TunnelScreen.PING) }
                )
                Divider()
                SettingsSwitchRow(
                    title = stringResource(R.string.ping_on_open_title),
                    note = stringResource(R.string.ping_on_open_note),
                    checked = pingOnOpen,
                    onCheckedChange = { checked ->
                        pingOnOpen = checked
                        scope.launch { dataStoreManager.savePingOnOpen(checked) }
                    }
                )
                Divider()
                SettingsSwitchRow(
                    title = stringResource(R.string.ping_on_startup_title),
                    note = stringResource(R.string.ping_on_startup_note),
                    checked = pingOnStartup,
                    onCheckedChange = { checked ->
                        pingOnStartup = checked
                        scope.launch { dataStoreManager.savePingOnStartup(checked) }
                    }
                )
                Divider()
                SettingsSwitchRow(
                    title = stringResource(R.string.ping_on_connect_title),
                    note = stringResource(R.string.ping_on_connect_note),
                    checked = pingOnConnect,
                    onCheckedChange = { checked ->
                        pingOnConnect = checked
                        scope.launch { dataStoreManager.savePingOnConnect(checked) }
                    }
                )
                Divider()
                SettingsSwitchRow(
                    title = stringResource(R.string.ping_on_update_title),
                    note = stringResource(R.string.ping_on_update_note),
                    checked = pingOnUpdate,
                    onCheckedChange = { checked ->
                        pingOnUpdate = checked
                        scope.launch { dataStoreManager.savePingOnUpdate(checked) }
                    }
                )
            }
            }

            Section("tunnel", R.string.section_tunnel) {
            SettingsCard {
                val perAppNote = if (perAppVpnSelected == 0 && perAppDirectSelected == 0) {
                    stringResource(R.string.tunnel_per_app_off)
                } else {
                    stringResource(R.string.tunnel_per_app_split, perAppVpnSelected, perAppDirectSelected)
                }
                SettingsNavigateRow(
                    title = stringResource(R.string.tunnel_routing),
                    note = stringResource(R.string.tunnel_routing_note),
                    onClick = { onOpenTunnel(TunnelScreen.ROUTING) }
                )
                Divider()
                SettingsNavigateRow(
                    title = stringResource(R.string.tunnel_per_app),
                    note = perAppNote,
                    onClick = { onOpenTunnel(TunnelScreen.PER_APP) }
                )
                Divider()
                Box(modifier = Modifier.clickable { onOpenTunnel(TunnelScreen.MUX) }) {
                    SettingsSwitchRow(
                        title = stringResource(R.string.mux_title),
                        note = stringResource(R.string.tunnel_mux_note, muxTcp, muxXudp, muxQuic),
                        checked = muxEnable,
                        onCheckedChange = { checked ->
                            muxEnable = checked
                            scope.launch {
                                dataStoreManager.saveMux(checked)
                                AppLog.i(TAG, "mux: $checked")
                            }
                        }
                    )
                }
                Divider()
                val fragmentProvider = providers.firstOrNull { provider ->
                    provider.isParamEnabled(Managed.FRAGMENTATION_ENABLE) &&
                        provider.paramBool(Managed.FRAGMENTATION_ENABLE)
                }
                val fragmentFromSubscription = fragmentProvider != null
                SettingsSwitchRow(
                    title = stringResource(R.string.tunnel_fragment),
                    note = if (fragmentFromSubscription) {
                        stringResource(R.string.tunnel_fragment_from_subscription_note)
                    } else {
                        stringResource(R.string.tunnel_fragment_note)
                    },
                    checked = fragment || fragmentFromSubscription,
                    onCheckedChange = { checked ->
                        fragment = checked
                        scope.launch { dataStoreManager.saveFragment(checked) }
                    }
                )
                if (fragment || fragmentFromSubscription) {
                    Divider()
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.tunnel_fragment_advanced),
                            style = MaterialTheme.typography.titleSmall
                        )
                        val subPackets = fragmentProvider?.param(Managed.FRAGMENTATION_PACKETS)
                        val subLength = fragmentProvider?.param(Managed.FRAGMENTATION_LENGTH)
                        val subInterval = fragmentProvider?.param(Managed.FRAGMENTATION_INTERVAL)
                        if (subPackets != null) {
                            FragmentParamText(
                                label = stringResource(R.string.tunnel_fragment_packets),
                                value = subPackets
                            )
                        } else {
                            TunnelTextField(
                                label = stringResource(R.string.tunnel_fragment_packets),
                                value = fragmentPackets,
                                onValueChange = { value ->
                                    fragmentPackets = value
                                    scope.launch { dataStoreManager.saveFragmentPackets(value) }
                                },
                                keyboardType = KeyboardType.Text
                            )
                        }
                        if (subLength != null) {
                            FragmentParamText(
                                label = stringResource(R.string.tunnel_fragment_length),
                                value = subLength
                            )
                        } else {
                            TunnelTextField(
                                label = stringResource(R.string.tunnel_fragment_length),
                                value = fragmentLength,
                                onValueChange = { value ->
                                    fragmentLength = value
                                    scope.launch { dataStoreManager.saveFragmentLength(value) }
                                },
                                keyboardType = KeyboardType.Text
                            )
                        }
                        if (subInterval != null) {
                            FragmentParamText(
                                label = stringResource(R.string.tunnel_fragment_interval),
                                value = subInterval
                            )
                        } else {
                            TunnelTextField(
                                label = stringResource(R.string.tunnel_fragment_interval),
                                value = fragmentInterval,
                                onValueChange = { value ->
                                    fragmentInterval = value
                                    scope.launch { dataStoreManager.saveFragmentInterval(value) }
                                },
                                keyboardType = KeyboardType.Text
                            )
                        }
                        Text(
                            text = stringResource(R.string.tunnel_fragment_packets_note) + ". " +
                                stringResource(R.string.tunnel_fragment_length_note) + ". " +
                                stringResource(R.string.tunnel_fragment_interval_note) + ".",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Divider()
                SettingsNavigateRow(
                    title = stringResource(R.string.tunnel_inbounds),
                    note = stringResource(
                        R.string.tunnel_inbounds_note,
                        socksPort,
                        if (httpOn) httpPort else stringResource(R.string.tunnel_http_off)
                    ),
                    onClick = { onOpenTunnel(TunnelScreen.INBOUNDS) }
                )
                Divider()
                SettingsNavigateRow(
                    title = stringResource(R.string.tunnel_vpn),
                    note = stringResource(R.string.tunnel_vpn_note),
                    onClick = { onOpenTunnel(TunnelScreen.VPN) }
                )
                Divider()
                SettingsSwitchRow(
                    title = stringResource(R.string.tunnel_lan),
                    note = stringResource(R.string.tunnel_lan_note),
                    checked = lan,
                    onCheckedChange = { checked ->
                        lan = checked
                        scope.launch { dataStoreManager.saveLan(checked) }
                    }
                )
            }
                val applicable = Managed.ORDER.filter { key ->
                    key in Managed.APPLIED && providers.any { provider ->
                        provider.param(key)?.let { paramIsBooleanLike(it) } == true
                    }
                }
                val connKeys = applicable.filter {
                    Managed.category(it) == Managed.Category.CONNECTION
                }
                if (connKeys.isNotEmpty()) {
                    SettingsSectionTitle(stringResource(categoryTitle(Managed.Category.CONNECTION)))
                    val keys = connKeys
                    SettingsCard {
                        keys.forEachIndexed { index, key ->
                            val titleRes = Managed.labelRes(key) ?: return@forEachIndexed
                            val enabled = providers.any { it.isParamEnabled(key) }
                            if (index > 0) Divider()
                            SettingsSwitchRow(
                                title = stringResource(titleRes),
                                checked = enabled,
                                onCheckedChange = { checked ->
                                    scope.launch {
                                        val affected = dataStoreManager.loadProviders()
                                            .filter { key in it.params }
                                        affected.forEach { provider ->
                                            if (checked) {
                                                dataStoreManager.enableParam(provider.id, key)
                                            } else {
                                                dataStoreManager.disableParam(provider.id, key)
                                            }
                                        }
                                        AppLog.i(
                                            TAG,
                                            "Параметр $key ${if (checked) "включён" else "выключен"} " +
                                                "у ${affected.size} провайдер(ов)"
                                        )
                                        reloadProviders()
                                    }
                                }
                            )
                        }
                    }
                }

                // Выбор ядра Xray — в обычных настройках туннеля (перенесено из режима разработчика).
                SettingsSectionTitle(stringResource(R.string.dev_core_section))
                SettingsCard {
                    XrayBackend.entries.forEachIndexed { index, backend ->
                        if (index > 0) Divider()
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .selectable(
                                    selected = backend == coreBackend,
                                    role = Role.RadioButton,
                                    onClick = {
                                        if (backend != coreBackend) {
                                            coreBackend = backend
                                            scope.launch {
                                                dataStoreManager.saveCoreBackend(backend.storedValue)
                                                AppLog.i(TAG, "Xray-ядро выбрано: ${backend.storedValue}")
                                                Toast.makeText(
                                                    context,
                                                    context.getString(R.string.dev_core_saved),
                                                    Toast.LENGTH_SHORT
                                                ).show()
                                            }
                                        }
                                    }
                                )
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(selected = backend == coreBackend, onClick = null)
                            Column(modifier = Modifier.weight(1f).padding(start = 8.dp)) {
                                Text(
                                    text = stringResource(if (backend == XrayBackend.GO) R.string.dev_core_go else R.string.dev_core_rust),
                                    style = MaterialTheme.typography.bodyLarge
                                )
                                Text(
                                    text = stringResource(if (backend == XrayBackend.GO) R.string.dev_core_go_note else R.string.dev_core_rust_note),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                    Text(
                        text = stringResource(R.string.dev_core_restart_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp)
                    )
                }
            }

            // На ТВ помощник с локальной моделью не нужен: там нет клавиатуры, а RAM дорогая.
            if (!LocalTvMode.current) Section("assistant", R.string.section_assistant) {
            SettingsCard {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = { navController.navigate("assistant") },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(stringResource(R.string.assistant_open))
                    }
                    Text(
                        text = stringResource(R.string.assistant_open_note),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            }


            Section("about", R.string.section_about) {
            SettingsCard {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            aboutClicks++
                            if (aboutClicks >= DEV_TAPS_REQUIRED) {
                                aboutClicks = 0
                                devCode = ""
                                showDevDialog = true
                            }
                        }
                        .padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Default.Info, contentDescription = null)
                    Spacer(Modifier.width(12.dp))
                    Column {
                        Text(
                            text = stringResource(R.string.app_name),
                            style = MaterialTheme.typography.bodyLarge
                        )
                        Text(
                            text = stringResource(R.string.app_version, versionName),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = stringResource(R.string.xray_version_arg, xrayVersion),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = "HWID: ${hwid ?: "…"}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = stringResource(R.string.about_device, android.os.Build.MODEL.orEmpty()),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = stringResource(
                                R.string.about_android,
                                android.os.Build.VERSION.RELEASE.orEmpty(),
                                android.os.Build.VERSION.SDK_INT
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Divider()
                // Ссылки открываются браузером (ACTION_VIEW); на ТВ его может не быть.
                if (!isTv) {
                AboutLinkRow(
                    title = stringResource(R.string.about_github),
                    url = "https://github.com/Konstantine863/x-bar"
                )
                Divider()
                AboutLinkRow(
                    title = stringResource(R.string.about_releases),
                    url = "https://github.com/Konstantine863/x-bar/releases/latest"
                )
                }
                Divider()
                SettingsNavigateRow(
                    title = stringResource(R.string.about_licenses),
                    onClick = { showLicensesDialog = true }
                )
                if (devMode && devMenuEnabled) {
                    Divider()
                    SettingsNavigateRow(
                        title = stringResource(R.string.dev_section_title),
                        onClick = { navController.navigate("dev") }
                    )
                }
                Divider()
                SettingsNavigateRow(
                    title = stringResource(R.string.usage_stats_title),
                    note = stringResource(if (usageStatsEnabled) R.string.usage_stats_note_on else R.string.usage_stats_note_off),
                    onClick = { navController.navigate("usage-stats") }
                )
            }

            SettingsSectionTitle(stringResource(R.string.section_update))
            val updateState by UpdateManager.state.collectAsState()
            var autoUpdate by remember { mutableStateOf(UpdateManager.isAutoCheckEnabled(context)) }
            var updatePrefetch by remember { mutableStateOf(UpdateManager.isPrefetchEnabled(context)) }
            SettingsCard {
                Column(modifier = Modifier.padding(16.dp)) {
                    val status = when (updateState.phase) {
                        UpdateManager.Phase.CHECKING -> stringResource(R.string.update_status_checking)
                        UpdateManager.Phase.DOWNLOADING -> stringResource(R.string.update_status_downloading)
                        UpdateManager.Phase.READY -> if (updateState.readyPath == null) {
                            stringResource(R.string.update_status_available, updateState.version.orEmpty())
                        } else {
                            stringResource(R.string.update_status_ready, updateState.version.orEmpty())
                        }
                        UpdateManager.Phase.UP_TO_DATE -> stringResource(R.string.update_status_uptodate)
                        UpdateManager.Phase.ERROR -> stringResource(
                            R.string.update_status_error,
                            updateState.error.orEmpty()
                        )
                        UpdateManager.Phase.IDLE -> stringResource(R.string.update_status_idle, versionName)
                    }
                    Text(
                        text = status,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    if (updateState.busy) {
                        Spacer(Modifier.height(10.dp))
                        if (updateState.phase == UpdateManager.Phase.DOWNLOADING) {
                            LinearProgressIndicator(
                                progress = { updateState.progress },
                                modifier = Modifier.fillMaxWidth()
                            )
                        } else {
                            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = { UpdateManager.check(context) },
                            enabled = !updateState.busy,
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(stringResource(R.string.update_check_now))
                        }
                        if (updateState.phase == UpdateManager.Phase.READY) {
                            val readyPath = updateState.readyPath
                            if (readyPath == null) {
                                OutlinedButton(
                                    onClick = { UpdateManager.downloadNow(context) },
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Text(stringResource(R.string.update_download))
                                }
                            } else {
                                OutlinedButton(
                                    onClick = { UpdateManager.installDownloaded(context, java.io.File(readyPath)) },
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Text(stringResource(R.string.update_install))
                                }
                            }
                        }
                    }
                }
                Divider()
                SettingsSwitchRow(
                    title = stringResource(R.string.update_auto_title),
                    note = stringResource(R.string.update_auto_note),
                    checked = autoUpdate
                ) { checked ->
                    autoUpdate = checked
                    UpdateManager.setAutoCheckEnabled(context, checked)
                }
                Divider()
                SettingsSwitchRow(
                    title = stringResource(R.string.update_prefetch_title),
                    note = stringResource(R.string.update_prefetch_note),
                    checked = updatePrefetch
                ) { checked ->
                    updatePrefetch = checked
                    UpdateManager.setPrefetchEnabled(context, checked)
                }
            }

            SettingsSectionTitle(stringResource(R.string.section_reset))
            SettingsCard {
                Column(modifier = Modifier.padding(16.dp)) {
                    var confirmMode by remember { mutableStateOf<String?>(null) }
                    var resetting by remember { mutableStateOf(false) }

                    fun runReset(keepSubscriptions: Boolean) {
                        if (resetting) return
                        resetting = true
                        scope.launch {
                            runCatching {
                                dataStoreManager.factoryReset(keepSubscriptions)
                                context.stopService(Intent(context, ProxyService::class.java))
                            }.onFailure {
                                AppLog.e("SettingsScreen", "сброс не удался", it)
                            }
                            restartApp(context)
                        }
                    }

                    OutlinedButton(
                        onClick = { confirmMode = "settings" },
                        enabled = !resetting,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(stringResource(R.string.reset_settings))
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = stringResource(R.string.reset_settings_note),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(16.dp))
                    OutlinedButton(
                        onClick = { confirmMode = "all" },
                        enabled = !resetting,
                        modifier = Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error)
                    ) {
                        Text(stringResource(R.string.reset_all))
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = stringResource(R.string.reset_all_note),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    if (confirmMode != null) {
                        val keepSubs = confirmMode == "settings"
                        AlertDialog(
                            onDismissRequest = { confirmMode = null },
                            title = {
                                Text(
                                    stringResource(
                                        if (keepSubs) R.string.reset_settings_confirm else R.string.reset_all_confirm
                                    )
                                )
                            },
                            text = {
                                Text(
                                    stringResource(
                                        if (keepSubs) R.string.reset_settings_confirm_note else R.string.reset_all_confirm_note
                                    )
                                )
                            },
                            confirmButton = {
                                TextButton(onClick = {
                                    confirmMode = null
                                    runReset(keepSubs)
                                }) {
                                    Text(
                                        stringResource(
                                            if (keepSubs) R.string.reset_confirm_ok else R.string.reset_confirm_all_ok
                                        )
                                    )
                                }
                            },
                            dismissButton = {
                                TextButton(onClick = { confirmMode = null }) {
                                    Text(stringResource(R.string.reset_cancel))
                                }
                            }
                        )
                    }
                }
            }
            SettingsSectionTitle(stringResource(R.string.section_logs))
        SettingsCard {
            Column(modifier = Modifier.padding(16.dp)) {
                OutlinedButton(
                    onClick = { navController.navigate("logs") },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(stringResource(R.string.logs_open_live))
                }
                Spacer(Modifier.height(12.dp))
                Text(
                    text = stringResource(R.string.logs_path_label),
                    style = MaterialTheme.typography.bodyLarge
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = logPath,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    // На ТВ лог отправляется текстом (EXTRA_TEXT) через тот же ACTION_SEND-chooser.
                    Button(
                        onClick = { shareLog() },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(stringResource(R.string.logs_share))
                    }
                    OutlinedButton(
                        onClick = { clearLog() },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(stringResource(R.string.logs_clear))
                    }
                }
                Spacer(Modifier.height(16.dp))
                Text(
                    text = stringResource(R.string.logs_retention_title),
                    style = MaterialTheme.typography.bodyLarge
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = stringResource(R.string.logs_retention_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(8.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    LOG_RETENTION_OPTIONS.forEach { days ->
                        FilterChip(
                            selected = logRetentionDays == days,
                            onClick = {
                                logRetentionDays = days
                                scope.launch {
                                    dataStoreManager.saveLogRetentionDays(days)
                                    AppLog.setRetentionDays(days)
                                    AppLog.i(TAG, "хранение логов: $days дн.")
                                }
                            },
                            label = { Text(stringResource(R.string.logs_retention_days, days)) }
                        )
                    }
                }
            }
        }
            }

            // Параметры приложения из подписки: только управляемые булевы ключи.
            val transmittedParams = Managed.ORDER.filter { key ->
                key in Managed.APPLIED && providers.any { provider ->
                    provider.param(key)?.let { paramIsBooleanLike(it) } == true
                }
            }
            if (transmittedParams.isNotEmpty()) {
            }
        }
    }
    }

    if (showThemeDialog) {
        ThemePickerDialog(
            themes = ThemeManager.getAllThemes(),
            currentThemeName = themeName,
            onSelect = { name ->
                onThemeSelected(name)
                showThemeDialog = false
            },
            onDismiss = { showThemeDialog = false }
        )
    }

    if (showDevDialog) {
        AlertDialog(
            onDismissRequest = { showDevDialog = false },
            title = { Text(stringResource(R.string.dev_activation_title)) },
            text = {
                OutlinedTextField(
                    value = devCode,
                    onValueChange = { devCode = it.filter(Char::isDigit) },
                    label = { Text(stringResource(R.string.dev_activation_hint)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    singleLine = true
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    if (devCode == DEV_CODE) {
                        devMode = true
                        devMenuEnabled = true
                        showDevDialog = false
                        devCode = ""
                        scope.launch {
                            dataStoreManager.saveDevMode(true)
                            dataStoreManager.saveDevMenuEnabled(true)
                            AppLog.i(TAG, "режим разработчика включён")
                        }
                        Toast.makeText(
                            context,
                            context.getString(R.string.dev_activated),
                            Toast.LENGTH_SHORT
                        ).show()
                    } else {
                        AppLog.w(TAG, "неверный код разработчика")
                        Toast.makeText(
                            context,
                            context.getString(R.string.dev_wrong_code),
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                }) {
                    Text(stringResource(R.string.ok))
                }
            },
            dismissButton = {
                TextButton(onClick = { showDevDialog = false }) {
                    Text(stringResource(R.string.cancel))
                }
            }
        )
    }

    if (showLicensesDialog) {
        LicensesDialog(onDismiss = { showLicensesDialog = false })
    }
}

/** Заголовок категории параметров подписки. */
@StringRes
private fun categoryTitle(category: String): Int = when (category) {
    Managed.Category.CONNECTION -> R.string.params_cat_connection
    Managed.Category.PING -> R.string.params_cat_ping
    Managed.Category.INTERFACE -> R.string.params_cat_interface
    Managed.Category.SUBSCRIPTIONS -> R.string.params_cat_subscriptions
    else -> R.string.params_cat_other
}

/** Тумблер показываем только для булевых значений (1/0/true/false/on/off). */
private fun paramIsBooleanLike(raw: String): Boolean =
    raw.lowercase() in setOf("0", "1", "true", "false", "on", "off", "yes", "no")

/** Строка-ссылка в блоке «О приложении»: открывает URL во внешнем браузере. */
@Composable
private fun AboutLinkRow(
    title: String,
    url: String
) {
    val context = LocalContext.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { openUrl(context, url) }
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.weight(1f)
        )
        Icon(
            imageVector = Icons.Outlined.OpenInNew,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary
        )
    }
}

/** Строка-переход на вложенный экран; справа шеврон. */
@Composable
private fun SettingsNavigateRow(
    title: String,
    note: String? = null,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge
            )
            if (note != null) {
                Text(
                    text = note,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        Text(
            text = "›",
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

/**
 * Прокручиваемый диалог сторонних лицензий (assets/third_party_notices.txt).
 * На ТВ текст прокручивается с пульта: DirectionUp/Down листают, PageUp/PageDown —
 * в начало/конец; закрывается кнопкой «Закрыть» или клавишей Back.
 */
@Composable
private fun LicensesDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val noticesText = remember {
        runCatching {
            context.assets.open("third_party_notices.txt").bufferedReader().use { it.readText() }
        }.getOrNull()
    }
    val scrollState = rememberScrollState()
    val scrollFocus = remember { FocusRequester() }
    val scope = rememberCoroutineScope()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.about_licenses_title)) },
        text = {
            if (noticesText == null) {
                Text(stringResource(R.string.about_licenses_error))
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 480.dp)
                        .verticalScroll(scrollState)
                        .focusRequester(scrollFocus)
                        .focusable()
                        .onPreviewKeyEvent { event ->
                            val delta = when (event.key) {
                                Key.DirectionUp -> -64
                                Key.DirectionDown -> 64
                                Key.PageUp -> -scrollState.maxValue
                                Key.PageDown -> scrollState.maxValue
                                else -> null
                            }
                            if (event.type == KeyEventType.KeyDown && delta != null) {
                                scope.launch {
                                    scrollState.scrollTo(
                                        (scrollState.value + delta).coerceIn(0, scrollState.maxValue)
                                    )
                                }
                                true
                            } else {
                                false
                            }
                        }
                ) {
                    Text(
                        text = noticesText,
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.close))
            }
        }
    )
    LaunchedEffect(Unit) {
        repeat(10) {
            if (runCatching { scrollFocus.requestFocus() }.isSuccess) return@LaunchedEffect
            delay(50)
        }
    }
}

/** Базовая карточка раздела в общем стиле настроек. */
@Composable
private fun SettingsCard(content: @Composable ColumnScope.() -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val shape = MaterialTheme.shapes.medium
    Card(
        modifier = Modifier
            .fillMaxWidth()
            // Непрозрачная подложка: без неё при перерисовке (анимация секций, смена темы)
            // сквозь полупрозрачный градиент просвечивают старые строки.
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

/** Значение параметра фрагментирования из подписки: только показ, менять его нельзя. */
@Composable
private fun FragmentParamText(label: String, value: String) {
    Text(
        text = label + ": " + value + " — " + stringResource(R.string.tunnel_fragment_from_subscription),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.secondary
    )
}

/** Строка с переключателем; без note — только заголовок и Switch. */
@Composable
private fun SettingsSwitchRow(
    title: String,
    note: String? = null,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge
            )
            if (note != null) {
                Text(
                    text = note,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange
        )
    }
}

@Composable
private fun SettingsSectionTitle(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.onSurface,
        modifier = Modifier.padding(start = 4.dp, top = 8.dp)
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ThemePickerDialog(
    themes: List<XrayTheme>,
    currentThemeName: String,
    onSelect: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var category by remember { mutableStateOf(ThemeManager.categoryOf(currentThemeName)) }
    val visibleThemes = remember(category, themes) {
        val allowed = ThemeManager.themesFor(category).map { it.name }.toSet()
        themes.filter { it.name in allowed }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
        properties = DialogProperties(usePlatformDefaultWidth = false),
        title = { Text(stringResource(R.string.theme_selection)) },
        text = {
            Column(modifier = Modifier.fillMaxWidth()) {
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    ThemeCategory.entries.forEach { item ->
                        FilterChip(
                            selected = category == item,
                            onClick = { category = item },
                            label = { Text(stringResource(item.titleRes)) }
                        )
                    }
                }
                Spacer(Modifier.height(10.dp))
                LazyVerticalGrid(
                    columns = GridCells.Fixed(2),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 360.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(visibleThemes, key = { it.name }) { theme ->
                        ThemeCard(
                            theme = theme,
                            selected = theme.name == currentThemeName,
                            onClick = { onSelect(theme.name) }
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.cancel))
            }
        }
    )
}

/** Превью темы: кружок основного цвета и название на фоне контейнера темы. */
@Composable
private fun ThemeCard(theme: XrayTheme, selected: Boolean, onClick: () -> Unit) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = theme.primaryContainer),
        border = if (selected) BorderStroke(2.dp, MaterialTheme.colorScheme.primary) else null
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(16.dp)
                    .clip(CircleShape)
                    .background(theme.primary)
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = ThemeManager.displayNameRes(theme.name)
                    ?.let { stringResource(it) } ?: theme.name,
                style = MaterialTheme.typography.bodyMedium,
                color = theme.onPrimaryContainer,
                maxLines = 2
            )
        }
    }
}

/** Короткое описание текущего фона для строки настроек. */
@Composable
private fun backgroundLabel(background: BackgroundStyle): String = when (background) {
    is BackgroundStyle.Custom -> stringResource(R.string.background_mode_custom)
    BackgroundStyle.Accent -> stringResource(R.string.background_mode_accent)
    BackgroundStyle.Black -> stringResource(R.string.background_mode_black)
    BackgroundStyle.White -> stringResource(R.string.background_mode_white)
    is BackgroundStyle.Animated -> stringResource(background.kind.titleRes)
    BackgroundStyle.Default -> stringResource(R.string.background_mode_default)
}




/** Перезапуск процесса, чтобы сброшенные настройки применились с чистого листа. */
private fun restartApp(context: android.content.Context) {
    val intent = context.packageManager.getLaunchIntentForPackage(context.packageName) ?: return
    intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TASK or Intent.FLAG_ACTIVITY_NEW_TASK)
    context.startActivity(intent)
    android.os.Process.killProcess(android.os.Process.myPid())
}
