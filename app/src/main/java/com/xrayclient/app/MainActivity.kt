package com.xrayclient.app

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.core.tween
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.lifecycle.lifecycleScope
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.xrayclient.app.data.DataStoreManager
import com.xrayclient.app.core.AssistantTaskManager
import com.xrayclient.app.ui.components.XrayBackground
import com.xrayclient.app.ui.screens.AddSubscriptionScreen
import com.xrayclient.app.ui.screens.AssistantScreen
import com.xrayclient.app.ui.screens.ChangelogDialog
import com.xrayclient.app.ui.screens.ConnectionScreen
import com.xrayclient.app.ui.screens.DevScreen
import com.xrayclient.app.ui.screens.LogsScreen
import com.xrayclient.app.ui.screens.QRScannerScreen
import com.xrayclient.app.ui.screens.ServerListScreen
import com.xrayclient.app.ui.screens.TvQrDisplayScreen
import com.xrayclient.app.ui.screens.SettingsScreen
import com.xrayclient.app.ui.screens.UpdateSuccessDialog
import com.xrayclient.app.ui.screens.UsageStatsScreen
import com.xrayclient.app.ui.tv.LocalTvMode
import com.xrayclient.app.ui.tv.TvMode
import com.xrayclient.app.ui.tv.TvModeSetting
import com.xrayclient.app.ui.theme.BackgroundStyle
import com.xrayclient.app.ui.theme.XrayClientTheme
import com.xrayclient.app.ui.theme.LocalDefaultTextColor
import com.xrayclient.app.ui.theme.ThemeManager
import com.xrayclient.app.ui.theme.backgroundStyleOf
import com.xrayclient.app.update.UpdateManager
import com.xrayclient.app.update.UpdateNotice
import com.xrayclient.app.util.AppLog
import com.xrayclient.app.util.AssistantNotifier
import com.xrayclient.app.util.parseXbarImportLink
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking

class MainActivity : ComponentActivity() {

    private var pendingUrl by mutableStateOf<String?>(null)
    private var pendingImportUrl by mutableStateOf<String?>(null)
    private var pendingOpenAssistant by mutableStateOf(false)
    private val dataStoreManager by lazy { DataStoreManager(applicationContext) }

    private data class InitialAppearance(
        val darkMode: Boolean = false,
        val themeName: String = ThemeManager.defaultTheme.name,
        val fontScale: Float = 1f,
        val textColor: Int? = null,
        val menuTextColor: Int? = null,
        val background: BackgroundStyle = BackgroundStyle.Default
    )

    /** Читает сохранённое оформление до super.onCreate: первый кадр Compose сразу в нужной теме. */
    private fun loadInitialAppearance(): InitialAppearance = runCatching {
        runBlocking {
            InitialAppearance(
                darkMode = dataStoreManager.loadDarkMode(),
                themeName = dataStoreManager.loadTheme()
                    .takeIf { ThemeManager.getThemeByName(it) != null }
                    ?: ThemeManager.defaultTheme.name,
                fontScale = dataStoreManager.loadFontScale(),
                textColor = dataStoreManager.loadTextColor().takeIf { it != -1 },
                menuTextColor = dataStoreManager.loadMenuTextColor().takeIf { it != -1 },
                background = backgroundStyleOf(
                    mode = dataStoreManager.loadBackgroundMode(),
                    uri = dataStoreManager.loadBackgroundUri(),
                    dim = dataStoreManager.loadBackgroundDim(),
                    blur = dataStoreManager.loadBackgroundBlur(),
                    imageOpacity = dataStoreManager.loadBackgroundImageOpacity(),
                    imageScale = dataStoreManager.loadBackgroundImageScale(),
                    imageOffsetX = dataStoreManager.loadBackgroundImageOffsetX(),
                    imageOffsetY = dataStoreManager.loadBackgroundImageOffsetY(),
                    imageRotation = dataStoreManager.loadBackgroundImageRotation(),
                    animationEnabled = dataStoreManager.loadBackgroundAnimationEnabled(),
                    animationSpeed = dataStoreManager.loadBackgroundAnimationSpeed(),
                    animationColorArgb = dataStoreManager.loadBackgroundAnimationColor()
                )
            )
        }
    }.getOrElse { e ->
        AppLog.w(TAG, "[UI] не удалось прочитать оформление, старт с настройками по умолчанию", e)
        InitialAppearance()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        val initialAppearance = loadInitialAppearance()
        val savedTheme = ThemeManager.getThemeByName(initialAppearance.themeName)
        val initialDark = initialAppearance.darkMode || savedTheme?.isDark == true ||
            savedTheme?.forceLightPalette == true
        // Тема из манифеста тёмная (холодный splash без белой вспышки); для сохранённой
        // светлой темы переключаем окно на светлое до super.onCreate.
        setTheme(if (initialDark) R.style.Theme_XrayClient else R.style.Theme_XrayClient_Light)
        super.onCreate(savedInstanceState)
        AppLog.i(TAG, "[UI] MainActivity.onCreate, savedInstanceState=${savedInstanceState != null}, initialDark=$initialDark, theme=${initialAppearance.themeName}")

        if (savedInstanceState == null) {
            handleIntent(intent)
            // FR-021/FR-022: автопроверка обновлений — один раз на холодный старт, а не на
            // каждой пересозданной активности (поворот экрана, возврат из фона).
            UpdateManager.checkOnStart(this)
        }
        requestNotificationPermissionIfNeeded()
        // На ТВ частота панели и QS-плитка не нужны: пульт, а не телефонные фишки.
        val tvDevice = TvMode.isTvDevice(this)
        if (!tvDevice) requestMaxRefreshRate()
        // MIUI/SystemUI кеширует привязку QS-плитки: после ребута или обновления
        // запись может «залипнуть» и onClick не приходит. Явный requestListeningState
        // заставляет систему пересоздать биндинг при каждом открытии приложения.
        if (!tvDevice) runCatching {
            android.service.quicksettings.TileService.requestListeningState(
                this,
                android.content.ComponentName(this, com.xrayclient.app.service.TunnelTileService::class.java)
            )
        }.onFailure { AppLog.w(TAG, "[UI] не удалось обновить привязку плитки", it) }

        setContent {
            var darkMode by remember { mutableStateOf(initialAppearance.darkMode) }
            var themeName by remember { mutableStateOf(initialAppearance.themeName) }
            var background by remember { mutableStateOf(initialAppearance.background) }
            var fontScale by remember { mutableStateOf(initialAppearance.fontScale) }
            var textColor by remember { mutableStateOf(initialAppearance.textColor) }
            var menuTextColor by remember { mutableStateOf(initialAppearance.menuTextColor) }

            val tvSetting by dataStoreManager.tvMode.collectAsState(initial = TvModeSetting.AUTO)
            val tvActive = TvMode.effective(tvSetting, tvDevice)

            val baseDensity = LocalDensity.current
            CompositionLocalProvider(
                LocalDensity provides Density(
                    // На ТВ тот же экран в dp крупнее: элементы мельче, шрифт крупнее — читается с дивана.
                    density = baseDensity.density * if (tvActive) 0.75f else 1f,
                    fontScale = baseDensity.fontScale * fontScale * if (tvActive) 1.15f else 1f
                ),
                LocalTvMode provides tvActive
            ) {
            XrayClientTheme(
                themeName = themeName,
                darkTheme = darkMode,
                background = background,
                textColor = menuTextColor?.let { Color(it) }
            ) {
                // Своя картинка рисуется в XrayClientTheme под контентом — Surface не должен её закрывать.
                val customBackground = background is BackgroundStyle.Custom
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = if (customBackground) Color.Transparent else MaterialTheme.colorScheme.background
                ) {
                    XrayApp(
                        pendingUrl = pendingUrl,
                        pendingImportUrl = pendingImportUrl,
                        pendingOpenAssistant = pendingOpenAssistant,
                        darkMode = darkMode,
                        themeName = themeName,
                        onDarkModeChange = { enabled ->
                            darkMode = enabled
                            lifecycleScope.launch { dataStoreManager.saveDarkMode(enabled) }
                        },
                        onThemeChange = { name ->
                            themeName = name
                            lifecycleScope.launch { dataStoreManager.saveTheme(name) }
                        },
                        background = background,
                        onBackgroundChange = { style -> background = style },
                        fontScale = fontScale,
                        onFontScaleChange = { scale ->
                            fontScale = scale
                            lifecycleScope.launch { dataStoreManager.saveFontScale(scale) }
                        },
                        textColor = textColor,
                        onTextColorChange = { argb ->
                            textColor = argb
                            lifecycleScope.launch { dataStoreManager.saveTextColor(argb ?: -1) }
                        },
                        menuTextColor = menuTextColor,
                        onMenuTextColorChange = { argb ->
                            menuTextColor = argb
                            lifecycleScope.launch { dataStoreManager.saveMenuTextColor(argb ?: -1) }
                        },
                        onPendingUrlConsumed = { pendingUrl = null },
                        onPendingImportConsumed = { pendingImportUrl = null },
                        onPendingAssistantConsumed = { pendingOpenAssistant = false }
                    )
                }
            }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent?) {
        // Тап по уведомлению «ответ готов»: открыть помощника с последним результатом.
        if (intent?.getBooleanExtra(AssistantNotifier.EXTRA_OPEN_ASSISTANT, false) == true) {
            intent.removeExtra(AssistantNotifier.EXTRA_OPEN_ASSISTANT)
            intent.removeExtra(AssistantNotifier.EXTRA_ASSISTANT_REQUEST_ID)
            AssistantNotifier.cancelAnswer(this)
            // Холодный старт после убийства процесса: восстановим результат из файла.
            AssistantTaskManager.restoreLastResult(this)
            pendingOpenAssistant = true
            AppLog.i(TAG, "[UI] уведомление: открываю помощника")
            return
        }
        val installPath = intent?.getStringExtra(UpdateManager.EXTRA_INSTALL_PATH)
        if (!installPath.isNullOrBlank()) {
            AppLog.i(TAG, "[UI] handleIntent: установка обновления из уведомления")
            UpdateManager.installDownloaded(this, java.io.File(installPath))
            return
        }
        val data: Uri = intent?.data ?: return
        val scheme = data.scheme?.lowercase() ?: return
        AppLog.d(TAG, "[UI] handleIntent: action=${intent.action}, scheme=$scheme, uri=${AppLog.maskUrl(data.toString())}")
        // защита от гигантских/битых ссылок из чужих приложений
        val raw = data.toString()
        if (raw.length > MAX_URL_LENGTH) {
            AppLog.w(TAG, "[UI] ссылка отклонена: длина ${raw.length} > $MAX_URL_LENGTH")
            return
        }
        if (scheme in NETWORK_SCHEMES && data.host.isNullOrBlank()) {
            AppLog.w(TAG, "[UI] ссылка отклонена: нет хоста")
            return
        }
        if (scheme == "xbar") {
            val importUrl = parseXbarImportLink(raw)
            if (importUrl == null) {
                AppLog.w(TAG, "[UI] xbar-ссылка отклонена: ожидается xbar://import?url=<http(s)-url> или xbar://import/<http(s)-url>")
                return
            }
            pendingImportUrl = importUrl
            AppLog.i(TAG, "[UI] xbar-ссылка принята, открываю импорт подписки")
            return
        }
        if (scheme in SUPPORTED_SCHEMES) {
            pendingUrl = raw
            AppLog.i(TAG, "[UI] ссылка принята, открываю импорт подписки")
        } else {
            AppLog.w(TAG, "[UI] схема $scheme не поддерживается")
        }
    }

    /**
     * Просит у системы максимальную частоту панели: 120 Гц и выше (144/165), если экран умеет.
     * Без этого Android отдаёт приложению «обычные» 60-120 Гц, даже когда панель быстрее.
     */
    private fun requestMaxRefreshRate() {
        val display = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R) {
            display
        } else {
            @Suppress("DEPRECATION")
            windowManager.defaultDisplay
        } ?: return
        val rates = display.supportedModes.map { it.refreshRate }
        val maxRate = rates.maxOrNull() ?: 0f
        if (maxRate <= 0f) return
        window.attributes = window.attributes.apply { preferredRefreshRate = maxRate }
        AppLog.i(TAG, "[UI] частота экрана: запрошено $maxRate Гц (режимы $rates)")
    }

    private fun requestNotificationPermissionIfNeeded() {
        if (android.os.Build.VERSION.SDK_INT < 33) return
        val permission = android.Manifest.permission.POST_NOTIFICATIONS
        if (checkSelfPermission(permission) == android.content.pm.PackageManager.PERMISSION_GRANTED) return
        AppLog.i(TAG, "[UI] запрашиваю POST_NOTIFICATIONS")
        requestPermissions(arrayOf(permission), NOTIFICATION_REQUEST_CODE)
    }

    companion object {
        private const val TAG = "MainActivity"
        private const val NOTIFICATION_REQUEST_CODE = 1001
        private const val MAX_URL_LENGTH = 8 * 1024
        private val NETWORK_SCHEMES = setOf("https", "http")
        private val SUPPORTED_SCHEMES = listOf(
            "vless", "vmess", "trojan", "ss", "socks", "https", "http"
        )
    }
}

@Composable
fun XrayApp(
    pendingUrl: String?,
    pendingImportUrl: String?,
    pendingOpenAssistant: Boolean,
    darkMode: Boolean,
    themeName: String,
    onDarkModeChange: (Boolean) -> Unit,
    onThemeChange: (String) -> Unit,
    background: BackgroundStyle,
    onBackgroundChange: (BackgroundStyle) -> Unit,
    fontScale: Float,
    onFontScaleChange: (Float) -> Unit,
    textColor: Int?,
    onTextColorChange: (Int?) -> Unit,
    menuTextColor: Int?,
    onMenuTextColorChange: (Int?) -> Unit,
    onPendingUrlConsumed: () -> Unit,
    onPendingImportConsumed: () -> Unit,
    onPendingAssistantConsumed: () -> Unit
) {
    val navController = rememberNavController()

    // Тап по уведомлению помощника: переход к экрану «Помощник», когда NavHost готов.
    LaunchedEffect(pendingOpenAssistant) {
        if (pendingOpenAssistant) {
            navController.navigate("assistant") {
                launchSingleTop = true
            }
            onPendingAssistantConsumed()
        }
    }

    LaunchedEffect(pendingUrl) {
        if (!pendingUrl.isNullOrBlank()) {
            navController.navigate("add-subscription?url=${Uri.encode(pendingUrl)}") {
                launchSingleTop = true
            }
            onPendingUrlConsumed()
        }
    }

    // xbar://import/... всегда открывает главный экран; импорт запускает ServerListScreen.
    LaunchedEffect(pendingImportUrl) {
        if (!pendingImportUrl.isNullOrBlank()) {
            navController.navigate("servers") {
                popUpTo("servers") { inclusive = false }
                launchSingleTop = true
            }
        }
    }

    NavHost(
        navController = navController,
        startDestination = "servers",
        enterTransition = {
            fadeIn(animationSpec = tween(180)) +
                slideInVertically(animationSpec = tween(220)) { it / 22 }
        },
        exitTransition = { fadeOut(animationSpec = tween(130)) },
        popEnterTransition = { fadeIn(animationSpec = tween(180)) },
        popExitTransition = {
            fadeOut(animationSpec = tween(130)) +
                slideOutVertically(animationSpec = tween(200)) { it / 22 }
        }
    ) {
        composable("servers") {
            val mainColor = textColor?.let { Color(it) } ?: LocalDefaultTextColor.current
            CompositionLocalProvider(LocalContentColor provides mainColor) {
                ServerListScreen(
                    navController = navController,
                    mainTextColor = textColor,
                    pendingImportUrl = pendingImportUrl,
                    onPendingImportConsumed = onPendingImportConsumed
                )
            }
        }
        composable(
            route = "settings",
            // Настройки выезжают справа, список при этом слегка уходит влево и гаснет.
            enterTransition = {
                slideInHorizontally(animationSpec = tween(260)) { it } + fadeIn(tween(220))
            },
            exitTransition = { fadeOut(tween(140)) + slideOutHorizontally(tween(240)) { -it / 5 } },
            popEnterTransition = { fadeIn(tween(180)) + slideInHorizontally(tween(240)) { -it / 5 } },
            popExitTransition = {
                slideOutHorizontally(animationSpec = tween(260)) { it } + fadeOut(tween(200))
            }
        ) {
            SettingsScreen(
                navController = navController,
                darkMode = darkMode,
                onDarkModeChange = onDarkModeChange,
                themeName = themeName,
                onThemeSelected = onThemeChange,
                background = background,
                onBackgroundChange = onBackgroundChange,
                fontScale = fontScale,
                onFontScaleChange = onFontScaleChange,
                textColor = textColor,
                onTextColorChange = onTextColorChange,
                menuTextColor = menuTextColor,
                onMenuTextColorChange = onMenuTextColorChange
            )
        }
        composable(
            route = "connection/{serverId}",
            arguments = listOf(navArgument("serverId") { type = NavType.StringType })
        ) { backStackEntry ->
            val serverId = backStackEntry.arguments?.getString("serverId").orEmpty()
            ConnectionScreen(
                navController = navController,
                serverId = serverId
            )
        }
        composable(
            route = "add-subscription?url={url}",
            arguments = listOf(
                navArgument("url") {
                    type = NavType.StringType
                    defaultValue = ""
                }
            )
        ) { backStackEntry ->
            AddSubscriptionScreen(
                navController = navController,
                initialUrl = backStackEntry.arguments?.getString("url").orEmpty()
            )
        }
        composable("qr-scanner") {
            QRScannerScreen(
                navController = navController
            )
        }
        composable("dev") {
            DevScreen(navController = navController)
        }
        composable("logs") {
            XrayBackground {
                LogsScreen(onBack = { navController.popBackStack() })
            }
        }
        composable("usage-stats") {
            XrayBackground {
                UsageStatsScreen(onBack = { navController.popBackStack() })
            }
        }
        composable("assistant") {
            AssistantScreen(onBack = { navController.popBackStack() })
        }
        composable("tv-qr-display") {
            XrayBackground {
                TvQrDisplayScreen(
                    onBack = { navController.popBackStack() },
                    onSubscriptionReceived = { url ->
                        navController.previousBackStackEntry
                            ?.savedStateHandle
                            ?.set("qr_result", url)
                        navController.popBackStack()
                    }
                )
            }
        }
    }

    // «Обновление успешно установлено»: решение принимается один раз за запуск и не блокирует
    // старт/автоконнект; любое закрытие помечает версию просмотренной, чтобы окно не повторялось.
    val noticeContext = LocalContext.current
    val updateNotice = remember { UpdateNotice.evaluate(noticeContext) }
    var showUpdateNotice by remember { mutableStateOf(updateNotice.show) }
    var showChangelog by remember { mutableStateOf(false) }
    if (showUpdateNotice) {
        UpdateSuccessDialog(
            previousVersion = updateNotice.previousVersion,
            currentVersion = updateNotice.currentVersion,
            onViewChanges = {
                UpdateNotice.acknowledge(noticeContext)
                showUpdateNotice = false
                showChangelog = true
            },
            onDismiss = {
                UpdateNotice.acknowledge(noticeContext)
                showUpdateNotice = false
            }
        )
    }
    if (showChangelog) {
        ChangelogDialog(
            version = updateNotice.currentVersion,
            onDismiss = { showChangelog = false }
        )
    }
}
