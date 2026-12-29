package com.xrayclient.app.ui.screens

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.net.VpnService
import android.widget.Toast
import androidx.core.content.FileProvider
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import android.os.SystemClock
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.QrCode
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Send
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.SupportAgent
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.xrayclient.app.ui.theme.LocalDefaultTextColor
import com.xrayclient.app.ui.theme.LocalXrayTheme
import com.xrayclient.app.ui.theme.ThemeDecoration
import com.xrayclient.app.ui.theme.decoration
import com.xrayclient.app.ui.theme.drawProviderTinsel
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.repeatOnLifecycle
import androidx.navigation.NavController
import androidx.navigation.compose.currentBackStackEntryAsState
import com.xrayclient.app.R
import com.xrayclient.app.BuildConfig
import com.xrayclient.app.core.AwgConfig
import com.xrayclient.app.core.ConnState
import com.xrayclient.app.update.UpdateManager
import com.xrayclient.app.ui.tv.LocalTvMode
import com.xrayclient.app.ui.tv.tvFocus
import com.xrayclient.app.ui.tv.tvFocusGroup
import com.xrayclient.app.tv.TvSubscriptionShare
import com.xrayclient.app.core.GroupPinger
import com.xrayclient.app.core.RuntimeStatus
import com.xrayclient.app.core.XrayCore
import com.xrayclient.app.data.DataStoreManager
import com.xrayclient.app.data.SettingsMerge
import com.xrayclient.app.data.SubscriptionManager
import com.xrayclient.app.data.toProvider
import com.xrayclient.app.model.Features
import com.xrayclient.app.model.Managed
import com.xrayclient.app.model.Protocol
import com.xrayclient.app.model.Provider
import com.xrayclient.app.model.Server
import com.xrayclient.app.service.ProxyService
import com.xrayclient.app.service.XrayServiceManager
import com.xrayclient.app.ui.components.GradientButton
import com.xrayclient.app.ui.components.GradientFab
import com.xrayclient.app.ui.components.GradientTitle
import com.xrayclient.app.ui.components.XrayBackground
import com.xrayclient.app.ui.components.PulseDot
import com.xrayclient.app.util.AppLog
import com.xrayclient.app.util.NetPing
import com.xrayclient.app.util.openUrl
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.Job
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import java.io.File

private const val TAG = "ServerList"

/** Пинг при запуске выполняется один раз за жизнь процесса, а не на каждое открытие экрана. */
private var startupPingDone = false

/** Бюджеты пинга: одна группа и весь список целиком. */
private const val PING_BUDGET_MS = 2_800L
private const val PING_RETRY_MS = 1_500L
private const val PING_FALLBACK_TIMEOUT_MS = 2_500L
private const val TAP_WINDOW_MS = 400L
private const val LOCAL_PROVIDER_ID = "local"
private const val MANUAL_GROUP_TITLE = "Узлы"

private val ConnectedColor = Color(0xFF2E7D32)

/** ICMP-эхо системным ping; null — утилита недоступна или нет ответа. */
private suspend fun icmpLatency(host: String, timeoutSec: Int): Long? = withContext(Dispatchers.IO) {
    runCatching {
        val process = Runtime.getRuntime().exec(
            arrayOf("ping", "-c", "1", "-W", timeoutSec.toString(), host)
        )
        val output = process.inputStream.bufferedReader().use { it.readText() } + "\n" +
            process.errorStream.bufferedReader().use { it.readText() }
        process.waitFor()
        Regex("time=([0-9.]+)\\s*ms").find(output)?.groupValues?.get(1)?.toDoubleOrNull()?.toLong()
    }.getOrNull()
}

/** Double: несколько замеров, возвращаем лучший (минимум). */
private suspend fun bestOf(attempts: Int, block: suspend () -> Long?): Long? {
    var best: Long? = null
    repeat(attempts.coerceAtLeast(1)) {
        val ms = block()
        if (ms != null && (best == null || ms < best!!)) best = ms
    }
    return best
}

/**
 * TCP-добор для группы: сначала первый узел (как раньше), если он недоступен —
 * проверяем остальные узлы параллельно и берём минимальную задержку.
 */
private suspend fun tcpGroupLatency(nodes: List<Server>): Long? {
    val candidates = nodes.distinctBy { it.address to it.port }
    if (candidates.isEmpty()) return null
    val timeout = PING_FALLBACK_TIMEOUT_MS.toInt()
    val first = candidates.first()
    NetPing.tcpLatency(first.address, first.port, timeoutMs = timeout)?.let { return it }
    if (candidates.size == 1) return null
    return coroutineScope {
        candidates.drop(1).map { node ->
            async(Dispatchers.IO) {
                NetPing.tcpLatency(node.address, node.port, timeoutMs = timeout)
            }
        }.awaitAll().filterNotNull().minOrNull()
    }
}

/** Пинг AmneziaWG/Wireguard: ICMP до endpoint, запасной вариант — TCP-connect. */
private suspend fun awgLatency(node: Server, timeoutSec: Int): Long? =
    icmpLatency(node.address, timeoutSec)
        ?: NetPing.tcpLatency(
            node.address,
            node.port,
            timeoutMs = PING_FALLBACK_TIMEOUT_MS.toInt()
        )

/** Группа AmneziaWG/Wireguard: сначала первый узел, затем остальные параллельно. */
private suspend fun awgGroupLatency(nodes: List<Server>, timeoutSec: Int): Long? {
    val candidates = nodes.distinctBy { it.address to it.port }
    if (candidates.isEmpty()) return null
    awgLatency(candidates.first(), timeoutSec)?.let { return it }
    if (candidates.size == 1) return null
    return coroutineScope {
        candidates.drop(1).map { node ->
            async(Dispatchers.IO) { awgLatency(node, timeoutSec) }
        }.awaitAll().filterNotNull().minOrNull()
    }
}

/** Цель подключения с главного экрана: узел или группа (балансировщик подписки). */
private sealed interface ConnectTarget {
    data class Node(val serverId: String) : ConnectTarget
    data class Group(val providerId: String, val group: String) : ConnectTarget
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ServerListScreen(
    navController: NavController,
    mainTextColor: Int? = null,
    pendingImportUrl: String? = null,
    onPendingImportConsumed: () -> Unit = {}
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val dataStoreManager = remember { DataStoreManager(context.applicationContext) }
    val subscriptionManager = remember { SubscriptionManager(context.applicationContext) }

    var servers by remember { mutableStateOf<List<Server>>(emptyList()) }
    var providers by remember { mutableStateOf<List<Provider>>(emptyList()) }
    var lastServerId by remember { mutableStateOf<String?>(null) }
    var isLoaded by remember { mutableStateOf(false) }

    var collapsedProviders by remember { mutableStateOf<Set<String>>(emptySet()) }
    val tvMode = LocalTvMode.current
    // ТВ-уведомление рисуем сами: системный Toast на ТВ мелкий и перекрывается футером.
    var tvToastMessage by remember { mutableStateOf<String?>(null) }
    var tvToastSeq by remember { mutableStateOf(0) }
    var pings by remember { mutableStateOf<Map<String, Long?>>(emptyMap()) }
    var pingingProviders by remember { mutableStateOf<Set<String>>(emptySet()) }
    var refreshingProviders by remember { mutableStateOf<Set<String>>(emptySet()) }
    // Активные задачи: пинг и обновление подписки взаимоисключающие.
    var pingJob by remember { mutableStateOf<Job?>(null) }
    val refreshJobs = remember { mutableMapOf<String, Job>() }

    var showAddProvider by remember { mutableStateOf(false) }
    var addProviderError by remember { mutableStateOf<String?>(null) }
    var isAddingProvider by remember { mutableStateOf(false) }

    var changeUrlTarget by remember { mutableStateOf<Provider?>(null) }
    var changeUrlError by remember { mutableStateOf<String?>(null) }
    var isChangingUrl by remember { mutableStateOf(false) }

    var deleteProviderTarget by remember { mutableStateOf<Provider?>(null) }
    var renameProviderTarget by remember { mutableStateOf<Provider?>(null) }
    var pendingConnect by remember { mutableStateOf<ConnectTarget?>(null) }

    // Как мерить пинг: null — пользователь тип не выбирал (действует подписка или дефолт).
    var userPingMethod by remember { mutableStateOf<String?>(null) }
    var userPingViaProxy by remember { mutableStateOf(DataStoreManager.DEFAULT_PING_VIAPROXY) }
    var userPingTimeout by remember { mutableStateOf(DataStoreManager.DEFAULT_PING_TIMEOUT) }
    var userPingUrl by remember { mutableStateOf(DataStoreManager.DEFAULT_PING_URL) }
    var userPingResult by remember { mutableStateOf<String?>(null) }
    // Пользовательские настройки из экрана «Настройки»; null — не выбраны, тогда работает подписка.
    var userSortType by remember { mutableStateOf<String?>(null) }
    var userCollapse by remember { mutableStateOf<Boolean?>(null) }
    var userPingOnOpen by remember { mutableStateOf(false) }
    var userPingOnStartup by remember { mutableStateOf(false) }
    var userPingOnConnect by remember { mutableStateOf(false) }
    var userPingOnUpdate by remember { mutableStateOf(false) }
    // Пинг после обновления подписки запускаем, когда список узлов уже перечитан.
    var pingAfterUpdate by remember { mutableStateOf(false) }
    var pingOnConnectDone by remember { mutableStateOf(false) }
    
    // Состояние для BottomSheet передачи подписки на TV
    var showShareBottomSheet by remember { mutableStateOf(false) }
    var shareTargetProvider by remember { mutableStateOf<Provider?>(null) }
    var hideConnectButton by remember { mutableStateOf(false) }
    // Пинг активного сервера: только по нажатию, чтобы не дёргать сеть в фоне.
    var pickedTargetKey by remember { mutableStateOf("") }
    // Ручной детект двойного тапа: состояние живёт здесь, чтобы рекомпозиция строк его не сбрасывала.
    var lastTapKey by remember { mutableStateOf("") }
    var lastTapAt by remember { mutableStateOf(0L) }
    // null — интервал не задан пользователем (берётся из подписки).
    var userAutoUpdateMinutes by remember { mutableStateOf<Int?>(null) }
    // Переопределения из режима разработчика.
    var devShowAll by remember { mutableStateOf(false) }
    var devShowDisabledProviders by remember { mutableStateOf(false) }
    var devForceNodeList by remember { mutableStateOf(false) }
    var devForceProviderList by remember { mutableStateOf(false) }
    var devForceRuleList by remember { mutableStateOf(false) }
    var devForceBanner by remember { mutableStateOf(false) }
    var devForceUpdateButton by remember { mutableStateOf(false) }

    suspend fun loadPrefs() {
        userPingMethod = dataStoreManager.loadPingMethodOrNull()
        userPingViaProxy = dataStoreManager.loadPingViaProxyMode()
        userPingTimeout = dataStoreManager.loadPingTimeout()
        userPingUrl = dataStoreManager.loadPingUrl()
        userPingResult = dataStoreManager.loadPingResultOrNull()
        userSortType = dataStoreManager.loadSortTypeOrNull()
        userCollapse = dataStoreManager.loadCollapseOrNull()
        userPingOnOpen = dataStoreManager.loadPingOnOpen()
        userPingOnStartup = dataStoreManager.loadPingOnStartup()
        userPingOnConnect = dataStoreManager.loadPingOnConnect()
        userPingOnUpdate = dataStoreManager.loadPingOnUpdate()
        hideConnectButton = dataStoreManager.loadHideConnectButton()
        pickedTargetKey = dataStoreManager.loadPickedTarget()
        userAutoUpdateMinutes = dataStoreManager.loadAutoUpdateMinutesOrNull()
        devShowAll = dataStoreManager.loadDevShowAllFeatures()
        devShowDisabledProviders = dataStoreManager.loadDevShowDisabledProviders()
        devForceNodeList = dataStoreManager.loadDevForceNodeList()
        devForceProviderList = dataStoreManager.loadDevForceProviderList()
        devForceRuleList = dataStoreManager.loadDevForceRuleList()
        devForceBanner = dataStoreManager.loadDevForceBanner()
        devForceUpdateButton = dataStoreManager.loadDevForceUpdateButton()
    }

    LaunchedEffect(Unit) {
        loadPrefs()
        AppLog.d(TAG, "настройки списка: sort=$userSortType, collapse=$userCollapse, pingOnOpen=$userPingOnOpen")
    }

    val runtimeState by RuntimeStatus.state.collectAsState()
    val activeServerId by RuntimeStatus.serverId.collectAsState()

    suspend fun reload() {
        val loaded = dataStoreManager.loadProviders()
        providers = loaded
        servers = dataStoreManager.loadServers()
        lastServerId = dataStoreManager.loadLastServerId()
        pickedTargetKey = dataStoreManager.loadPickedTarget()
        // subscriptions-collapse: подписка просит держать провайдеров свёрнутыми,
        // если явно не передан subscriptions-expand-now. Явный выбор пользователя важнее подписки.
        val fromSub = loaded.mapNotNull {
            if (it.isParamEnabled(Managed.SUBSCRIPTIONS_COLLAPSE)) it.paramBool(Managed.SUBSCRIPTIONS_COLLAPSE) else null
        }.firstOrNull()
        val collapse = (userCollapse ?: fromSub ?: true) && loaded.none {
            it.isParamEnabled(Managed.SUBSCRIPTIONS_EXPAND_NOW) && it.paramBool(Managed.SUBSCRIPTIONS_EXPAND_NOW)
        }
        // Подписка может и запретить сворачивание (subscriptions-collapse=0): тогда
        // список раскрывается, даже если раньше провайдеры были свёрнуты.
        collapsedProviders = when {
            !collapse -> emptySet()
            collapsedProviders.isEmpty() -> loaded.map { it.id }.toSet()
            else -> collapsedProviders
        }
        isLoaded = true
        AppLog.d(TAG, "reload: провайдеров=${providers.size}, узлов=${servers.size}, collapse=$collapse")
    }

    LaunchedEffect(Unit) { reload() }

    // Пинг активного сервера сбрасывается при переподключении/отключении.
    LaunchedEffect(activeServerId, runtimeState) {
        // Последняя реальная цель подключения — для подписи статуса после отключения.
        if (runtimeState == ConnState.CONNECTED && activeServerId != null) {
            lastServerId = activeServerId
        }
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                scope.launch {
                    loadPrefs()
                    reload()
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val manualTitle = stringResource(R.string.group_manual)

    // провайдеры из хранилища + псевдопровайдер «Вручную» для узлов без providerId (в хранилище не пишется)
    val providerCards = remember(providers, servers, manualTitle) {
        val byId = LinkedHashMap<String, Provider>()
        providers.forEach { byId[it.id] = it }
        if (servers.any { it.providerId.isBlank() }) {
            byId[LOCAL_PROVIDER_ID] = Provider(id = LOCAL_PROVIDER_ID, title = manualTitle)
        }
        byId.values.toList()
    }
    val nodesByProvider = remember(servers) {
        servers.groupBy { it.providerId.ifBlank { LOCAL_PROVIDER_ID } }
    }

    // proxy-enable: подписка может запретить использование провайдера целиком.
    val blockedProviders = remember(providers, devShowDisabledProviders) {
        if (devShowDisabledProviders) emptySet() else providers.filter {
            it.isParamEnabled(Managed.PROXY_ENABLE) && !it.paramBool(Managed.PROXY_ENABLE)
        }.map { it.id }.toSet()
    }
    val usableServers = remember(servers, blockedProviders) {
        servers.filter { it.providerId !in blockedProviders }
    }

    fun resolveTarget(id: String?): ConnectTarget? {
        if (id == null) return null
        if (id.startsWith("group:")) {
            val rest = id.removePrefix("group:")
            val separator = rest.indexOf('|')
            if (separator <= 0) return null
            val providerId = rest.substring(0, separator)
            val group = rest.substring(separator + 1)
            if (providerId in blockedProviders) return null
            if (group.isBlank()) {
                // группа без имени — балансировщика нет, подключаемся к первому узлу провайдера
                return usableServers.firstOrNull { it.providerId == providerId }
                    ?.let { ConnectTarget.Node(it.id) }
            }
            val known = providers.any { it.id == providerId } &&
                usableServers.any { it.providerId == providerId && it.group == group }
            return if (known) ConnectTarget.Group(providerId, group) else null
        }
        return usableServers.firstOrNull { it.id == id }?.let { ConnectTarget.Node(it.id) }
    }

    // Цель для кнопки «Подключиться»: выбор пользователя -> активная -> прошлая -> первый узел.
    val connectTarget = remember(activeServerId, lastServerId, pickedTargetKey, usableServers, providers, blockedProviders) {
        resolveTarget(pickedTargetKey)
            ?: resolveTarget(activeServerId)
            ?: resolveTarget(lastServerId)
            ?: usableServers.firstOrNull()?.let { ConnectTarget.Node(it.id) }
    }

    // Подпись статуса на ТВ: только реальное подключение (активное или последнее успешное),
    // без fallback на первый узел конфига и без выбора до подключения.
    val statusTarget = remember(activeServerId, lastServerId, usableServers, providers, blockedProviders) {
        resolveTarget(activeServerId) ?: resolveTarget(lastServerId)
    }

    val isBusy = runtimeState == ConnState.CONNECTED || runtimeState == ConnState.CONNECTING
    val isConnecting = runtimeState == ConnState.CONNECTING

    fun toast(message: String) {
        if (tvMode) {
            tvToastMessage = message
            tvToastSeq++
        } else {
            Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
        }
    }

    LaunchedEffect(tvToastSeq) {
        if (tvToastMessage != null) {
            delay(3000)
            tvToastMessage = null
        }
    }

    fun startProxy(target: ConnectTarget) {
        when (target) {
            is ConnectTarget.Node -> {
                AppLog.i(TAG, "[UI] startProxy: узел serverId=${target.serverId}")
                XrayServiceManager.start(context, target.serverId)
            }

            is ConnectTarget.Group -> {
                val groupNodes = nodesByProvider[target.providerId].orEmpty()
                    .filter { it.group == target.group }
                val providerConfigs = providers.firstOrNull { it.id == target.providerId }
                    ?.rawConfigs.orEmpty()
                val panelConfig = providerConfigs[target.group]
                AppLog.i(
                    TAG,
                    "[UI] startProxy: группа provider=${target.providerId}, group=\"${target.group}\", " +
                        "узлов в группе=${groupNodes.size}, конфигов в подписке=${providerConfigs.size}, " +
                        "конфиг панели=" + (panelConfig?.let { "есть (${it.length} симв.)" } ?: "нет")
                )
                XrayServiceManager.startGroup(context, target.providerId, target.group)
            }
        }
    }

    val vpnPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val target = pendingConnect
        AppLog.d(TAG, "[UI] VpnService.prepare: resultCode=${result.resultCode}, target=$target")
        if (result.resultCode == Activity.RESULT_OK && target != null) {
            startProxy(target)
        } else {
            toast(context.getString(R.string.error_vpn_permission))
        }
        pendingConnect = null
    }

    // общий вход подключения (кнопка сверху и тап по группе): при необходимости спрашиваем VPN
    fun connectTo(target: ConnectTarget) {
        if (refreshingProviders.isNotEmpty() || isAddingProvider || isChangingUrl) {
            AppLog.i(TAG, "[UI] connectTo отклонён: идёт обновление подписки")
            toast(context.getString(R.string.wait_subscription_update))
            return
        }
        val prepareIntent = VpnService.prepare(context)
        AppLog.d(
            TAG,
            "[UI] connectTo: target=$target, " +
                if (prepareIntent == null) "разрешение VPN не требуется" else "требуется разрешение VPN"
        )
        if (prepareIntent != null) {
            pendingConnect = target
            vpnPermissionLauncher.launch(prepareIntent)
        } else {
            startProxy(target)
        }
    }

    fun connect() {
        val target = connectTarget
        if (target == null) {
            toast(context.getString(R.string.connect_no_selection))
            return
        }
        connectTo(target)
    }

    fun disconnect() {
        AppLog.i(TAG, "[UI] disconnect: ACTION_STOP")
        context.startService(
            Intent(context, ProxyService::class.java).setAction(ProxyService.ACTION_STOP)
        )
    }

    /** Подключение/отключение по строке группы: общий путь для тапа по карточке и OK на ТВ. */
    fun connectOrDisconnect(provider: Provider, server: Server) {
        val target = if (provider.id == LOCAL_PROVIDER_ID || server.group.isBlank()) {
            ConnectTarget.Node(server.id)
        } else {
            ConnectTarget.Group(provider.id, server.group)
        }
        val targetKey = when (target) {
            is ConnectTarget.Node -> target.serverId
            is ConnectTarget.Group -> XrayServiceManager.groupKey(target.providerId, target.group)
        }
        pickedTargetKey = targetKey
        scope.launch { dataStoreManager.savePickedTarget(targetKey) }
        if (RuntimeStatus.state.value == ConnState.CONNECTED &&
            RuntimeStatus.serverId.value == targetKey
        ) {
            AppLog.i(TAG, "повторное нажатие по активному подключению: отключаю")
            disconnect()
        } else {
            connectTo(target)
        }
    }

    /**
     * После обновления подписки активный конфиг мог исчезнуть (провайдер убрал группу/узел).
     * В этом случае быстро перезапускаем ядро на ближайшем живом конфиге — сессия не рвётся в ноль.
     */
    suspend fun autoSwitchIfNeeded() {
        if (RuntimeStatus.state.value != ConnState.CONNECTED) return
        val active = RuntimeStatus.serverId.value ?: return
        val freshServers = dataStoreManager.loadServers()
        val freshProviders = dataStoreManager.loadProviders()

        if (active.startsWith("group:")) {
            val key = active.removePrefix("group:")
            val providerId = key.substringBefore('|')
            val group = key.substringAfter('|', "")
            val provider = freshProviders.firstOrNull { it.id == providerId }
            val alive = provider?.rawConfigs?.containsKey(group) == true ||
                freshServers.any { it.providerId == providerId && it.group == group }
            if (alive) return
            val nextGroup = provider?.rawConfigs?.keys?.firstOrNull()
                ?: freshServers.firstOrNull { it.providerId == providerId }?.group
            val target = when {
                provider != null && !nextGroup.isNullOrBlank() ->
                    ConnectTarget.Group(providerId, nextGroup)
                else -> freshServers.firstOrNull()?.let { ConnectTarget.Node(it.id) }
            }
            AppLog.w(TAG, "[AUTO-SWITCH] конфиг \"$group\" пропал после обновления, переключаюсь на $target")
            if (target != null) startProxy(target) else disconnect()
        } else {
            if (freshServers.any { it.id == active }) return
            val fallback = freshServers.firstOrNull()?.id
            AppLog.w(TAG, "[AUTO-SWITCH] узел $active пропал после обновления, переключаюсь на $fallback")
            if (fallback != null) startProxy(ConnectTarget.Node(fallback)) else disconnect()
        }
    }

    suspend fun applySubscription(
        url: String,
        previous: Provider?,
        backupUrls: List<String> = previous?.backupUrls.orEmpty()
    ): Int? {
        AppLog.i(TAG, "[UI] загрузка подписки: providerId=${previous?.id ?: "новый"}, url=${AppLog.maskUrl(url)}")
        return try {
            // Пробуем основной адрес, затем резервные из настроек провайдера.
            val endpoints = (listOf(url) + previous?.backupUrls.orEmpty())
                .filter { it.isNotBlank() }
                .distinct()
            val (parsed, meta) = subscriptionManager.parseSubscription(endpoints)
            // Ответ только с примечаниями панели (истёкшая/ограниченная подписка) — тоже результат.
            if (parsed.isEmpty() && meta.statusRemarks.isEmpty()) {
                AppLog.w(TAG, "[UI] подписка не разобрана: узлов 0, skipped=${subscriptionManager.skippedCount}")
                null
            } else {
                val provider = meta.toProvider(url, previous)
                    .let { p ->
                        // Ключ AmneziaVPN vpn:// не даёт заголовка — не показываем base64 вместо имени.
                        if (p.title.isBlank() && url.trim().startsWith("vpn://", ignoreCase = true)) {
                            val label = parsed.firstOrNull { it.protocol == Protocol.AmneziaWG }
                                ?.let { awgConnectionLabel(it) } ?: "AmneziaWG"
                            p.copy(title = label)
                        } else p
                    }
                    .copy(backupUrls = (meta.backupUrls + backupUrls).distinct())
                val savedId = dataStoreManager.upsertProvider(provider)
                // Примечания без узлов: существующие узлы провайдера не стираем.
                if (parsed.isNotEmpty() || previous == null) {
                    dataStoreManager.replaceProviderServers(
                        savedId,
                        parsed.map { it.copy(providerId = savedId) }
                    )
                }
                // Подписка — источник истины: её значения перезаписывают сохранённые
                // настройки при каждом обновлении, затем UI перечитывает их.
                dataStoreManager.applySubscriptionSettings(
                    SettingsMerge.settingsFromSubscription(provider)
                )
                loadPrefs()
                AppLog.i(
                    TAG,
                    "[UI] подписка применена: providerId=$savedId, узлов=${parsed.size}, skipped=${subscriptionManager.skippedCount}"
                )
                parsed.size
            }
        } catch (e: Exception) {
            AppLog.e(TAG, "[UI] ошибка загрузки подписки", e)
            null
        }
    }

    fun refreshProvider(provider: Provider) {
        if (provider.url.isBlank()) {
            AppLog.w(TAG, "[UI] refreshProvider: пустой url у ${provider.id}")
            toast(context.getString(R.string.provider_refresh_failed))
            return
        }
        // Обновление подписки и пинг не идут одновременно: пинг останавливаем.
        if (pingJob?.isActive == true) {
            AppLog.i(TAG, "[UI] обновление подписки останавливает пинг")
            pingJob?.cancel()
            pingJob = null
            pingingProviders = emptySet()
        }
        refreshJobs[provider.id]?.takeIf { it.isActive }?.let {
            AppLog.d(TAG, "[UI] обновление ${provider.id} уже идёт")
            return
        }
        refreshingProviders = refreshingProviders + provider.id
        val job = scope.launch {
            val count = applySubscription(provider.url, provider)
            if (count == null) {
                toast(context.getString(R.string.provider_refresh_failed))
            } else {
                reload()
                autoSwitchIfNeeded()
                if (userPingOnUpdate) pingAfterUpdate = true
                toast(context.getString(R.string.provider_refreshed, count))
            }
        }
        refreshJobs[provider.id] = job
        job.invokeOnCompletion {
            scope.launch {
                refreshJobs.remove(provider.id)
                refreshingProviders = refreshingProviders - provider.id
            }
        }
    }

    fun addProvider(url: String, backupUrls: List<String> = emptyList()) {
        if (url.isBlank() || isAddingProvider) return
        isAddingProvider = true
        addProviderError = null
        AppLog.i(TAG, "[UI] добавление провайдера: url=${AppLog.maskUrl(url)}, резервных=${backupUrls.size}")
        scope.launch {
            val count = applySubscription(url, null, backupUrls)
            isAddingProvider = false
            if (count == null) {
                addProviderError = context.getString(R.string.provider_add_failed)
            } else {
                showAddProvider = false
                reload()
                toast(context.getString(R.string.provider_added))
            }
        }
    }

    /** Текст из QR или файла: http(s)-ссылка — подписка, иначе список узлов. */
    fun importText(text: String, title: String) {
        val body = text.trim()
        if (body.isBlank()) {
            toast(context.getString(R.string.error_import_empty))
            return
        }
        if (body.startsWith("http://", true) || body.startsWith("https://", true) ||
            body.startsWith("vpn://", true)
        ) {
            addProvider(body.lineSequence().first().trim())
            return
        }
        AppLog.i(TAG, "[UI] импорт из «$title»: ${body.length} симв.")
        scope.launch {
            isAddingProvider = true
            addProviderError = null
            try {
                val parsed = subscriptionManager.parseText(body)
                if (parsed.isEmpty()) {
                    AppLog.w(TAG, "[UI] импорт «$title»: узлов 0")
                    addProviderError = context.getString(R.string.error_import_empty)
                } else {
                    val provider = Provider(
                        id = UUID.randomUUID().toString(),
                        title = title,
                        updatedAt = System.currentTimeMillis()
                    )
                    val savedId = dataStoreManager.upsertProvider(provider)
                    dataStoreManager.replaceProviderServers(
                        savedId,
                        parsed.map { it.copy(providerId = savedId) }
                    )
                    AppLog.i(TAG, "[UI] импорт «$title»: providerId=$savedId, узлов=${parsed.size}")
                    showAddProvider = false
                    reload()
                    toast(context.getString(R.string.provider_added))
                }
            } catch (e: Exception) {
                AppLog.e(TAG, "[UI] ошибка импорта «$title»", e)
                addProviderError = context.getString(R.string.provider_add_failed)
            } finally {
                isAddingProvider = false
            }
        }
    }

                    // Автоматический импорт подписки из xbar://import?url=... или xbar://import/...
    LaunchedEffect(pendingImportUrl, isAddingProvider) {
        val url = pendingImportUrl?.trim()
        if (!url.isNullOrEmpty() && !isAddingProvider) {
            addProvider(url)
            onPendingImportConsumed()
        }
    }

    // Передача подписки на TV по отсканированному QR-коду.
    fun shareToTvByQr(qr: String, subscriptionUrl: String) {
        val payload = TvSubscriptionShare.parseQrString(qr.trim())
        if (payload == null) {
            toast(context.getString(R.string.share_error_generic))
            return
        }
        if (payload.isExpired()) {
            toast(context.getString(R.string.share_error_token_expired))
            return
        }
        scope.launch {
            val result = TvSubscriptionShare.sendSubscriptionToTv(
                payload.ip, payload.port, subscriptionUrl, payload.token
            )
            val message = when (result) {
                TvSubscriptionShare.TransferResult.SUCCESS -> R.string.share_success
                TvSubscriptionShare.TransferResult.UNREACHABLE -> R.string.share_error_unreachable
                TvSubscriptionShare.TransferResult.REJECTED -> R.string.share_error_token_expired
                TvSubscriptionShare.TransferResult.ERROR -> R.string.share_error_generic
            }
            toast(context.getString(message))
        }
    }

    // Сохраняет подписку в JSON-файл и открывает системное меню «Поделиться».
    fun shareSubscriptionByJson(subscriptionUrl: String) {
        try {
            val file = TvSubscriptionShare.createSubscriptionJsonFile(context, subscriptionUrl)
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
            val send = Intent(Intent.ACTION_SEND).apply {
                type = "application/json"
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_SUBJECT, context.getString(R.string.share_subscription_title))
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(
                Intent.createChooser(send, context.getString(R.string.share_by_json))
            )
            toast(context.getString(R.string.share_json_created))
        } catch (e: Exception) {
            AppLog.e(TAG, "[UI] не удалось поделиться JSON-файлом", e)
            toast(context.getString(R.string.share_error_generic))
        }
    }

    // Результат QR-сканера возвращается через savedStateHandle этого экрана.
    val currentEntry by navController.currentBackStackEntryAsState()
    LaunchedEffect(currentEntry) {
        val handle = currentEntry?.savedStateHandle ?: return@LaunchedEffect
        val scanned = handle.get<String>("qr_result")
        if (scanned.isNullOrBlank()) {
            return@LaunchedEffect
        }
        handle.remove<String>("qr_result")
        AppLog.i(TAG, "[UI] QR вернул значение длиной ${scanned.length}")
        val shareUrl = handle.get<String>("qr_share_url")
        handle.remove<String>("qr_share_url")
        if (shareUrl != null && scanned.trim().startsWith("xbar-share://")) {
            shareToTvByQr(scanned, shareUrl)
        } else {
            showAddProvider = false
            importText(scanned, context.getString(R.string.import_from_qr_title))
        }
    }

    val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) {
            AppLog.d(TAG, "[UI] выбран файл подписки: $uri")
            scope.launch {
                val content = withContext(Dispatchers.IO) {
                    runCatching {
                        context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
                    }.getOrNull()
                }
                if (content.isNullOrBlank()) {
                    AppLog.w(TAG, "[UI] файл пуст или не читается: $uri")
                    toast(context.getString(R.string.error_file_read))
                } else {
                    showAddProvider = false
                    importText(content, context.getString(R.string.import_from_file_title))
                }
            }
        }
    }

    // Автообновление: без явного выбора пользователя интервал берётся из подписки
    // (Profile-Update-Interval); свой интервал пользователя подписка не перезаписывает.
    LaunchedEffect(providers, userAutoUpdateMinutes) {
        val interval = SettingsMerge.autoUpdateMinutes(
            userAutoUpdateMinutes,
            SettingsMerge.subscriptionAutoUpdateMinutes(providers)
        )
        if (interval <= 0) return@LaunchedEffect
        val targets = providers.filter {
            SettingsMerge.providerAutoUpdates(it) && it.url.isNotBlank() &&
                !it.url.trim().startsWith("vpn://", ignoreCase = true)
        }
        if (targets.isEmpty()) return@LaunchedEffect
        val userMinutes = userAutoUpdateMinutes
        val userSet = userMinutes != null && userMinutes > 0
        AppLog.i(TAG, "[AUTO] автообновление каждые $interval мин (источник=${if (userSet) "настройки" else "подписка"})")
        // Только пока экран на переднем плане: в фоне не будим сеть и не тратим батарею.
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                delay(interval * 60_000L)
                targets.forEach { provider ->
                    if (provider.url.isNotBlank() && SettingsMerge.providerAutoUpdates(provider) &&
                        !provider.url.trim().startsWith("vpn://", ignoreCase = true)
                    ) {
                        AppLog.i(TAG, "[AUTO] обновляю провайдера ${provider.id}")
                        refreshingProviders = refreshingProviders + provider.id
                        try {
                            applySubscription(provider.url, provider)
                        } finally {
                            refreshingProviders = refreshingProviders - provider.id
                        }
                    }
                }
                reload()
                autoSwitchIfNeeded()
            }
        }
    }

    fun changeProviderUrl(provider: Provider, url: String, backupUrls: List<String> = emptyList()) {
        if (url.isBlank() || isChangingUrl) return
        isChangingUrl = true
        changeUrlError = null
        AppLog.i(TAG, "[UI] смена ссылки провайдера ${provider.id}, резервных=${backupUrls.size}")
        scope.launch {
            val count = applySubscription(url, provider, backupUrls)
            isChangingUrl = false
            if (count == null) {
                changeUrlError = context.getString(R.string.provider_refresh_failed)
            } else {
                changeUrlTarget = null
                reload()
                toast(context.getString(R.string.provider_refreshed, count))
            }
        }
    }

    fun togglePin(provider: Provider) {
        AppLog.i(TAG, "[UI] закрепление провайдера ${provider.id}: pinned=${!provider.pinned}")
        scope.launch {
            dataStoreManager.upsertProvider(provider.copy(pinned = !provider.pinned))
            reload()
        }
    }

    fun moveProvider(provider: Provider, delta: Int) {
        val ids = providers.map { it.id }
        val index = ids.indexOf(provider.id)
        val newIndex = index + delta
        if (index < 0 || newIndex !in ids.indices) return
        val order = ids.toMutableList().apply { add(newIndex, removeAt(index)) }
        AppLog.i(TAG, "[UI] порядок провайдеров: ${order.joinToString(",")}")
        scope.launch {
            dataStoreManager.reorderProviders(order)
            // порядок держим локально, чтобы список не пересобирался до перезагрузки
            val byId = providers.associateBy { it.id }
            providers = order.mapNotNull { byId[it] }
        }
    }

    /** Действия меню провайдера: общие для карточки на телефоне и колонки «Провайдеры» на ТВ. */
    fun handleProviderMenuAction(provider: Provider, action: ProviderMenuAction) {
        when (action) {
            ProviderMenuAction.CHANGE_URL -> {
                changeUrlError = null
                changeUrlTarget = provider
            }
            ProviderMenuAction.RENAME -> renameProviderTarget = provider
            ProviderMenuAction.REFRESH -> refreshProvider(provider)
            ProviderMenuAction.PIN -> togglePin(provider)
            ProviderMenuAction.MOVE_UP -> moveProvider(provider, -1)
            ProviderMenuAction.MOVE_DOWN -> moveProvider(provider, 1)
            ProviderMenuAction.SHARE -> {
                shareTargetProvider = provider
                showShareBottomSheet = true
            }
            ProviderMenuAction.DELETE -> deleteProviderTarget = provider
        }
    }

    // Пинг всех узлов провайдера: Xray — временный SOCKS + HTTP GET/HEAD, AWG — временный VPN.
    // В UI по-прежнему одна строка на группу, значение — среднее по измеренным узлам.
    fun pingProvider(provider: Provider, nodes: List<Server>) {
        if (nodes.isEmpty() || provider.id in pingingProviders) return
        // Старые значения не должны висеть, пока идёт новый замер.
        pings = pings.filterKeys { !it.startsWith("group:${provider.id}|") }
        // Пинг и обновление подписки не идут одновременно: незавершённые обновления отменяем.
        if (refreshJobs.isNotEmpty()) {
            AppLog.i(TAG, "[UI] пинг останавливает обновление подписок: ${refreshJobs.keys}")
            refreshJobs.values.toList().forEach { it.cancel() }
            refreshJobs.clear()
            refreshingProviders = emptySet()
        }
        val groups = nodes.groupBy { it.group }.toList()
        // ping-type из подписки применяется, только если пользователь не выбрал тип в настройках.
        val method = SettingsMerge.pingMethod(
            userPingMethod,
            provider.param(Managed.PING_TYPE),
            DataStoreManager.DEFAULT_PING_METHOD
        )
        val providerTimeout = if (provider.isParamEnabled("proxy-ping-timeout")) {
            provider.param("proxy-ping-timeout")?.toIntOrNull()?.coerceIn(5, 30)
        } else null
        val timeoutSeconds = providerTimeout ?: (userPingTimeout.toIntOrNull()?.coerceIn(5, 15) ?: 5)
        val timeoutMs = timeoutSeconds * 1000
        val providerUrl = if (provider.isParamEnabled(Managed.CHECK_URL)) provider.param(Managed.CHECK_URL)?.trim() else null
        val testUrl = providerUrl?.takeIf { it.isNotBlank() }
            ?: userPingUrl.trim().takeIf { it.isNotBlank() }
            ?: "https://www.gstatic.com/generate_204"
        val viaMode = userPingViaProxy
        val httpMethod = if (method == "proxy-get") "GET" else "HEAD"
        val isViaProxy = method == "proxy-head" || method == "proxy-get"
        // Скрытый групповой замер: выборка узлов, один запрос на узел и короткий тайм-аут для скорости.
        val groupProbeTimeoutMs = timeoutMs.coerceAtMost(5_000)
        val groupProbeMode = "single"
        AppLog.i(
            TAG,
            "[UI] пинг провайдера ${provider.id}: групп=${groups.size}, узлов=${nodes.size}, " +
                "тип=$method, http=$httpMethod, url=$testUrl, тайм-аут=${timeoutSeconds}с, режим=$viaMode"
        )
        val job = scope.launch {
            pingingProviders = pingingProviders + provider.id
            try {
                val results = java.util.concurrent.ConcurrentHashMap<String, Long>()
                if (isViaProxy) {
                    coroutineScope {
                        groups.map { (group, groupNodes) ->
                            async(Dispatchers.IO) {
                                val key = XrayServiceManager.groupKey(provider.id, group)
                                try {
                                    var best: Long? = null
                                    val xrayNodes = groupNodes.filter { it.protocol != Protocol.AmneziaWG }
                                    if (xrayNodes.isNotEmpty()) {
                                        best = GroupPinger.probeXrayGroupMin(
                                            context.applicationContext, xrayNodes, testUrl, httpMethod, groupProbeTimeoutMs, groupProbeMode
                                        )
                                    }
                                    if (best == null) {
                                        for (server in groupNodes.filter { it.protocol == Protocol.AmneziaWG }.take(4)) {
                                            val ms = GroupPinger.probeAwg(
                                                context.applicationContext, server, testUrl, httpMethod, groupProbeTimeoutMs, groupProbeMode
                                            )
                                            if (ms != null && ms > 0) {
                                                best = best?.let { minOf(it, ms) } ?: ms
                                            }
                                        }
                                    }
                                    val value = best?.takeIf { it > 0 }
                                    results[key] = value ?: 0L
                                    withContext(Dispatchers.Main) {
                                        pings = pings + (key to value)
                                    }
                                    AppLog.i(TAG, "[UI] группа $group: мин пинг=${value ?: "н/д"} (серверов=${groupNodes.size})")
                                } catch (e: CancellationException) {
                                    throw e
                                } catch (e: Exception) {
                                    AppLog.e(TAG, "[UI] пинг группы $group прерван", e)
                                    results[key] = 0L
                                }
                            }
                        }.awaitAll()
                    }
                } else {
                    coroutineScope {
                        groups.map { (group, groupNodes) ->
                            async(Dispatchers.IO) {
                                val key = XrayServiceManager.groupKey(provider.id, group)
                                val server = groupNodes.first()
                                val measured: Long? = when (method) {
                                    "icmp" -> icmpLatency(server.address, timeoutSeconds)
                                    "tunnel" -> bestOf(if (viaMode == "double") 2 else 1) {
                                        NetPing.tcpLatency(
                                            server.address,
                                            server.port,
                                            timeoutMs = timeoutMs,
                                            viaTunnel = RuntimeStatus.state.value == ConnState.CONNECTED,
                                            testUrl = testUrl
                                        )
                                    }
                                    "tcp" -> NetPing.tcpLatency(server.address, server.port, timeoutMs = timeoutMs)
                                    else -> if (server.protocol == Protocol.AmneziaWG) {
                                        awgLatency(server, timeoutSeconds)
                                    } else {
                                        NetPing.tcpLatency(server.address, server.port, timeoutMs = timeoutMs)
                                    }
                                }
                                results[key] = measured ?: 0L
                            }
                        }.awaitAll()
                    }
                }
                // Явно проставляем и нули, чтобы строка показала «н/д», а не пустоту.
                pings = pings + groups.associate { (group, _) ->
                    val key = XrayServiceManager.groupKey(provider.id, group)
                    key to results[key]?.takeIf { it > 0 }
                }
                AppLog.i(TAG, "[UI] пинг провайдера завершён: доступно ${results.values.count { it > 0 }}/${groups.size}")
            } catch (e: CancellationException) {
                AppLog.i(TAG, "[UI] пинг провайдера ${provider.id} отменён")
                throw e
            } catch (e: Exception) {
                AppLog.e(TAG, "[UI] пинг провайдера ${provider.id} прерван", e)
            } finally {
                // без finally исключение оставляло бы провайдера с вечным спиннером
                pingingProviders = pingingProviders - provider.id
            }
        }
        pingJob = job
        job.invokeOnCompletion {
            scope.launch {
                if (pingJob == job) pingJob = null
            }
        }
    }

    // subscription-autoconnect / subscription-ping-onopen-enabled из подписки.
    LaunchedEffect(isLoaded, providers) {
        if (!isLoaded || providers.isEmpty()) return@LaunchedEffect
        fun flag(key: String) = providers.any { it.isParamEnabled(key) && it.paramBool(key) }
        val fromSub = flag(Managed.SUBSCRIPTION_PING_ON_OPEN)
        if ((fromSub || userPingOnOpen) && pings.isEmpty()) {
            AppLog.i(TAG, "[UI] ping-on-open (подписка=$fromSub, настройка=$userPingOnOpen)")
            providers.forEach { provider -> pingProvider(provider, nodesByProvider[provider.id].orEmpty()) }
        }
        // Пинг при запуске приложения — один раз за процесс, даже если экран пересоздаётся.
        if (userPingOnStartup && !startupPingDone && pings.isEmpty()) {
            startupPingDone = true
            AppLog.i(TAG, "[UI] пинг при запуске: провайдеров=${providers.size}")
            providers.forEach { provider -> pingProvider(provider, nodesByProvider[provider.id].orEmpty()) }
        }
        // Пинг после обновления подписки — когда список узлов уже перечитан.
        if (pingAfterUpdate && servers.isNotEmpty()) {
            pingAfterUpdate = false
            AppLog.i(TAG, "[UI] пинг после обновления подписки: провайдеров=${providers.size}")
            providers.forEach { provider -> pingProvider(provider, nodesByProvider[provider.id].orEmpty()) }
        }
        if (flag(Managed.SUBSCRIPTION_AUTOCONNECT) &&
            RuntimeStatus.state.value == ConnState.DISCONNECTED
        ) {
            val target = connectTarget
            if (target != null) {
                AppLog.i(TAG, "[UI] autoconnect из подписки: $target")
                connectTo(target)
            }
        }
    }

    // Пинг при включении: один раз на каждое подключение туннеля.
    LaunchedEffect(runtimeState, providers, isLoaded) {
        if (!isLoaded || providers.isEmpty()) return@LaunchedEffect
        if (runtimeState == ConnState.CONNECTED) {
            if (userPingOnConnect && !pingOnConnectDone) {
                pingOnConnectDone = true
                AppLog.i(TAG, "[UI] пинг при включении: провайдеров=${providers.size}")
                providers.forEach { provider -> pingProvider(provider, nodesByProvider[provider.id].orEmpty()) }
            }
        } else if (runtimeState == ConnState.DISCONNECTED) {
            pingOnConnectDone = false
        }
    }

    val screenTextColor = mainTextColor?.let { Color(it) }
        ?: LocalDefaultTextColor.current.takeIf { it != Color.Unspecified }
        ?: MaterialTheme.colorScheme.onBackground
    val tvStatusSubtitle = if (LocalTvMode.current) {
        when (val target = statusTarget) {
            is ConnectTarget.Node -> {
                val srv = servers.firstOrNull { it.id == target.serverId }
                val providerId = srv?.providerId?.ifBlank { LOCAL_PROVIDER_ID }
                val provider = providers.firstOrNull { it.id == providerId }
                    ?: providerCards.firstOrNull { it.id == providerId }
                val ping = pings[target.serverId] ?: srv?.let {
                    pings[XrayServiceManager.groupKey(it.providerId.ifBlank { LOCAL_PROVIDER_ID }, it.group)]
                }
                listOfNotNull(
                    srv?.name?.takeIf { it.isNotBlank() },
                    ping?.let { "$it мс" },
                    provider?.let { providerDisplayTitle(it, manualTitle, servers) }
                ).distinct().joinToString(" · ")
            }
            is ConnectTarget.Group -> {
                val provider = providers.firstOrNull { it.id == target.providerId }
                    ?: providerCards.firstOrNull { it.id == target.providerId }
                listOfNotNull(
                    target.group.takeIf { it.isNotBlank() }
                        ?: provider?.let { providerDisplayTitle(it, manualTitle, servers) },
                    pings[XrayServiceManager.groupKey(target.providerId, target.group)]?.let { "$it мс" },
                    provider?.let { providerDisplayTitle(it, manualTitle, servers) }
                ).distinct().joinToString(" · ")
            }
            null -> ""
        }
    } else ""
        AppLog.d(TAG, "[UI] textColor main=${mainTextColor} default=${LocalDefaultTextColor.current} scheme=${MaterialTheme.colorScheme.onBackground} screen=$screenTextColor")
    XrayBackground(showHeaderArt = true) {
        MaterialTheme(
            colorScheme = MaterialTheme.colorScheme.copy(
                onBackground = screenTextColor,
                onSurface = screenTextColor,
                onSurfaceVariant = screenTextColor.copy(alpha = 0.78f)
            )
        ) {
            if (LocalTvMode.current) {
                TvMainScreen(
                    providerCards = providerCards,
                    providers = providers,
                    nodesByProvider = nodesByProvider,
                    pings = pings,
                    statusSubtitle = tvStatusSubtitle,
                    manualTitle = manualTitle,
                    isBusy = isBusy,
                    isConnecting = isConnecting,
                    hideConnectButton = hideConnectButton,
                    activeServerId = activeServerId,
                    pickedTargetKey = pickedTargetKey,
                    userSortType = userSortType,
                    userPingResult = userPingResult,
                    devShowAllFeatures = devShowAll,
                    devShowDisabledProviders = devShowDisabledProviders,
                    devForceNodeList = devForceNodeList,
                    pingingProviders = pingingProviders,
                    pingTestUrl = userPingUrl,
                    onPingProvider = { provider -> pingProvider(provider, nodesByProvider[provider.id].orEmpty()) },
                    onConnect = { connect() },
                    onDisconnect = { disconnect() },
                    onGroupClick = { provider, server -> connectOrDisconnect(provider, server) },
                    onMenuAction = { provider, action -> handleProviderMenuAction(provider, action) },
                    onAddProvider = {
                        addProviderError = null
                        showAddProvider = true
                    },
                    onQr = { navController.navigate("tv-qr-display") },
                    onSettings = { navController.navigate("settings") },
                    onOpenUrl = { url -> openUrl(context, url) },
                    toastMessage = tvToastMessage
                )
            } else {
            Scaffold(
                containerColor = Color.Transparent,
                topBar = {
                    TopAppBar(
                        colors = TopAppBarDefaults.topAppBarColors(
                            containerColor = Color.Transparent,
                            titleContentColor = screenTextColor,
                            actionIconContentColor = screenTextColor
                        ),
                        title = {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                if (providerCards.isNotEmpty() && !hideConnectButton) {
                                    ConnectButton(
                                        isBusy = isBusy,
                                        isConnecting = isConnecting,
                                        canConnect = connectTarget != null,
                                        isUpdating = refreshingProviders.isNotEmpty(),
                                        onConnect = { connect() },
                                        onDisconnect = { disconnect() },
                                        modifier = Modifier.weight(1f),
                                        height = 44.dp
                                    )
                                }
                            }
                        },
                        actions = {
                            IconButton(onClick = { navController.navigate("tv-qr-display") }) {
                                Icon(
                                    Icons.Default.QrCode,
                                    contentDescription = stringResource(R.string.share_subscription_title)
                                )
                            }
                            IconButton(onClick = { navController.navigate("settings") }) {
                                Icon(
                                    Icons.Default.Settings,
                                    contentDescription = stringResource(R.string.settings_title)
                                )
                            }
                        }
                    )
                },
                floatingActionButton = {
                    GradientFab(
                        onClick = {
                            addProviderError = null
                            showAddProvider = true
                        },
                        icon = Icons.Default.Add,
                        contentDescription = stringResource(R.string.add_provider)
                    )
                }
            ) { padding ->
                if (!isLoaded) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(padding),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator()
                    }
                    return@Scaffold
                }

                // Пустой экран по центру: без провайдеров нет смысла в прокручиваемом списке.
                if (providerCards.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(padding),
                        contentAlignment = Alignment.Center
                    ) {
                        EmptyProviders(onAdd = {
                            addProviderError = null
                            showAddProvider = true
                        })
                    }
                    return@Scaffold
                }

                // Строка пинга живёт над списком: LazyColumn не гарантирует
                // пересборку items при смене состояния туннеля.
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(padding)
                ) {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 88.dp)
                    ) {
                    providerCards.forEach { provider ->
                        val nodes = nodesByProvider[provider.id].orEmpty()
                        val realIndex = providers.indexOfFirst { it.id == provider.id }
                        item(key = "provider:${provider.id}") {
                            val tvActive = LocalTvMode.current
                            ProviderCard(
                                provider = provider,
                                nodes = nodes,
                                isLocal = provider.id == LOCAL_PROVIDER_ID,
                                expanded = provider.id !in collapsedProviders,
                                activeServerId = if (isBusy) activeServerId else null,
                                isConnecting = isConnecting,
                                pings = pings,
                                isPinging = provider.id in pingingProviders,
                                isRefreshing = provider.id in refreshingProviders,
                                canMoveUp = realIndex > 0,
                                canMoveDown = realIndex >= 0 && realIndex < providers.lastIndex,
                                onToggle = {
                                    collapsedProviders = if (provider.id in collapsedProviders) {
                                        collapsedProviders - provider.id
                                    } else {
                                        collapsedProviders + provider.id
                                    }
                                },
                                onPing = { pingProvider(provider, nodes) },
                                onRefresh = { refreshProvider(provider) },
                                onPin = { togglePin(provider) },
                                onClearManual = {
                                    scope.launch {
                                        dataStoreManager.replaceProviderServers("", emptyList())
                                        AppLog.i(TAG, "[UI] ручные узлы удалены")
                                        reload()
                                    }
                                },
                                onMenuAction = { action -> handleProviderMenuAction(provider, action) },
                                onGroupClick = { server -> connectOrDisconnect(provider, server) },
                                pingTestUrl = userPingUrl,
                                onGroupSelect = { server ->
                                    val targetKey = if (provider.id == LOCAL_PROVIDER_ID || server.group.isBlank()) {
                                        server.id
                                    } else {
                                        XrayServiceManager.groupKey(provider.id, server.group)
                                    }
                                    val now = SystemClock.elapsedRealtime()
                                    // С пульта второй тап не сделаешь: на ТВ OK сразу подключает.
                                    val isDoubleTap = tvActive ||
                                        (targetKey == lastTapKey && now - lastTapAt <= TAP_WINDOW_MS)
                                    if (isDoubleTap) {
                                        lastTapKey = ""
                                        AppLog.d(TAG, "двойной тап: подключаюсь к $targetKey")
                                        val target = if (provider.id == LOCAL_PROVIDER_ID || server.group.isBlank()) {
                                            ConnectTarget.Node(server.id)
                                        } else {
                                            ConnectTarget.Group(provider.id, server.group)
                                        }
                                        if (RuntimeStatus.state.value == ConnState.CONNECTED &&
                                            RuntimeStatus.serverId.value == targetKey
                                        ) {
                                            AppLog.i(TAG, "повторное нажатие по активному подключению: отключаю")
                                            disconnect()
                                        } else {
                                            pickedTargetKey = targetKey
                                            scope.launch { dataStoreManager.savePickedTarget(targetKey) }
                                            connectTo(target)
                                        }
                                    } else {
                                        lastTapKey = targetKey
                                        lastTapAt = now
                                        pickedTargetKey = targetKey
                                        scope.launch { dataStoreManager.savePickedTarget(targetKey) }
                                    }
                                },
                                onOpenUrl = { url -> openUrl(context, url) },
                                userSortType = userSortType,
                                userPingResult = userPingResult,
                                devShowAllFeatures = devShowAll,
                                devShowDisabledProviders = devShowDisabledProviders,
                                devForceNodeList = devForceNodeList,
                                devForceProviderList = devForceProviderList,
                                devForceBanner = devForceBanner,
                                devForceUpdateButton = devForceUpdateButton,
                                autoUpdateMinutes = userAutoUpdateMinutes
                            )
                        }
                    }
                    }
                }
            }
            }
        }
    }

    if (showAddProvider) {
        ProviderUrlDialog(
            title = stringResource(R.string.add_provider),
            initialUrl = "",
            loading = isAddingProvider,
            error = addProviderError,
            onDismiss = {
                if (!isAddingProvider) {
                    showAddProvider = false
                    addProviderError = null
                }
            },
            onConfirm = { target, backup -> addProvider(target, backup) },
            onScanQr = { navController.navigate("qr-scanner") },
            onPickFile = {
                // .conf/.vpn часто приходят как application/octet-stream или без MIME — не фильтруем.
                filePicker.launch(arrayOf("*/*"))
            }
        )
    }

    changeUrlTarget?.let { target ->
        ProviderUrlDialog(
            title = stringResource(R.string.provider_url_title),
            initialUrl = target.url,
            initialBackup = target.backupUrls,
            loading = isChangingUrl,
            error = changeUrlError,
            onDismiss = {
                if (!isChangingUrl) {
                    changeUrlTarget = null
                    changeUrlError = null
                }
            },
            onConfirm = { url, backup -> changeProviderUrl(target, url, backup) }
        )
    }

    renameProviderTarget?.let { target ->
        val manualTitle = stringResource(R.string.group_manual)
        val targetNodes = nodesByProvider[target.id].orEmpty()
        val initialTitle = providerDisplayTitle(target, manualTitle, targetNodes)
        var newTitle by remember(target.id) { mutableStateOf(initialTitle) }
        AlertDialog(
            onDismissRequest = { renameProviderTarget = null },
            title = { Text(stringResource(R.string.provider_menu_rename)) },
            text = {
                OutlinedTextField(
                    value = newTitle,
                    onValueChange = { newTitle = it },
                    label = { Text(stringResource(R.string.provider_name_hint)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                TextButton(
                    enabled = newTitle.isNotBlank(),
                    onClick = {
                        val trimmed = newTitle.trim()
                        renameProviderTarget = null
                        scope.launch {
                            dataStoreManager.upsertProvider(target.copy(title = trimmed))
                            AppLog.i(TAG, "[UI] переименование подключения ${target.id}: '$trimmed'")
                            reload()
                        }
                    }
                ) {
                    Text(stringResource(R.string.save))
                }
            },
            dismissButton = {
                TextButton(onClick = { renameProviderTarget = null }) {
                    Text(stringResource(R.string.cancel))
                }
            }
        )
    }

    deleteProviderTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { deleteProviderTarget = null },
            title = { Text(stringResource(R.string.provider_menu_delete)) },
            text = {
                Text(
                    stringResource(
                        R.string.delete_provider_question,
                        target.title.ifBlank { target.url }
                    )
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    AppLog.i(TAG, "[UI] удаление провайдера: ${target.id} ${target.title}")
                    deleteProviderTarget = null
                    scope.launch {
                        dataStoreManager.deleteProvider(target.id)
                        reload()
                    }
                }) {
                    Text(
                        text = stringResource(R.string.action_delete),
                        color = MaterialTheme.colorScheme.error
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { deleteProviderTarget = null }) {
                    Text(stringResource(R.string.cancel))
                }
            }
        )
    }
    
    // BottomSheet для передачи подписки на TV
    if (showShareBottomSheet && shareTargetProvider != null) {
        ShareBottomSheet(
            provider = shareTargetProvider!!,
            onDismiss = {
                showShareBottomSheet = false
                shareTargetProvider = null
            },
            onShareByQr = {
                val target = shareTargetProvider
                showShareBottomSheet = false
                shareTargetProvider = null
                if (target != null) {
                    val payload = shareableSubscription(target, servers.filter { it.providerId == target.id })
                    if (payload.isBlank()) {
                        toast(context.getString(R.string.share_error_generic))
                    } else {
                        navController.currentBackStackEntry?.savedStateHandle?.set("qr_share_url", payload)
                        navController.navigate("qr-scanner")
                    }
                }
            },
            onShareByJson = {
                val target = shareTargetProvider
                showShareBottomSheet = false
                shareTargetProvider = null
                if (target != null) {
                    val payload = shareableSubscription(target, servers.filter { it.providerId == target.id })
                    if (payload.isBlank()) {
                        toast(context.getString(R.string.share_error_generic))
                    } else {
                        shareSubscriptionByJson(payload)
                    }
                }
            }
        )
    }
}

@Composable
private fun ConnectButton(
    isBusy: Boolean,
    isConnecting: Boolean,
    canConnect: Boolean,
    isUpdating: Boolean,
    onConnect: () -> Unit,
    onDisconnect: () -> Unit,
    modifier: Modifier = Modifier,
    height: Dp = 56.dp
) {
    if (isBusy) {
        Button(
            onClick = onDisconnect,
            enabled = !isConnecting,
            modifier = modifier
                .fillMaxWidth()
                .height(height),
            shape = RoundedCornerShape(16.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = MaterialTheme.colorScheme.error,
                contentColor = MaterialTheme.colorScheme.onError
            )
        ) {
            if (isConnecting) {
                CircularProgressIndicator(
                    modifier = Modifier.size(20.dp),
                    strokeWidth = 2.dp,
                    color = MaterialTheme.colorScheme.onError
                )
                Spacer(Modifier.width(12.dp))
            }
            Text(stringResource(if (isConnecting) R.string.connect_now else R.string.disconnect_now))
        }
    } else {
        // Пока подписка обновляется, подключение недоступно.
        GradientButton(
            text = stringResource(
                when {
                    isUpdating -> R.string.updating_subscription
                    canConnect -> R.string.connect_now
                    else -> R.string.connect_no_selection
                }
            ),
            onClick = onConnect,
            enabled = canConnect && !isUpdating,
            modifier = modifier
                .fillMaxWidth()
                .height(height)
                .tvFocus()
        )
    }
}

@Composable
private fun EmptyProviders(onAdd: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 48.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = stringResource(R.string.no_providers),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(16.dp))
        GradientButton(
            text = stringResource(R.string.add_provider),
            onClick = onAdd,
            icon = Icons.Default.Add,
            modifier = Modifier.width(260.dp).tvFocus()
        )
    }
}

private enum class ProviderMenuAction {
    CHANGE_URL,
    RENAME,
    REFRESH,
    PIN,
    MOVE_UP,
    MOVE_DOWN,
    SHARE,
    DELETE
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ProviderCard(
    provider: Provider,
    nodes: List<Server>,
    isLocal: Boolean,
    expanded: Boolean,
    activeServerId: String?,
    isConnecting: Boolean,
    pings: Map<String, Long?>,
    isPinging: Boolean,
    isRefreshing: Boolean,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    onToggle: () -> Unit,
    onPing: () -> Unit,
    onRefresh: () -> Unit,
    onPin: () -> Unit,
    onClearManual: () -> Unit,
    onMenuAction: (ProviderMenuAction) -> Unit,
    onGroupClick: (Server) -> Unit,
    onGroupSelect: (Server) -> Unit,
    onOpenUrl: (String) -> Unit,
    pingTestUrl: String = "",
    userSortType: String? = null,
    userPingResult: String? = null,
    autoUpdateMinutes: Int? = null,
    devShowAllFeatures: Boolean = false,
    devShowDisabledProviders: Boolean = false,
    devForceNodeList: Boolean = false,
    devForceProviderList: Boolean = false,
    devForceBanner: Boolean = false,
    devForceUpdateButton: Boolean = false
) {
    var menuExpanded by remember { mutableStateOf(false) }
    val manualTitle = stringResource(R.string.group_manual)
    val groupsCount = nodes.map { it.group }.distinct().size
    val disabledBySub = provider.isParamEnabled(Managed.PROXY_ENABLE) &&
        !provider.paramBool(Managed.PROXY_ENABLE)
    val hideSettings = provider.isParamEnabled(Managed.HIDE_SETTINGS) &&
        provider.paramBool(Managed.HIDE_SETTINGS) && !devShowAllFeatures
    // Подписка запретила сворачивание — шеврона нет и карточка не сворачивается.
    val collapseLocked = provider.isParamEnabled(Managed.SUBSCRIPTIONS_COLLAPSE) &&
        !provider.paramBool(Managed.SUBSCRIPTIONS_COLLAPSE)
    // Подписка закрепила провайдера — открепить нельзя.
    val pinLocked = provider.isParamEnabled(Managed.SUBSCRIPTION_PIN) &&
        provider.paramBool(Managed.SUBSCRIPTION_PIN)
    var jsonText by remember { mutableStateOf<String?>(null) }
    var jsonTitle by remember { mutableStateOf("") }
    var jsonCount by remember { mutableStateOf(0) }
    // Один тап — выбор группы, двойной — подключение.
    var selectedGroup by remember(provider.id) { mutableStateOf<String?>(null) }
    val scheme = MaterialTheme.colorScheme
    val cardShape = MaterialTheme.shapes.medium
    val cardBrush = Brush.linearGradient(
        listOf(
            scheme.surface.copy(alpha = 0.88f),
            scheme.primary.copy(alpha = 0.10f)
        )
    )

    val headerTitle = providerDisplayTitle(provider, manualTitle, nodes)
    val awgProvider = isAmneziaProvider(provider, nodes)

    jsonText?.let { config ->
        JsonConfigDialog(
            title = jsonTitle,
            text = config,
            nodeCount = jsonCount,
            onDismiss = { jsonText = null }
        )
    }

    val themeDecoration = LocalXrayTheme.current.decoration
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .background(color = scheme.surface, shape = cardShape)
            .background(brush = cardBrush, shape = cardShape)
            .then(
                if (themeDecoration != ThemeDecoration.NONE) {
                    Modifier.drawWithContent {
                        drawContent()
                        drawProviderTinsel(themeDecoration)
                    }
                } else Modifier
            ),
        shape = cardShape,
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
        colors = CardDefaults.cardColors(containerColor = Color.Transparent)
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            // Мелкая строка «обновлено 23:08 · Обновление подписки: 1 ч» — под именем,
            // между названием и кнопками, чтобы не занимать отдельную строку карточки.
            // Интервал: явный выбор пользователя, иначе — из подписки (Profile-Update-Interval).
            val interval = SettingsMerge.autoUpdateMinutes(
                autoUpdateMinutes,
                if (SettingsMerge.providerAutoUpdates(provider)) provider.updateIntervalMinutes else null
            )
            val updatedText = if (provider.updatedAt > 0) {
                stringResource(R.string.provider_updated, formatTime(provider.updatedAt))
            } else {
                stringResource(R.string.provider_never_updated)
            }
            val updateText = if (interval > 0) {
                stringResource(R.string.provider_update_line, formatInterval(interval))
            } else {
                stringResource(R.string.provider_update_line, stringResource(R.string.provider_update_manual))
            }
            // Amnezia/Wireguard из файла/QR/ключа не обновляется: показываем дату добавления без периода.
            val metaText = if (awgProvider) {
                stringResource(
                    R.string.provider_added_at,
                    if (provider.updatedAt > 0) formatDateTime(provider.updatedAt) else "—"
                )
            } else {
                "$updatedText В· $updateText"
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(enabled = !collapseLocked, onClick = onToggle)
                    .padding(start = 12.dp, top = 6.dp, bottom = 6.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (!collapseLocked) {
                    CompactIconButton(
                        onClick = onToggle,
                        icon = if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                        contentDescription = stringResource(
                            if (expanded) R.string.collapse_provider else R.string.expand_provider
                        )
                    )
                } else {
                    Spacer(modifier = Modifier.width(10.dp))
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = headerTitle,
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (!isLocal) {
                        Text(
                            text = metaText,
                            style = MaterialTheme.typography.labelSmall,
                            fontSize = 9.sp,
                            color = scheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    if (provider.description.isNotBlank()) {
                        Text(
                            text = provider.description,
                            style = MaterialTheme.typography.bodySmall,
                            color = scheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                if (!isLocal) {
                    ProviderHeaderActions(
                        provider = provider,
                        showRefresh = !awgProvider && (
                            devForceUpdateButton ||
                                !provider.featureTransmitted(Features.UPDATE_BUTTON) ||
                                provider.isFeatureEnabled(Features.UPDATE_BUTTON)
                            ),
                        isPinging = isPinging,
                        isRefreshing = isRefreshing,
                        onPing = onPing,
                        onRefresh = onRefresh,
                        onPin = onPin,
                        pinLocked = pinLocked,
                        onMenuClick = { menuExpanded = true }
                    )
                    ProviderMenu(
                        expanded = menuExpanded,
                        provider = provider,
                        canRename = awgProvider,
                        showRefresh = !awgProvider,
                        canShare = shareableSubscription(provider, nodes).isNotBlank(),
                        canMoveUp = canMoveUp,
                        canMoveDown = canMoveDown,
                        pinLocked = pinLocked,
                        onDismiss = { menuExpanded = false },
                        onAction = onMenuAction,
                        devShowAllFeatures = devShowAllFeatures
                    )
                } else {
                    var confirmClear by remember { mutableStateOf(false) }
                    CompactIconButton(
                        onClick = { confirmClear = true },
                        icon = Icons.Default.Delete,
                        contentDescription = stringResource(R.string.delete_all_nodes),
                        tint = scheme.error
                    )
                    if (confirmClear) {
                        AlertDialog(
                            onDismissRequest = { confirmClear = false },
                            title = { Text(stringResource(R.string.delete_all_nodes)) },
                            text = { Text(stringResource(R.string.delete_all_nodes_question)) },
                            confirmButton = {
                                TextButton(onClick = {
                                    confirmClear = false
                                    onClearManual()
                                }) { Text(stringResource(R.string.delete)) }
                            },
                            dismissButton = {
                                TextButton(onClick = { confirmClear = false }) {
                                    Text(stringResource(R.string.cancel))
                                }
                            }
                        )
                    }
                }
            }

            if (!isLocal) {
                ProviderTrafficBar(provider = provider, onOpenUrl = onOpenUrl)
                // subscription-refill-date: дата следующего сброса трафика (unix-время).
                val refill = provider.param(Managed.REFILL_DATE)?.toLongOrNull()
                if (refill != null && refill > 0) {
                    Text(
                        text = stringResource(R.string.traffic_refill, formatDate(refill * 1000)),
                        style = MaterialTheme.typography.labelSmall,
                        color = scheme.onSurfaceVariant,
                        modifier = Modifier.padding(start = 8.dp, top = 2.dp)
                    )
                }
            }

            // Объявление и статус — ниже полосы трафика, перед списком групп.
            val announce = provider.param(Managed.ANNOUNCE)?.let(::decodeBase64Value)
            val statusRemarks = provider.statusRemarks
            val subStatus = when {
                provider.isParamEnabled(Managed.X_HWID_LIMIT) -> R.string.sub_devices_limit
                provider.isParamEnabled(Managed.X_HWID_NOT_SUPPORTED) -> R.string.sub_hwid_missing
                provider.isParamEnabled(Managed.X_HWID_ACTIVE) -> R.string.sub_active
                else -> null
            }
            // Панель часто пишет статус в самом announce — вторую строку тогда не дублируем.
            val announceHasStatus = announce?.lowercase()?.let {
                it.contains("статус") || it.contains("status")
            } == true
            val disabledByProxyParam = provider.isParamEnabled(Managed.PROXY_ENABLE) &&
                !provider.paramBool(Managed.PROXY_ENABLE)
            if (expanded && !isLocal && ((!announce.isNullOrBlank() && provider.isParamEnabled(Managed.ANNOUNCE)) ||
                    subStatus != null || disabledByProxyParam || statusRemarks.isNotEmpty())
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 2.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    if (provider.isParamEnabled(Managed.ANNOUNCE) && !announce.isNullOrBlank()) {
                        // Подложки нет: белые буквы с тенью — читаются и на светлой теме.
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            // Белые буквы на тёмных темах; на светлых — цвет текста темы,
                            // иначе объявление сливается с фоном.
                            val lightBackground = MaterialTheme.colorScheme.background.luminance() > 0.5f
                            val announceColor =
                                if (lightBackground) MaterialTheme.colorScheme.onBackground else Color.White
                            announceLines(announce).forEach { line ->
                                Text(
                                    text = line,
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        shadow = if (lightBackground) {
                                            null
                                        } else {
                                            Shadow(
                                                color = Color.Black.copy(alpha = 0.55f),
                                                offset = Offset(0f, 1f),
                                                blurRadius = 3f
                                            )
                                        }
                                    ),
                                    color = announceColor,
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                        }
                    }
                    if (subStatus != null && !announceHasStatus) {
                        Spacer(Modifier.height(3.dp))
                        Text(
                            text = stringResource(subStatus),
                            style = MaterialTheme.typography.labelSmall,
                            color = if (subStatus == R.string.sub_active) {
                                scheme.primary
                            } else {
                                MaterialTheme.colorScheme.error
                            },
                            textAlign = TextAlign.Center
                        )
                    }
                    // Примечания панели к статусу (Remnawave custom remarks): истекла/ограничена и т.п.
                    statusRemarks.forEach { remark ->
                        Spacer(Modifier.height(3.dp))
                        Text(
                            text = remark,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.error,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    if (disabledByProxyParam) {
                        Spacer(Modifier.height(3.dp))
                        Text(
                            text = stringResource(R.string.provider_disabled_by_sub),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.error,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            }

            if (expanded && !(disabledBySub && !devShowDisabledProviders)) {
                val groupsRaw = if (
                    provider.featureTransmitted(Features.NODE_LIST) &&
                    !provider.isFeatureEnabled(Features.NODE_LIST) &&
                    !devForceNodeList
                ) emptyList() else nodes.groupBy { it.group }.toList()
                // Явный выбор пользователя важнее подписки; «without» из подписки — дефолт,
                // а не выбранный тип сортировки.
                val sortType = SettingsMerge.sortType(
                    userSortType,
                    provider.param(Managed.SUBSCRIPTIONS_SORT_TYPE)
                )
                val groups = when (sortType) {
                    SettingsMerge.SORT_ALPHABET -> groupsRaw.sortedBy { it.first.lowercase() }
                    SettingsMerge.SORT_PING -> groupsRaw.sortedBy {
                        pings[XrayServiceManager.groupKey(provider.id, it.first)] ?: Long.MAX_VALUE
                    }
                    else -> groupsRaw
                }
                // режим «иконка»: выбор пользователя важнее подписки.
                val pingAsIcon = SettingsMerge.pingResult(
                    userPingResult,
                    provider.param(Managed.PING_RESULT)?.takeIf { provider.isParamEnabled(Managed.PING_RESULT) },
                    DataStoreManager.DEFAULT_PING_RESULT
                ) == SettingsMerge.PING_RESULT_ICON
                if (groups.isEmpty()) {
                    Text(
                        text = stringResource(R.string.no_servers),
                        style = MaterialTheme.typography.bodySmall,
                        color = scheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
                    )
                } else {
                    groups.forEach { (rawGroup, groupNodes) ->
                        val groupKey = XrayServiceManager.groupKey(provider.id, rawGroup)
                        val awgNode = groupNodes.firstOrNull { it.protocol == Protocol.AmneziaWG }
                        ProviderGroupRow(
                            title = if (isLocal) {
                                MANUAL_GROUP_TITLE
                            } else if (awgNode != null) {
                                awgConnectionLabel(awgNode)
                            } else {
                                rawGroup.ifBlank { providerDisplayTitle(provider, manualTitle, nodes) }
                            },
                            description = if (awgNode != null) "" else {
                                groupNodes.firstOrNull { it.groupDescription.isNotBlank() }
                                    ?.groupDescription
                                    ?: groupNodes.firstOrNull()?.let { protocolSummary(it) }.orEmpty()
                            },
                            pingMs = pings[groupKey],
                            hasPing = pings.containsKey(groupKey),
                            pingHost = groupNodes.firstOrNull()?.address,
                            pingPort = groupNodes.firstOrNull()?.port ?: 0,
                            pingTestUrl = pingTestUrl,
                            pingAsIcon = pingAsIcon,
                            isPinging = isConnecting && activeServerId == groupKey,
                            isPingMeasuring = isPinging && !pings.containsKey(groupKey),
                            isActive = !isConnecting && activeServerId == groupKey,
                            isSelected = selectedGroup == rawGroup,
                            // Один тап — выбрать, двойной — подключить (или отключить, если уже активно).
                            onClick = {
                                selectedGroup = rawGroup
                                groupNodes.firstOrNull()?.let(onGroupSelect)
                            },
                            onDoubleClick = {
                                groupNodes.firstOrNull()?.let(onGroupClick)
                            },
                            // hide-settings=1 — панель запрещает показывать JSON конфига.
                            onShowJson = if (hideSettings) {
                                null
                            } else {
                                {
                                    jsonTitle = rawGroup.ifBlank { provider.title }
                                    jsonCount = groupNodes.size
                                    jsonText = groupConfigText(provider, rawGroup, groupNodes)
                                }
                            }
                        )
                    }
                    Spacer(Modifier.height(4.dp))
                }
            }
        }
    }
}

@Composable
private fun CompactIconButton(
    onClick: () -> Unit,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    contentDescription: String,
    tint: Color = Color.Unspecified,
    loading: Boolean = false,
    enabled: Boolean = true
) {
    val scheme = MaterialTheme.colorScheme
    Box(
        modifier = Modifier
            .tvFocus()
            .padding(horizontal = 1.dp)
            .size(38.dp)
            .clip(CircleShape)
            .background(scheme.primary.copy(alpha = 0.12f))
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        if (loading) {
            CircularProgressIndicator(
                modifier = Modifier.size(18.dp),
                strokeWidth = 2.dp
            )
        } else {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = when {
                    !enabled -> scheme.onSurfaceVariant.copy(alpha = 0.4f)
                    tint == Color.Unspecified -> scheme.primary
                    else -> tint
                },
                modifier = Modifier.size(21.dp)
            )
        }
    }
}

@Composable
private fun ProviderHeaderActions(
    provider: Provider,
    showRefresh: Boolean,
    isPinging: Boolean,
    isRefreshing: Boolean,
    onPing: () -> Unit,
    onRefresh: () -> Unit,
    onPin: () -> Unit,
    pinLocked: Boolean,
    onMenuClick: () -> Unit
) {
    // Кнопки остаются на месте во время работы: пинг можно прервать обновлением и наоборот.
    CompactIconButton(
        onClick = onPing,
        icon = Icons.Default.Speed,
        contentDescription = stringResource(R.string.ping_servers),
        loading = isPinging
    )
    if (provider.url.isNotBlank() && showRefresh) {
        CompactIconButton(
            onClick = onRefresh,
            icon = Icons.Default.Refresh,
            contentDescription = stringResource(R.string.provider_menu_refresh),
            loading = isRefreshing
        )
    }
    CompactIconButton(
        onClick = onPin,
        enabled = !pinLocked,
        icon = Icons.Default.PushPin,
        contentDescription = stringResource(
            if (provider.pinned) R.string.provider_menu_unpin else R.string.provider_menu_pin
        ),
        tint = if (provider.pinned) {
            MaterialTheme.colorScheme.primary
        } else {
            MaterialTheme.colorScheme.onSurfaceVariant
        }
    )
    CompactIconButton(
        onClick = onMenuClick,
        icon = Icons.Default.MoreVert,
        contentDescription = stringResource(R.string.more_actions)
    )
}

@Composable
private fun ProviderMenu(
    expanded: Boolean,
    provider: Provider,
    canRename: Boolean = false,
    showRefresh: Boolean = true,
    canShare: Boolean = provider.url.isNotBlank(),
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    pinLocked: Boolean = false,
    onDismiss: () -> Unit,
    onAction: (ProviderMenuAction) -> Unit,
    devShowAllFeatures: Boolean = false
) {
    DropdownMenu(expanded = expanded, onDismissRequest = onDismiss) {
        // hide-url из подписки запрещает показывать/менять адрес подписки.
        val urlHidden = provider.isParamEnabled(Managed.HIDE_URL) &&
            provider.paramBool(Managed.HIDE_URL) && !devShowAllFeatures
        if (!urlHidden) {
            DropdownMenuItem(
                text = { Text(stringResource(R.string.provider_menu_change_url)) },
                leadingIcon = { Icon(Icons.Default.Edit, contentDescription = null) },
                onClick = {
                    onDismiss()
                    onAction(ProviderMenuAction.CHANGE_URL)
                }
            )
        }
        if (canRename) {
            DropdownMenuItem(
                text = { Text(stringResource(R.string.provider_menu_rename)) },
                leadingIcon = { Icon(Icons.Default.Edit, contentDescription = null) },
                onClick = {
                    onDismiss()
                    onAction(ProviderMenuAction.RENAME)
                }
            )
        }
        if (showRefresh) {
            DropdownMenuItem(
                text = { Text(stringResource(R.string.provider_menu_refresh)) },
                leadingIcon = { Icon(Icons.Default.Refresh, contentDescription = null) },
                enabled = provider.url.isNotBlank(),
                onClick = {
                    onDismiss()
                    onAction(ProviderMenuAction.REFRESH)
                }
            )
        }
        DropdownMenuItem(
            text = {
                Text(
                    stringResource(
                        if (provider.pinned) R.string.provider_menu_unpin else R.string.provider_menu_pin
                    )
                )
            },
            leadingIcon = {
                Icon(
                    Icons.Default.PushPin,
                    contentDescription = null,
                    tint = if (provider.pinned) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    }
                )
            },
            enabled = !pinLocked,
            onClick = {
                onDismiss()
                onAction(ProviderMenuAction.PIN)
            }
        )
        DropdownMenuItem(
            text = { Text(stringResource(R.string.provider_menu_move_up)) },
            leadingIcon = { Icon(Icons.Default.ArrowUpward, contentDescription = null) },
            enabled = canMoveUp,
            onClick = {
                onDismiss()
                onAction(ProviderMenuAction.MOVE_UP)
            }
        )
        DropdownMenuItem(
            text = { Text(stringResource(R.string.provider_menu_move_down)) },
            leadingIcon = { Icon(Icons.Default.ArrowDownward, contentDescription = null) },
            enabled = canMoveDown,
            onClick = {
                onDismiss()
                onAction(ProviderMenuAction.MOVE_DOWN)
            }
        )
        DropdownMenuItem(
            text = { Text(stringResource(R.string.share_subscription)) },
            leadingIcon = { Icon(Icons.Default.Share, contentDescription = null) },
            enabled = canShare,
            onClick = {
                onDismiss()
                onAction(ProviderMenuAction.SHARE)
            }
        )
        HorizontalDivider()
        DropdownMenuItem(
            text = {
                Text(
                    stringResource(R.string.provider_menu_delete),
                    color = MaterialTheme.colorScheme.error
                )
            },
            leadingIcon = {
                Icon(
                    Icons.Default.Delete,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.error
                )
            },
            onClick = {
                onDismiss()
                onAction(ProviderMenuAction.DELETE)
            }
        )
    }
}

@Composable
private fun ProviderTrafficBar(provider: Provider, onOpenUrl: (String) -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val used = provider.used
    val total = provider.total
    val fraction = if (total > 0) (used.toFloat() / total.toFloat()).coerceIn(0f, 1f) else 0f
    val percent = if (total > 0) ((used * 100L) / total).toInt().coerceIn(0, 100) else 0

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 12.dp, end = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (provider.webPageUrl.isNotBlank()) {
            CompactIconButton(
                onClick = { onOpenUrl(provider.webPageUrl) },
                icon = Icons.Default.Send,
                contentDescription = stringResource(R.string.open_telegram)
            )
        }
        if (provider.supportUrl.isNotBlank()) {
            CompactIconButton(
                onClick = { onOpenUrl(provider.supportUrl) },
                icon = Icons.Default.SupportAgent,
                contentDescription = stringResource(R.string.open_support)
            )
        }
        Column(modifier = Modifier.weight(1f)) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(20.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(scheme.surfaceVariant.copy(alpha = 0.5f)),
                contentAlignment = Alignment.Center
            ) {
                if (total > 0) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(fraction)
                            .fillMaxHeight()
                            .background(Brush.horizontalGradient(listOf(scheme.primary, scheme.tertiary)))
                            .align(Alignment.CenterStart)
                    )
                }
                Text(
                    text = if (total > 0) {
                        stringResource(R.string.traffic_used, formatBytes(used), formatBytes(total)) +
                            " В· $percent%"
                    } else {
                        stringResource(R.string.traffic_unlimited)
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = if (total > 0) scheme.onPrimary else scheme.onSurfaceVariant,
                    maxLines = 1
                )
            }
            if (provider.expireAt > 0) {
                Spacer(Modifier.height(3.dp))
                Text(
                    text = stringResource(R.string.traffic_expires, formatDate(provider.expireAt)),
                    style = MaterialTheme.typography.labelSmall,
                    color = scheme.onSurfaceVariant
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ProviderGroupRow(
    title: String,
    description: String,
    pingMs: Long?,
    hasPing: Boolean,
    pingHost: String? = null,
    pingPort: Int = 0,
    pingTestUrl: String? = null,
    pingAsIcon: Boolean,
    isPinging: Boolean,
    isPingMeasuring: Boolean = false,
    isActive: Boolean,
    isSelected: Boolean = false,
    onClick: () -> Unit,
    onDoubleClick: (() -> Unit)? = null,
    onShowJson: (() -> Unit)? = null
) {
    val scheme = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    var pingBusy by remember { mutableStateOf(false) }
    var localPing by remember { mutableStateOf<Long?>(null) }
    val shownPing = localPing ?: pingMs
    val canPingRow = isActive && !pingHost.isNullOrBlank() && pingPort > 0
    LaunchedEffect(isActive) {
        if (!isActive) {
            localPing = null
            pingBusy = false
        }
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .tvFocus()
            .padding(horizontal = 2.dp, vertical = 1.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(
                when {
                    isActive -> scheme.primary.copy(alpha = 0.16f)
                    isSelected -> scheme.primary.copy(alpha = 0.08f)
                    else -> Color.Transparent
                }
            )
            // Один тап — выбор группы, двойной — подключение/отключение:
            // двойной тап считаем сами в onGroupSelect, чтобы combinedClickable не перехватывал второй тап.
            .combinedClickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                color = if (isActive) scheme.primary else scheme.onSurface,
                fontWeight = if (isActive) FontWeight.SemiBold else FontWeight.Normal,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (description.isNotBlank()) {
                Text(
                    text = description,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (isActive) scheme.primary.copy(alpha = 0.8f) else scheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        Spacer(Modifier.width(8.dp))
        // Кнопка живёт только у подключённой строки: пинг именно этого узла.
        if (canPingRow) {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .background(scheme.primary.copy(alpha = 0.14f))
                    .clickable(enabled = !pingBusy) {
                        pingBusy = true
                        scope.launch {
                            localPing = NetPing.tcpLatency(
                                host = pingHost!!,
                                port = pingPort,
                                timeoutMs = 5000,
                                viaTunnel = true,
                                testUrl = pingTestUrl?.ifBlank { null }
                            )
                            pingBusy = false
                        }
                    }
                    .padding(horizontal = 8.dp, vertical = 3.dp)
            ) {
                if (pingBusy) {
                    CircularProgressIndicator(modifier = Modifier.size(12.dp), strokeWidth = 2.dp)
                } else {
                    Text(
                        text = stringResource(R.string.ping_action),
                        style = MaterialTheme.typography.labelSmall,
                        color = scheme.primary
                    )
                }
            }
            Spacer(Modifier.width(6.dp))
        }
        if (isPingMeasuring && !hasPing && localPing == null) {
            CircularProgressIndicator(
                modifier = Modifier.size(14.dp),
                strokeWidth = 2.dp,
                color = scheme.primary
            )
        } else if (isPinging) {
            CircularProgressIndicator(
                modifier = Modifier.size(14.dp),
                strokeWidth = 2.dp
            )
        } else if (hasPing || localPing != null) {
            if (pingAsIcon) {
                // ping-result: icon — цветная точка вместо числа
                val color = when {
                    shownPing == null -> MaterialTheme.colorScheme.error
                    shownPing < 150 -> ConnectedColor
                    shownPing < 400 -> Color(0xFFF9C622)
                    else -> Color(0xFFE06666)
                }
                Box(
                    modifier = Modifier
                        .size(10.dp)
                        .clip(CircleShape)
                        .background(color)
                )
            } else {
                Text(
                    text = shownPing?.let { "$it мс" } ?: stringResource(R.string.ping_not_available),
                    style = MaterialTheme.typography.labelMedium,
                    color = if (isActive) scheme.primary else scheme.onSurfaceVariant
                )
            }
        }
        if (onShowJson != null) {
            Spacer(Modifier.width(6.dp))
            Box(
                modifier = Modifier
                    .size(22.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(scheme.primary.copy(alpha = if (isActive) 0.22f else 0.12f))
                    .clickable(onClick = onShowJson),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "›",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Bold,
                    color = if (isActive) scheme.primary else scheme.primary.copy(alpha = 0.85f)
                )
            }
        }
        if (isActive) {
            Spacer(Modifier.width(6.dp))
            PulseDot(color = ConnectedColor, pulsing = true, modifier = Modifier.size(8.dp))
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ProviderUrlDialog(
    title: String,
    initialUrl: String,
    loading: Boolean,
    error: String?,
    onDismiss: () -> Unit,
    onConfirm: (String, List<String>) -> Unit,
    initialBackup: List<String> = emptyList(),
    onScanQr: (() -> Unit)? = null,
    onPickFile: (() -> Unit)? = null
) {
    var url by remember { mutableStateOf(initialUrl) }
    var localError by remember { mutableStateOf<String?>(null) }
    val context = LocalContext.current

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column {
                OutlinedTextField(
                    value = url,
                    onValueChange = {
                        url = it
                        localError = null
                    },
                    label = { Text(stringResource(R.string.url_hint)) },
                    placeholder = { Text(stringResource(R.string.url_placeholder)) },
                    minLines = 2,
                    maxLines = 4,
                    enabled = !loading,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                val qrAndFileAvailable = onScanQr != null && onPickFile != null
                // На ТВ буфера обмена нет: кнопку вставки скрываем (как QR в AddSubscriptionScreen).
                if (qrAndFileAvailable || !LocalTvMode.current) {
                    Spacer(Modifier.height(12.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (!LocalTvMode.current) {
                            OutlinedButton(
                                onClick = {
                                    val clip = context.getSystemService(
                                        android.content.ClipboardManager::class.java
                                    )?.primaryClip
                                    val text = if (clip != null && clip.itemCount > 0) {
                                        clip.getItemAt(0).text?.toString()?.trim()
                                    } else {
                                        null
                                    }
                                    val link = text?.takeIf {
                                        it.startsWith("http://", ignoreCase = true) ||
                                            it.startsWith("https://", ignoreCase = true) ||
                                            it.startsWith("vpn://", ignoreCase = true)
                                    }
                                    if (link != null) {
                                        localError = null
                                        url = link
                                        onConfirm(
                                            link,
                                            initialBackup.filter { it.isNotBlank() && it != link }.distinct()
                                        )
                                    } else {
                                        localError = context.getString(R.string.error_clipboard_not_url)
                                    }
                                },
                                enabled = !loading,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(text = stringResource(R.string.paste_short))
                            }
                        }
                        if (qrAndFileAvailable) {
                            OutlinedButton(
                                onClick = onScanQr,
                                enabled = !loading,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(stringResource(R.string.qr_short))
                            }
                            OutlinedButton(
                                onClick = onPickFile,
                                enabled = !loading,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(stringResource(R.string.file_short))
                            }
                        }
                    }
                }
                val displayError = localError ?: error
                if (displayError != null) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = displayError,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
                if (loading) {
                    Spacer(Modifier.height(12.dp))
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onConfirm(
                        url.trim(),
                        initialBackup.filter { it.isNotBlank() && it != url.trim() }.distinct()
                    )
                },
                enabled = !loading && url.isNotBlank()
            ) {
                Text(stringResource(R.string.save))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !loading) {
                Text(stringResource(R.string.cancel))
            }
        }
    )
}

/**
 * JSON конфига группы для просмотра: берём конфиг панели (с балансировщиком),
 * иначе собираем из узлов группы. Форматируем для читаемости.
 */
private fun awgConnectionLabel(server: Server): String {
    val cfg = AwgConfig.parse(server.awgConfig)
    val hasObfuscation = cfg?.obfuscation?.isNotEmpty() == true ||
        Regex("(?im)^\\s*(jc|jmin|jmax|s1|s2|s3|s4|h1|h2|h3|h4|i1|i2|i3|i4|i5)\\s*=")
            .containsMatchIn(server.awgConfig)
    return if (hasObfuscation) "AmneziaWG" else "Wireguard"
}

private fun isAmneziaProvider(provider: Provider, nodes: List<Server>): Boolean =
    provider.url.trim().startsWith("vpn://", ignoreCase = true) ||
        nodes.any { it.protocol == Protocol.AmneziaWG }

/** Значение для «Поделиться»: ссылка подписки или AWG-конфиг, если ссылки нет. */
private fun shareableSubscription(provider: Provider, nodes: List<Server>): String {
    val url = provider.url.trim()
    if (TvSubscriptionShare.isShareableSubscription(url)) return url
    return nodes.filter { it.protocol == Protocol.AmneziaWG && it.awgConfig.isNotBlank() }
        .map { it.awgConfig.trim() }
        .filter { TvSubscriptionShare.isShareableSubscription(it) }
        .distinct()
        .joinToString("\n\n")
}

private fun awgTypeForProvider(provider: Provider, nodes: List<Server>): String {
    val awgNode = nodes.firstOrNull { it.providerId == provider.id && it.protocol == Protocol.AmneziaWG }
        ?: nodes.firstOrNull { it.protocol == Protocol.AmneziaWG }
    return awgNode?.let { awgConnectionLabel(it) } ?: "AmneziaWG"
}

/** Вторая строка группы, когда подписка не прислала description: «vless / hysteria / tls / JSON». */
private fun protocolSummary(server: Server): String {
    if (server.protocol == Protocol.AmneziaWG) return awgConnectionLabel(server)
    return buildList {
        add(server.protocol.name.lowercase())
        if (server.network.isNotBlank()) add(server.network.replaceFirstChar { it.uppercase() })
        if (server.tls.isNotBlank() && server.tls != "none") add(server.tls)
        if (server.streamJson.isNotBlank()) add("JSON")
    }.joinToString(" / ")
}

private fun groupConfigText(provider: Provider, group: String, nodes: List<Server>): String {
    // AmneziaWG: в конфиг ядра не превращается, показываем исходный .conf узла.
    nodes.firstOrNull { it.group == group && it.protocol == Protocol.AmneziaWG && it.awgConfig.isNotBlank() }
        ?.let { return it.awgConfig }
    val raw = provider.rawConfigs[group] ?: runCatching {
        XrayCore.buildGroupConfig(group, nodes.filter { it.group == group })
    }.getOrElse { return "{}" }
    return runCatching {
        val element = kotlinx.serialization.json.Json.parseToJsonElement(raw)
        kotlinx.serialization.json.Json { prettyPrint = true }.encodeToString(
            kotlinx.serialization.json.JsonElement.serializer(),
            element
        )
    }.getOrDefault(raw)
}

@Composable
private fun JsonConfigDialog(
    title: String,
    text: String,
    nodeCount: Int,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    // Свой Dialog, а не AlertDialog: платформенная ширина (~280dp) не вмещает три подписи
    // в строку (кнопки переносятся, «Поделиться» рвётся на две строки) и обрезает
    // моноширинные строки конфига.
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier.fillMaxWidth(0.94f),
            color = MaterialTheme.colorScheme.surface,
            shape = RoundedCornerShape(24.dp),
            tonalElevation = 6.dp
        ) {
            Column(modifier = Modifier.padding(20.dp)) {
                Text(
                    text = stringResource(R.string.json_config_title),
                    style = MaterialTheme.typography.headlineSmall
                )
                Text(
                    text = stringResource(R.string.json_config_subtitle, title, nodeCount, text.length),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(12.dp))
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .heightIn(max = 360.dp)
                            .verticalScroll(rememberScrollState())
                            .horizontalScroll(rememberScrollState())
                            .padding(10.dp)
                    ) {
                        Text(
                            text = text,
                            softWrap = false,
                            style = MaterialTheme.typography.bodySmall.copy(
                                fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace
                            )
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(onClick = onDismiss) {
                        Text(stringResource(R.string.close), maxLines = 1, softWrap = false)
                    }
                    TextButton(
                        onClick = {
                            context.getSystemService(android.content.ClipboardManager::class.java)
                                ?.setPrimaryClip(android.content.ClipData.newPlainText("xray", text))
                            Toast.makeText(context, R.string.json_copied, Toast.LENGTH_SHORT).show()
                        }
                    ) {
                        Text(stringResource(R.string.json_copy), maxLines = 1, softWrap = false)
                    }
                    TextButton(
                        onClick = {
                            val intent = Intent(Intent.ACTION_SEND).apply {
                                type = "text/plain"
                                putExtra(Intent.EXTRA_TEXT, text)
                            }
                            context.startActivity(Intent.createChooser(intent, null))
                        }
                    ) {
                        Text(stringResource(R.string.json_share), maxLines = 1, softWrap = false)
                    }
                }
            }
        }
    }
}

/** Значения вида `base64:...` из подписки декодируем, остальное отдаём как есть. */
private fun decodeBase64Value(raw: String): String {
    val text = if (raw.startsWith("base64:", ignoreCase = true)) {
        runCatching {
            String(android.util.Base64.decode(raw.substringAfter(':'), android.util.Base64.DEFAULT))
        }.getOrDefault(raw)
    } else {
        raw
    }
    return text.replace("\r", " ").replace("\n", " ").trim()
}

/**
 * Объявление из подписки приходит одной строкой — разбиваем на строки:
 * вступление, пункты 1./2./3. и «Статус подписки: …» каждое на своей строке.
 */
internal fun announceLines(raw: String): List<String> {
    val text = raw.replace("\r", " ").replace("\n", " ").trim()
    if (text.isEmpty()) return emptyList()
    // «Статус подписки…» — отдельной строкой.
    val statusSplit = text.split(Regex("(?=💎\\s*Статус подписки)|(?<=\\S)\\s+(?=Статус подписки)"))
    return statusSplit.flatMap { part ->
        // Нумерованные пункты — каждый с новой строки.
        part.split(Regex("\\s+(?=\\d+\\.\\s)"))
    }.map { it.trim() }.filter { it.isNotEmpty() }
        .fold(mutableListOf<String>()) { acc, line ->
            // Эмодзи-разделитель мог остаться отдельной строкой — приклеиваем к следующей.
            val prev = acc.lastOrNull()
            if (prev != null && (prev == "💎" || prev.endsWith(" 💎"))) {
                acc[acc.lastIndex] = "$prev $line"
            } else {
                acc.add(line)
            }
            acc
        }
}

private fun formatBytes(bytes: Long): String {
    return when {
        bytes < 1024 -> "$bytes B"
        bytes < 1024 * 1024 -> String.format(Locale.US, "%.1f KB", bytes / 1024.0)
        bytes < 1024L * 1024 * 1024 -> String.format(Locale.US, "%.1f MB", bytes / (1024.0 * 1024))
        else -> String.format(Locale.US, "%.2f GB", bytes / (1024.0 * 1024 * 1024))
    }
}

private fun formatTime(millis: Long): String =
    SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(millis))

private fun formatDateTime(millis: Long): String =
    SimpleDateFormat("dd.MM.yyyy HH:mm", Locale.getDefault()).format(Date(millis))

/** Период автообновления для шапки: «1 ч», «30 мин», «2 ч 30 мин». */
private fun formatInterval(minutes: Int): String {
    if (minutes < 60) return "$minutes мин"
    val hours = minutes / 60
    val rest = minutes % 60
    return if (rest == 0) "$hours ч" else "$hours ч $rest мин"
}

private fun formatDate(millis: Long): String =
    SimpleDateFormat("dd.MM.yyyy", Locale.getDefault()).format(Date(millis))

/**
 * BottomSheet для передачи подписки на TV.
 * Показывает два варианта: по QR-коду и по JSON-файлу.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ShareBottomSheet(
    provider: Provider,
    onDismiss: () -> Unit,
    onShareByQr: () -> Unit,
    onShareByJson: () -> Unit
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = false)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp, vertical = 16.dp)
        ) {
            Text(
                text = stringResource(R.string.share_subscription_title),
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.onSurface
            )
            
            Spacer(modifier = Modifier.height(8.dp))
            
            Text(
                text = stringResource(R.string.share_subscription_subtitle),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            
            Spacer(modifier = Modifier.height(24.dp))
            
            // Опция 1: Передача по QR-коду
            ShareOptionItem(
                icon = Icons.Default.QrCode,
                title = stringResource(R.string.share_by_qr),
                onClick = onShareByQr
            )
            
            Spacer(modifier = Modifier.height(12.dp))
            
            // Опция 2: Передача по JSON-файлу
            ShareOptionItem(
                icon = Icons.Default.Description,
                title = stringResource(R.string.share_by_json),
                onClick = onShareByJson
            )
        }
    }
}

/**
 * Элемент BottomSheet для опции передачи.
 */
@Composable
private fun ShareOptionItem(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceVariant,
        tonalElevation = 2.dp
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = icon,
                contentDescription = title,
                modifier = Modifier.size(24.dp),
                tint = MaterialTheme.colorScheme.primary
            )
            
            Spacer(modifier = Modifier.width(16.dp))
            
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

private fun providerDisplayTitle(provider: Provider, manualTitle: String, nodes: List<Server> = emptyList()): String {
    if (provider.id == LOCAL_PROVIDER_ID) return manualTitle
    val isVpnKey = provider.url.trim().startsWith("vpn://", ignoreCase = true)
    val rawTitle = provider.title.trim()
    if (rawTitle.isNotBlank()) return rawTitle
    if (isVpnKey) return awgTypeForProvider(provider, nodes)
    return provider.url.substringAfter("://", provider.url).substringBefore('/').ifBlank { manualTitle }
}

private fun tvGroupAvatar(title: String): String {
    val chars = title.trim().take(2).uppercase()
    return chars.ifBlank { "•" }
}

/** Убирает эмодзи-флаги (пары региональных индикаторов) из отображаемого названия. */
internal fun tvStripFlags(title: String): String {
    val sb = StringBuilder(title.length)
    title.codePoints().forEach { cp ->
        if (cp !in 0x1F1E6..0x1F1FF) sb.appendCodePoint(cp)
    }
    return sb.toString().replace(Regex("\\s+"), " ").trim()
}

private val TvCountryFlags = mapOf(
    "russia" to "🇷🇺", "россия" to "🇷🇺", "ni" to "🇳🇱", "netherlands" to "🇳🇱", "нидерланды" to "🇳🇱", "голландия" to "🇳🇱",
    "germany" to "🇩🇪", "германия" to "🇩🇪", "finland" to "🇫🇮", "финляндия" to "🇫🇮",
    "usa" to "🇺🇸", "united states" to "🇺🇸", "сша" to "🇺🇸", "america" to "🇺🇸",
    "uk" to "🇬🇧", "great britain" to "🇬🇧", "united kingdom" to "🇬🇧", "англия" to "🇬🇧", "великобритания" to "🇬🇧",
    "france" to "🇫🇷", "франция" to "🇫🇷", "italy" to "🇮🇹", "италия" to "🇮🇹", "spain" to "🇪🇸", "испания" to "🇪🇸",
    "turkey" to "🇹🇷", "турция" to "🇹🇷", "sweden" to "🇸🇪", "швеция" to "🇸🇪", "norway" to "🇳🇴", "норвегия" to "🇳🇴",
    "denmark" to "🇩🇰", "дания" to "🇩🇰", "switzerland" to "🇨🇭", "швейцария" to "🇨🇭",
    "austria" to "🇦🇹", "австрия" to "🇦🇹", "czech" to "🇨🇿", "чехия" to "🇨🇿", "romania" to "🇷🇴", "румыния" to "🇷🇴",
    "ukraine" to "🇺🇦", "украина" to "🇺🇦", "kazakhstan" to "🇰🇿", "казахстан" to "🇰🇿",
    "poland" to "🇵🇱", "польша" to "🇵🇱", "japan" to "🇯🇵", "япония" to "🇯🇵",
    "korea" to "🇰🇷", "корея" to "🇰🇷", "china" to "🇨🇳", "китай" to "🇨🇳", "singapore" to "🇸🇬", "сингапур" to "🇸🇬",
    "hong kong" to "🇭🇰", "гонконг" to "🇭🇰", "india" to "🇮🇳", "индия" to "🇮🇳", "canada" to "🇨🇦", "канада" to "🇨🇦",
    "brazil" to "🇧🇷", "бразилия" to "🇧🇷", "australia" to "🇦🇺", "австралия" to "🇦🇺",
    "latvia" to "🇱🇻", "латвия" to "🇱🇻", "lithuania" to "🇱🇹", "литва" to "🇱🇹", "estonia" to "🇪🇪", "эстония" to "🇪🇪",
    "moldova" to "🇲🇩", "молдова" to "🇲🇩", "belarus" to "🇧🇾", "беларусь" to "🇧🇾",
    "georgia" to "🇬🇪", "грузия" to "🇬🇪", "armenia" to "🇦🇲", "армения" to "🇦🇲", "israel" to "🇮🇱", "израиль" to "🇮🇱",
    "uae" to "🇦🇪", "оаэ" to "🇦🇪", "эмираты" to "🇦🇪", "serbia" to "🇷🇸", "сербия" to "🇷🇸",
    "bulgaria" to "🇧🇬", "болгария" to "🇧🇬", "hungary" to "🇭🇺", "венгрия" to "🇭🇺", "greece" to "🇬🇷", "греция" to "🇬🇷",
    "portugal" to "🇵🇹", "португалия" to "🇵🇹", "ireland" to "🇮🇪", "ирландия" to "🇮🇪",
    "belgium" to "🇧🇪", "бельгия" to "🇧🇪", "luxembourg" to "🇱🇺", "люксембург" to "🇱🇺",
    "iceland" to "🇮🇸", "исландия" to "🇮🇸", "mexico" to "🇲🇽", "мексика" to "🇲🇽",
    "argentina" to "🇦🇷", "аргентина" to "🇦🇷", "chile" to "🇨🇱", "чили" to "🇨🇱",
    "vietnam" to "🇻🇳", "вьетнам" to "🇻🇳", "thailand" to "🇹🇭", "таиланд" to "🇹🇭",
    "indonesia" to "🇮🇩", "индонезия" to "🇮🇩", "malaysia" to "🇲🇾", "малайзия" to "🇲🇾",
    "philippines" to "🇵🇭", "филиппины" to "🇵🇭", "taiwan" to "🇹🇼", "тайвань" to "🇹🇼",
    "new zealand" to "🇳🇿", "новая зеландия" to "🇳🇿", "south africa" to "🇿🇦", "юар" to "🇿🇦"
)

/** Флаг из названия сервера/группы: сначала эмодзи-флаг в названии, иначе по названию страны. */
private fun tvGroupFlag(title: String): String? {
    val chars = title.codePoints().toArray()
    for (i in 0 until chars.size - 1) {
        if (chars[i] in 0x1F1E6..0x1F1FF && chars[i + 1] in 0x1F1E6..0x1F1FF) {
            return String(chars, i, 2)
        }
    }
    val lower = title.lowercase()
    val tokens = lower.split(Regex("[^\\p{L}]+")).filter { it.isNotBlank() }
    // Сначала точные слова (Poland, Германия, USA…), затем словосочетания (Great Britain, United States…).
    for (token in tokens) {
        TvCountryFlags[token]?.let { return it }
    }
    return TvCountryFlags.entries
        .filter { it.key.contains(' ') }
        .firstOrNull { (name, _) -> Regex("(^|[^\\p{L}])$name([^\\p{L}]|$)").containsMatchIn(lower) }
        ?.value
}

private val TvAvatarPalette = listOf(
    Color(0xFFE08A00),
    Color(0xFF37474F),
    Color(0xFF1976D2),
    Color(0xFF5E35B1),
    Color(0xFF00796B),
    Color(0xFFC2185B),
    Color(0xFF00838F),
    Color(0xFF6D4C41)
)

private fun tvProviderGroups(
    provider: Provider,
    nodes: List<Server>,
    pings: Map<String, Long?>,
    userSortType: String?,
    devShowDisabledProviders: Boolean,
    devForceNodeList: Boolean
): List<Pair<String, List<Server>>> {
    val disabledBySub = provider.isParamEnabled(Managed.PROXY_ENABLE) &&
        !provider.paramBool(Managed.PROXY_ENABLE)
    if (disabledBySub && !devShowDisabledProviders) return emptyList()
    val groupsRaw = if (
        provider.featureTransmitted(Features.NODE_LIST) &&
        !provider.isFeatureEnabled(Features.NODE_LIST) &&
        !devForceNodeList
    ) emptyList() else nodes.groupBy { it.group }.toList()
    val sortType = SettingsMerge.sortType(
        userSortType,
        provider.param(Managed.SUBSCRIPTIONS_SORT_TYPE)
    )
    return when (sortType) {
        SettingsMerge.SORT_ALPHABET -> groupsRaw.sortedBy { it.first.lowercase() }
        SettingsMerge.SORT_PING -> groupsRaw.sortedBy {
            pings[XrayServiceManager.groupKey(provider.id, it.first)] ?: Long.MAX_VALUE
        }
        else -> groupsRaw
    }
}

/** Главный экран ТВ, вариант «Две колонки». Все размеры считаются от доступной области. */
@Composable
private fun TvMainScreen(
    providerCards: List<Provider>,
    providers: List<Provider>,
    nodesByProvider: Map<String, List<Server>>,
    pings: Map<String, Long?>,
    statusSubtitle: String,
    manualTitle: String,
    isBusy: Boolean,
    isConnecting: Boolean,
    hideConnectButton: Boolean,
    activeServerId: String?,
    pickedTargetKey: String,
    userSortType: String?,
    userPingResult: String?,
    devShowAllFeatures: Boolean,
    devShowDisabledProviders: Boolean,
    devForceNodeList: Boolean,
    pingingProviders: Set<String>,
    pingTestUrl: String?,
    onPingProvider: (Provider) -> Unit,
    onConnect: () -> Unit,
    onDisconnect: () -> Unit,
    onGroupClick: (Provider, Server) -> Unit,
    onMenuAction: (Provider, ProviderMenuAction) -> Unit,
    onAddProvider: () -> Unit,
    onQr: () -> Unit,
    onSettings: () -> Unit,
    onOpenUrl: (String) -> Unit,
    toastMessage: String?
) {
    var selectedProviderId by remember { mutableStateOf<String?>(null) }
    val selectedProvider = providerCards.firstOrNull { it.id == selectedProviderId }
        ?: providerCards.firstOrNull()
    val selectedNodes = selectedProvider?.let { nodesByProvider[it.id] }.orEmpty()
    var menuOpen by remember { mutableStateOf(false) }
    val initialFocus = remember { FocusRequester() }
    val announceText = selectedProvider
        ?.takeIf { it.id != LOCAL_PROVIDER_ID && it.isParamEnabled(Managed.ANNOUNCE) }
        ?.param(Managed.ANNOUNCE)
        ?.let(::decodeBase64Value)
        ?.takeIf { it.isNotBlank() }
    val subStatus = selectedProvider?.takeIf { it.id != LOCAL_PROVIDER_ID }?.let { p ->
        when {
            p.isParamEnabled(Managed.X_HWID_LIMIT) -> R.string.sub_devices_limit
            p.isParamEnabled(Managed.X_HWID_NOT_SUPPORTED) -> R.string.sub_hwid_missing
            p.isParamEnabled(Managed.X_HWID_ACTIVE) -> R.string.sub_active
            else -> null
        }
    }
    val disabledByProxyParam = selectedProvider?.let {
        it.id != LOCAL_PROVIDER_ID && it.isParamEnabled(Managed.PROXY_ENABLE) &&
            !it.paramBool(Managed.PROXY_ENABLE)
    } == true
    val statusRemarks = selectedProvider?.takeIf { it.id != LOCAL_PROVIDER_ID }?.statusRemarks.orEmpty()
    val context = LocalContext.current
    val runtimeState by RuntimeStatus.state.collectAsState()
    val updateState by UpdateManager.state.collectAsState()
    val autoUpdateEnabled = UpdateManager.isAutoCheckEnabled(context)
    var dismissedUpdateVersion by remember { mutableStateOf(TvUpdateDismissed.version) }
    val pendingUpdateVersion = updateState.version?.takeIf { version ->
        autoUpdateEnabled &&
            (updateState.phase == UpdateManager.Phase.READY ||
                updateState.phase == UpdateManager.Phase.DOWNLOADING) &&
            dismissedUpdateVersion != version
    }

    LaunchedEffect(Unit) {
        repeat(20) {
            delay(100)
            val ok = runCatching { initialFocus.requestFocus(); true }.getOrDefault(false)
            if (ok) return@LaunchedEffect
        }
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .onPreviewKeyEvent { event ->
                if (event.type == KeyEventType.KeyDown && event.key == Key.Menu && selectedProvider != null) {
                    menuOpen = true
                    true
                } else {
                    false
                }
            }
    ) {
        val scale = minOf(maxWidth.value / 1280f, maxHeight.value / 720f).coerceIn(0.7f, 2f)
        fun d(v: Float) = (v * scale).dp

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = d(34f), vertical = d(18f))
        ) {
            TvHeader(
                scale = scale,
                isBusy = isBusy,
                isConnecting = isConnecting,
                hideConnectButton = hideConnectButton,
                statusSubtitle = statusSubtitle,
                onConnect = onConnect,
                onDisconnect = onDisconnect,
                onQr = onQr,
                onSettings = onSettings,
                provider = selectedProvider,
                onOpenUrl = onOpenUrl,
                announce = announceText,
                subStatus = subStatus,
                disabledByProxyParam = disabledByProxyParam,
                statusRemarks = statusRemarks
            )
            Spacer(Modifier.height(d(10f)))
            Row(
                modifier = Modifier.fillMaxWidth().weight(1f),
                horizontalArrangement = Arrangement.spacedBy(d(16f))
            ) {
                TvProviderColumn(
                    modifier = Modifier.weight(0.29f).fillMaxHeight(),
                    scale = scale,
                    providerCards = providerCards,
                    nodesByProvider = nodesByProvider,
                    selectedProvider = selectedProvider,
                    manualTitle = manualTitle,
                    onSelect = { provider ->
                        selectedProviderId = provider.id
                        menuOpen = false
                    },
                    onOpenMenu = { provider ->
                        selectedProviderId = provider.id
                        menuOpen = true
                    },
                    onAddProvider = onAddProvider,
                    pingingProviders = pingingProviders,
                    onPingProvider = onPingProvider
                )
                TvServerColumn(
                    modifier = Modifier.weight(0.71f).fillMaxHeight(),
                    scale = scale,
                    provider = selectedProvider,
                    nodes = selectedNodes,
                    providers = providers,
                    manualTitle = manualTitle,
                    pings = pings,
                    isBusy = isBusy,
                    isConnecting = isConnecting,
                    connState = runtimeState,
                    activeServerId = activeServerId,
                    pickedTargetKey = pickedTargetKey,
                    userSortType = userSortType,
                    userPingResult = userPingResult,
                    devShowAllFeatures = devShowAllFeatures,
                    devShowDisabledProviders = devShowDisabledProviders,
                    devForceNodeList = devForceNodeList,
                    pingingProviders = pingingProviders,
                    pingTestUrl = pingTestUrl,
                    onPingProvider = onPingProvider,
                    initialFocus = initialFocus,
                    onSelect = onGroupClick,
                    menuOpen = menuOpen,
                    onDismissMenu = { menuOpen = false },
                    onMenuAction = onMenuAction
                )
            }
            Spacer(Modifier.height(d(6f)))
            TvFooter(
                scale = scale,
                isBusy = isBusy,
                actionsEnabled = selectedProvider != null,
                onActions = { if (selectedProvider != null) menuOpen = true }
            )
        }
        if (toastMessage != null) {
            TvToast(
                message = toastMessage,
                scale = scale,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(horizontal = d(34f))
                    .padding(bottom = d(56f))
            )
        }
        if (pendingUpdateVersion != null) {
            TvUpdateDialog(
                scale = scale,
                state = updateState,
                version = pendingUpdateVersion,
                onDismiss = {
                    TvUpdateDismissed.version = pendingUpdateVersion
                    dismissedUpdateVersion = pendingUpdateVersion
                },
                onDownload = { UpdateManager.downloadNow(context) },
                onInstall = { path -> UpdateManager.installDownloaded(context, File(path)) }
            )
        }
    }
}

/** Версия, которую пользователь отложил в ТВ-блоке обновления (до следующего запуска или новой версии). */
private object TvUpdateDismissed {
    var version: String? = null
}

/** ТВ-модалка о доступном обновлении: тёмная карточка поверх затемнённого фона, управление пультом. */
@Composable
private fun TvUpdateDialog(
    scale: Float,
    state: UpdateManager.State,
    version: String,
    onDismiss: () -> Unit,
    onDownload: () -> Unit,
    onInstall: (String) -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    fun d(v: Float) = (v * scale).dp
    fun f(v: Float) = (v * scale).sp
    val cardShape = RoundedCornerShape(d(22f))
    val pillShape = RoundedCornerShape(50)
    val isDownloading = state.phase == UpdateManager.Phase.DOWNLOADING
    val readyPath = state.readyPath
    val primaryLabel = stringResource(
        if (readyPath != null) R.string.update_install_now else R.string.update_download
    )
    val titleColor = Color(0xFFF6F2FF)
    val bodyColor = Color(0xFFC7BFE0)
    val onAccent = if (scheme.primary.luminance() > 0.5f) Color(0xFF1A132E) else Color.White
    val primaryFocus = remember { FocusRequester() }
    val laterFocus = remember { FocusRequester() }

    // Начальный фокус — на основной кнопке; во время загрузки основная недоступна, фокус уходит на «Позже».
    LaunchedEffect(isDownloading) {
        val target = if (isDownloading) laterFocus else primaryFocus
        repeat(20) {
            delay(50)
            val ok = runCatching { target.requestFocus(); true }.getOrDefault(false)
            if (ok) return@LaunchedEffect
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            dismissOnBackPress = true,
            dismissOnClickOutside = false,
            usePlatformDefaultWidth = false
        )
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.62f)),
            contentAlignment = Alignment.Center
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth(0.6f)
                    .widthIn(max = d(820f))
                    .clip(cardShape)
                    .background(Color(0xFF1B1730))
                    .border(d(1.5f), scheme.primary.copy(alpha = 0.55f), cardShape)
                    .padding(horizontal = d(34f), vertical = d(28f))
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(d(62f))
                            .clip(CircleShape)
                            .background(scheme.primary),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.FileDownload,
                            contentDescription = null,
                            tint = onAccent,
                            modifier = Modifier.size(d(30f))
                        )
                    }
                    Spacer(Modifier.width(d(20f)))
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.update_title),
                            fontSize = f(30f),
                            lineHeight = f(36f),
                            fontWeight = FontWeight.Bold,
                            color = titleColor,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(Modifier.height(d(4f)))
                        Text(
                            text = if (readyPath != null) {
                                stringResource(R.string.update_text, version)
                            } else {
                                stringResource(R.string.update_status_available, version)
                            },
                            fontSize = f(17f),
                            lineHeight = f(23f),
                            color = bodyColor,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Spacer(Modifier.height(d(18f)))
                Box(Modifier.padding(start = d(82f))) {
                    Box(
                        modifier = Modifier
                            .clip(pillShape)
                            .background(Color.White.copy(alpha = 0.04f))
                            .border(d(1f), scheme.primary.copy(alpha = 0.65f), pillShape)
                            .padding(horizontal = d(18f), vertical = d(8f))
                    ) {
                        Text(
                            text = "${BuildConfig.VERSION_NAME}  →  $version",
                            fontSize = f(16f),
                            fontWeight = FontWeight.SemiBold,
                            color = Color(0xFFE2DAF7),
                            maxLines = 1
                        )
                    }
                }
                Spacer(Modifier.height(d(20f)))
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(d(1f))
                        .background(Color.White.copy(alpha = 0.14f))
                )
                Spacer(Modifier.height(d(16f)))
                Text(
                    text = stringResource(R.string.tv_update_recommend),
                    fontSize = f(16f),
                    color = bodyColor
                )
                Spacer(Modifier.height(d(14f)))
                if (isDownloading) {
                    val progress = state.progress.coerceIn(0f, 1f)
                    LinearProgressIndicator(
                        progress = { progress },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(d(6f))
                            .clip(RoundedCornerShape(50)),
                        color = scheme.primary,
                        trackColor = Color(0xFF383152)
                    )
                    Spacer(Modifier.height(d(6f)))
                    Text(
                        text = stringResource(R.string.tv_update_progress, (progress * 100).toInt()),
                        fontSize = f(13f),
                        color = bodyColor
                    )
                    Spacer(Modifier.height(d(10f)))
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (!isDownloading) {
                            TvKeyHint("OK", primaryLabel, scale)
                            Spacer(Modifier.width(d(10f)))
                        }
                        TvKeyHint("Back", stringResource(R.string.update_later), scale)
                    }
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(d(10f)),
                        modifier = Modifier.tvFocusGroup()
                    ) {
                        Button(
                            onClick = onDismiss,
                            shape = pillShape,
                            border = BorderStroke(d(1.5f), Color(0xFF6B6390)),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = Color.Transparent,
                                contentColor = Color(0xFFEDE8FB)
                            ),
                            contentPadding = PaddingValues(horizontal = d(22f), vertical = 0.dp),
                            modifier = Modifier
                                .height(d(48f))
                                .focusRequester(laterFocus)
                                .tvFocus(shape = pillShape, scale = 1.05f)
                        ) {
                            Text(
                                text = stringResource(R.string.update_later),
                                fontSize = f(16f),
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1
                            )
                        }
                        Button(
                            onClick = {
                                if (readyPath != null) onInstall(readyPath) else onDownload()
                            },
                            enabled = !isDownloading,
                            shape = pillShape,
                            border = BorderStroke(d(1.5f), Color(0xFFD9CCFF)),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = scheme.primary,
                                contentColor = onAccent,
                                disabledContainerColor = scheme.primary.copy(alpha = 0.35f),
                                disabledContentColor = Color(0xFFB9B1D2)
                            ),
                            contentPadding = PaddingValues(horizontal = d(24f), vertical = 0.dp),
                            modifier = Modifier
                                .height(d(48f))
                                .focusRequester(primaryFocus)
                                .tvFocus(shape = pillShape, scale = 1.05f)
                        ) {
                            Text(
                                text = primaryLabel,
                                fontSize = f(16f),
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TvKeyHint(key: String, label: String, scale: Float) {
    fun d(v: Float) = (v * scale).dp
    fun f(v: Float) = (v * scale).sp
    val chipShape = RoundedCornerShape(d(6f))
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier
                .clip(chipShape)
                .border(d(1f), Color(0xFF5B5378), chipShape)
                .padding(horizontal = d(5f), vertical = d(2f))
        ) {
            Text(
                text = key,
                fontSize = f(11f),
                fontWeight = FontWeight.SemiBold,
                color = Color(0xFFDCD4F3),
                maxLines = 1
            )
        }
        Spacer(Modifier.width(d(5f)))
        Text(
            text = label,
            fontSize = f(12f),
            color = Color(0xFFAFA7C9),
            maxLines = 1
        )
    }
}

/** Всплывающее уведомление ТВ-экрана: крупное, контрастное, выше футера и с отступами от краёв. */
@Composable
private fun TvToast(
    message: String,
    scale: Float,
    modifier: Modifier = Modifier
) {
    val scheme = MaterialTheme.colorScheme
    fun d(v: Float) = (v * scale).dp
    fun f(v: Float) = (v * scale).sp
    val shape = RoundedCornerShape(d(14f))
    Box(
        modifier = modifier
            .widthIn(max = d(720f))
            .clip(shape)
            .background(scheme.surface.copy(alpha = 0.96f))
            .border(d(1.5f), scheme.primary.copy(alpha = 0.8f), shape)
            .padding(horizontal = d(28f), vertical = d(14f)),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = message,
            fontSize = f(17f),
            lineHeight = f(23f),
            fontWeight = FontWeight.SemiBold,
            color = scheme.onSurface,
            textAlign = TextAlign.Center,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun TvHeader(
    scale: Float,
    isBusy: Boolean,
    isConnecting: Boolean,
    hideConnectButton: Boolean,
    statusSubtitle: String,
    onConnect: () -> Unit,
    onDisconnect: () -> Unit,
    onQr: () -> Unit,
    onSettings: () -> Unit,
    provider: Provider?,
    onOpenUrl: (String) -> Unit,
    announce: String?,
    subStatus: Int?,
    disabledByProxyParam: Boolean,
    statusRemarks: List<String>
) {
    val scheme = MaterialTheme.colorScheme
    fun d(v: Float) = (v * scale).dp
    fun f(v: Float) = (v * scale).sp
    val statusShape = RoundedCornerShape(d(12f))
    val hasAnnounce = announce != null || subStatus != null || disabledByProxyParam || statusRemarks.isNotEmpty()
    // Шапка: слева статус, по центру объявление (с уровня иконок/статуса), справа QR и настройки.
    Row(
        modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min),
        verticalAlignment = Alignment.Top
    ) {
        Row(
            modifier = Modifier
                .widthIn(max = d(310f))
                .tvFocus(shape = statusShape, scale = 1.015f)
                .clip(statusShape)
                .clickable(enabled = !hideConnectButton) {
                    if (isBusy) onDisconnect() else onConnect()
                }
                .padding(horizontal = d(8f), vertical = d(2f)),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (isConnecting) {
                CircularProgressIndicator(
                    modifier = Modifier.size(d(15f)),
                    strokeWidth = d(2f),
                    color = ConnectedColor
                )
            } else {
                Box(
                    modifier = Modifier
                        .size(d(15f))
                        .clip(CircleShape)
                        .background(
                            if (isBusy) ConnectedColor else scheme.onSurfaceVariant.copy(alpha = 0.5f)
                        )
                )
            }
            Spacer(Modifier.width(d(10f)))
            Column(modifier = Modifier.widthIn(max = d(250f))) {
                Text(
                    text = stringResource(
                        when {
                            isConnecting -> R.string.connecting
                            isBusy -> R.string.connected
                            else -> R.string.disconnected
                        }
                    ),
                    fontSize = f(22f),
                    fontWeight = FontWeight.Bold,
                    color = scheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (statusSubtitle.isNotBlank()) {
                    Text(
                        text = statusSubtitle,
                        fontSize = f(12f),
                        color = scheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
        if (hasAnnounce) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = d(16f))
            ) {
                TvAnnouncement(
                    scale = scale,
                    announce = announce,
                    subStatus = subStatus,
                    disabledByProxyParam = disabledByProxyParam,
                    statusRemarks = statusRemarks
                )
            }
        } else {
            Spacer(Modifier.weight(1f))
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            val webPageUrl = provider?.webPageUrl.orEmpty()
            val supportUrl = provider?.supportUrl.orEmpty()
            if (webPageUrl.isNotBlank()) {
                TvHeaderButton(
                    scale = scale,
                    icon = Icons.Default.Send,
                    contentDescription = stringResource(R.string.open_telegram),
                    onClick = { onOpenUrl(webPageUrl) }
                )
                Spacer(Modifier.width(d(10f)))
            }
            if (supportUrl.isNotBlank()) {
                TvHeaderButton(
                    scale = scale,
                    icon = Icons.Default.SupportAgent,
                    contentDescription = stringResource(R.string.open_support),
                    onClick = { onOpenUrl(supportUrl) }
                )
                Spacer(Modifier.width(d(10f)))
            }
            TvHeaderButton(
                scale = scale,
                icon = Icons.Default.QrCode,
                contentDescription = stringResource(R.string.share_subscription_title),
                onClick = onQr
            )
            Spacer(Modifier.width(d(10f)))
            TvHeaderButton(
                scale = scale,
                icon = Icons.Default.Settings,
                contentDescription = stringResource(R.string.settings_title),
                onClick = onSettings
            )
        }
    }
}

/** Объявление провайдера в шапке на уровне статуса и кнопок — как в обычном режиме (ProviderCard). */
@Composable
private fun TvAnnouncement(
    scale: Float,
    announce: String?,
    subStatus: Int?,
    disabledByProxyParam: Boolean,
    statusRemarks: List<String>
) {
    val scheme = MaterialTheme.colorScheme
    fun f(v: Float) = (v * scale).sp
    fun dd(v: Float) = (v * scale).dp
    val lightBackground = scheme.background.luminance() > 0.5f
    val announceColor = if (lightBackground) scheme.onBackground else Color.White
    val announceHasStatus = announce?.lowercase()?.let {
        it.contains("статус") || it.contains("status")
    } == true
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = dd(8f)),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        if (announce != null) {
            announceLines(announce).forEach { line ->
                Text(
                    text = line,
                    fontSize = f(11f),
                    lineHeight = f(14f),
                    color = announceColor,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.fillMaxWidth(),
                    style = MaterialTheme.typography.labelSmall.copy(
                        shadow = if (lightBackground) {
                            null
                        } else {
                            Shadow(
                                color = Color.Black.copy(alpha = 0.55f),
                                offset = Offset(0f, 1f),
                                blurRadius = 3f
                            )
                        }
                    )
                )
            }
        }
        if (subStatus != null && !announceHasStatus) {
            Text(
                text = stringResource(subStatus),
                fontSize = f(10.5f),
                color = if (subStatus == R.string.sub_active) scheme.primary else scheme.error,
                textAlign = TextAlign.Center
            )
        }
        // Примечания панели к статусу (Remnawave custom remarks).
        statusRemarks.forEach { remark ->
            Text(
                text = remark,
                fontSize = f(10.5f),
                color = scheme.error,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.fillMaxWidth()
            )
        }
        if (disabledByProxyParam) {
            Text(
                text = stringResource(R.string.provider_disabled_by_sub),
                fontSize = f(10.5f),
                color = scheme.error,
                textAlign = TextAlign.Center
            )
        }
    }
}

@Composable
private fun TvHeaderButton(
    scale: Float,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    contentDescription: String,
    onClick: () -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    fun d(v: Float) = (v * scale).dp
    val shape = RoundedCornerShape(d(12f))
    Box(
        modifier = Modifier
            .size(d(84f))
            .tvFocus(shape = shape, scale = 1.05f)
            .clip(shape)
            .background(scheme.surface.copy(alpha = 0.85f))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = scheme.onSurface,
            modifier = Modifier.size(d(48f))
        )
    }
}

@Composable
private fun TvProviderColumn(
    modifier: Modifier,
    scale: Float,
    providerCards: List<Provider>,
    nodesByProvider: Map<String, List<Server>>,
    selectedProvider: Provider?,
    manualTitle: String,
    onSelect: (Provider) -> Unit,
    onOpenMenu: (Provider) -> Unit,
    onAddProvider: () -> Unit,
    pingingProviders: Set<String>,
    onPingProvider: (Provider) -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    fun d(v: Float) = (v * scale).dp
    fun f(v: Float) = (v * scale).sp
    val cardShape = RoundedCornerShape(d(20f))
    Column(
        modifier = modifier
            .clip(cardShape)
            .background(scheme.surface.copy(alpha = 0.72f))
            .padding(d(14f))
    ) {
        Text(
            text = stringResource(R.string.tv_providers_title),
            fontSize = f(11.5f),
            fontWeight = FontWeight.Bold,
            letterSpacing = (0.8f * scale).sp,
            color = scheme.primary,
            modifier = Modifier.padding(start = d(6f), bottom = d(8f))
        )
        LazyColumn(
            modifier = Modifier.fillMaxWidth().weight(1f),
            verticalArrangement = Arrangement.spacedBy(d(9f))
        ) {
            items(providerCards, key = { it.id }) { provider ->
                val providerNodes = nodesByProvider[provider.id].orEmpty()
                val awgProvider = isAmneziaProvider(provider, providerNodes)
                // Кол-во узлов в колонке провайдеров не показываем — только время обновления/добавления.
                val meta = if (provider.id == LOCAL_PROVIDER_ID) {
                    ""
                } else if (awgProvider) {
                    stringResource(
                        R.string.provider_added_at,
                        if (provider.updatedAt > 0) formatDateTime(provider.updatedAt) else "—"
                    )
                } else if (provider.updatedAt > 0) {
                    stringResource(R.string.tv_provider_updated, formatTime(provider.updatedAt))
                } else {
                    stringResource(R.string.provider_never_updated)
                }
                TvProviderRow(
                    scale = scale,
                    title = providerDisplayTitle(provider, manualTitle, providerNodes),
                    meta = meta,
                    isSelected = provider.id == selectedProvider?.id,
                    isPinging = provider.id in pingingProviders,
                    onClick = { onSelect(provider) },
                    onMenu = { onOpenMenu(provider) },
                    onPing = { onPingProvider(provider) }
                )
            }
        }
        Spacer(Modifier.height(d(10f)))
        val addShape = RoundedCornerShape(d(14f))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .tvFocus(shape = addShape, scale = 1.02f)
                .clip(addShape)
                .background(scheme.surface.copy(alpha = 0.55f))
                .border(d(1f), scheme.primary.copy(alpha = 0.5f), addShape)
                .clickable(onClick = onAddProvider)
                .padding(horizontal = d(10f), vertical = d(9f)),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(d(32f))
                    .clip(CircleShape)
                    .background(scheme.primary.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.Add,
                    contentDescription = null,
                    tint = scheme.primary,
                    modifier = Modifier.size(d(18f))
                )
            }
            Spacer(Modifier.width(d(10f)))
            Text(
                text = stringResource(R.string.add_provider),
                fontSize = f(14f),
                fontWeight = FontWeight.SemiBold,
                color = scheme.primary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Spacer(Modifier.height(d(10f)))
        Text(
            text = stringResource(R.string.tv_providers_hint),
            fontSize = f(10f),
            lineHeight = f(14f),
            color = scheme.onSurfaceVariant
        )
    }
}

@Composable
private fun TvProviderRow(
    scale: Float,
    title: String,
    meta: String,
    isSelected: Boolean,
    isPinging: Boolean,
    onClick: () -> Unit,
    onMenu: () -> Unit,
    onPing: () -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    fun d(v: Float) = (v * scale).dp
    fun f(v: Float) = (v * scale).sp
    val shape = RoundedCornerShape(d(14f))
    val menuShape = RoundedCornerShape(d(9f))
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .tvFocus(shape = shape, scale = 1.02f)
            .clip(shape)
            .background(
                if (isSelected) scheme.primary.copy(alpha = 0.10f)
                else scheme.surface.copy(alpha = 0.55f)
            )
            .border(
                width = if (isSelected) d(2f) else d(1f),
                color = if (isSelected) scheme.primary else scheme.outlineVariant.copy(alpha = 0.45f),
                shape = shape
            )
            .clickable(onClick = onClick)
            .padding(horizontal = d(9f), vertical = d(8f)),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(d(32f))
                .clip(CircleShape)
                .background(
                    if (isSelected) scheme.primary.copy(alpha = 0.22f)
                    else scheme.onSurfaceVariant.copy(alpha = 0.18f)
                ),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = tvGroupAvatar(title),
                fontSize = f(11.5f),
                fontWeight = FontWeight.Bold,
                color = if (isSelected) scheme.primary else scheme.onSurface,
                maxLines = 1
            )
        }
        Spacer(Modifier.width(d(9f)))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                fontSize = f(14.5f),
                fontWeight = FontWeight.SemiBold,
                color = scheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = meta,
                fontSize = f(10f),
                color = scheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Spacer(Modifier.width(d(4f)))
        // Общий пинг провайдера: как кнопка Speed в шапке карточки обычного режима.
        Box(
            modifier = Modifier
                .size(d(30f))
                .tvFocus(shape = menuShape, scale = 1.08f)
                .clip(menuShape)
                .clickable(onClick = onPing),
            contentAlignment = Alignment.Center
        ) {
            if (isPinging) {
                CircularProgressIndicator(
                    modifier = Modifier.size(d(16f)),
                    strokeWidth = d(2f),
                    color = scheme.primary
                )
            } else {
                Icon(
                    imageVector = Icons.Default.Speed,
                    contentDescription = stringResource(R.string.ping_servers),
                    tint = scheme.primary,
                    modifier = Modifier.size(d(18f))
                )
            }
        }
        Spacer(Modifier.width(d(2f)))
        Box(
            modifier = Modifier
                .size(d(30f))
                .tvFocus(shape = menuShape, scale = 1.08f)
                .clip(menuShape)
                .clickable(onClick = onMenu),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Default.MoreVert,
                contentDescription = stringResource(R.string.more_actions),
                tint = scheme.onSurfaceVariant,
                modifier = Modifier.size(d(18f))
            )
        }
    }
}

@Composable
private fun TvServerColumn(
    modifier: Modifier,
    scale: Float,
    provider: Provider?,
    nodes: List<Server>,
    providers: List<Provider>,
    manualTitle: String,
    pings: Map<String, Long?>,
    isBusy: Boolean,
    isConnecting: Boolean,
    connState: ConnState,
    activeServerId: String?,
    pickedTargetKey: String,
    userSortType: String?,
    userPingResult: String?,
    devShowAllFeatures: Boolean,
    devShowDisabledProviders: Boolean,
    devForceNodeList: Boolean,
    pingingProviders: Set<String>,
    pingTestUrl: String?,
    onPingProvider: (Provider) -> Unit,
    initialFocus: FocusRequester,
    onSelect: (Provider, Server) -> Unit,
    menuOpen: Boolean,
    onDismissMenu: () -> Unit,
    onMenuAction: (Provider, ProviderMenuAction) -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    fun d(v: Float) = (v * scale).dp
    fun f(v: Float) = (v * scale).sp
    val cardShape = RoundedCornerShape(d(20f))
    Column(
        modifier = modifier
            .clip(cardShape)
            .background(scheme.surface.copy(alpha = 0.72f))
            .padding(d(14f))
    ) {
        if (provider == null) {
            Text(
                text = stringResource(R.string.no_servers),
                fontSize = f(13f),
                color = scheme.onSurfaceVariant,
                modifier = Modifier.padding(d(8f))
            )
            return@Column
        }
        val disabledBySub = provider.isParamEnabled(Managed.PROXY_ENABLE) &&
            !provider.paramBool(Managed.PROXY_ENABLE)
        val hiddenBySub = disabledBySub && !devShowDisabledProviders
        val groups = tvProviderGroups(
            provider, nodes, pings, userSortType, devShowDisabledProviders, devForceNodeList
        )
        val realIndex = providers.indexOfFirst { it.id == provider.id }
        val pinLocked = provider.isParamEnabled(Managed.SUBSCRIPTION_PIN) &&
            provider.paramBool(Managed.SUBSCRIPTION_PIN)
        val pingAsIcon = SettingsMerge.pingResult(
            userPingResult,
            provider.param(Managed.PING_RESULT)?.takeIf { provider.isParamEnabled(Managed.PING_RESULT) },
            DataStoreManager.DEFAULT_PING_RESULT
        ) == SettingsMerge.PING_RESULT_ICON
        fun groupKeyOf(rawGroup: String) = XrayServiceManager.groupKey(provider.id, rawGroup)
        fun targetKeyOf(rawGroup: String, groupNodes: List<Server>): String =
            if (provider.id == LOCAL_PROVIDER_ID || rawGroup.isBlank()) {
                groupNodes.firstOrNull()?.id.orEmpty()
            } else {
                groupKeyOf(rawGroup)
            }
        fun isRowActive(rawGroup: String, groupNodes: List<Server>): Boolean {
            val key = groupKeyOf(rawGroup)
            val target = targetKeyOf(rawGroup, groupNodes)
            return activeServerId == key || activeServerId == target
        }
        fun isRowPicked(rawGroup: String, groupNodes: List<Server>): Boolean {
            val key = groupKeyOf(rawGroup)
            val target = targetKeyOf(rawGroup, groupNodes)
            return pickedTargetKey == key || pickedTargetKey == target
        }
        val currentKey = if (isBusy) activeServerId else pickedTargetKey.ifBlank { activeServerId }
        val selectedEntry = groups.firstOrNull { (raw, gn) ->
            isRowActive(raw, gn) || isRowPicked(raw, gn) ||
                targetKeyOf(raw, gn) == currentKey || groupKeyOf(raw) == currentKey
        }
        val bestGroup = groups
            .mapNotNull { (raw, gn) ->
                val ms = pings[groupKeyOf(raw)] ?: gn.firstOrNull()?.let { pings[it.id] }
                if (ms != null && gn.isNotEmpty()) Triple(raw, gn, ms) else null
            }
            .minByOrNull { it.third }
        // Пункта «Авто» в TV-списке нет (его нет в подписке): фокус — на выбранной
        // строке, иначе на лучшей по пингу, иначе на первой группе.
        val focusEntry = selectedEntry
            ?: bestGroup?.let { it.first to it.second }
            ?: groups.firstOrNull()
        val focusKey = focusEntry?.let { (raw, gn) ->
            if (provider.id == LOCAL_PROVIDER_ID || raw.isBlank()) targetKeyOf(raw, gn) else groupKeyOf(raw)
        }.orEmpty()

        if (menuOpen) {
            val awgProvider = isAmneziaProvider(provider, nodes)
            ProviderMenu(
                expanded = true,
                provider = provider,
                canRename = awgProvider,
                showRefresh = !awgProvider,
                canShare = shareableSubscription(provider, nodes).isNotBlank(),
                canMoveUp = realIndex > 0,
                canMoveDown = realIndex in 0 until providers.lastIndex,
                pinLocked = pinLocked,
                onDismiss = onDismissMenu,
                onAction = { action -> onMenuAction(provider, action) },
                devShowAllFeatures = devShowAllFeatures
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = d(4f), vertical = d(2f)),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = stringResource(R.string.tv_servers_groups_title),
                fontSize = f(18f),
                fontWeight = FontWeight.Bold,
                color = scheme.onSurface,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.width(d(10f)))
            // Общий пинг выбранного провайдера (как Speed в шапке карточки обычного режима).
            val pingShape = RoundedCornerShape(d(10f))
            Box(
                modifier = Modifier
                    .size(d(32f))
                    .tvFocus(shape = pingShape, scale = 1.08f)
                    .clip(pingShape)
                    .clickable { onPingProvider(provider) },
                contentAlignment = Alignment.Center
            ) {
                if (provider.id in pingingProviders) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(d(17f)),
                        strokeWidth = d(2f),
                        color = scheme.primary
                    )
                } else {
                    Icon(
                        imageVector = Icons.Default.Speed,
                        contentDescription = stringResource(R.string.ping_servers),
                        tint = scheme.primary,
                        modifier = Modifier.size(d(20f))
                    )
                }
            }
        }
        Spacer(Modifier.height(d(8f)))
        LazyColumn(
            modifier = Modifier.fillMaxWidth().weight(1f),
            verticalArrangement = Arrangement.spacedBy(d(8f))
        ) {
            if (groups.isEmpty()) {
                item(key = "empty") {
                    Text(
                        text = stringResource(
                            if (hiddenBySub) R.string.provider_disabled_by_sub else R.string.no_servers
                        ),
                        fontSize = f(13f),
                        color = if (hiddenBySub) scheme.error else scheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = d(8f), vertical = d(12f))
                    )
                }
            }
            items(groups, key = { it.first }) { (rawGroup, groupNodes) ->
                val groupKey = groupKeyOf(rawGroup)
                val targetKey = targetKeyOf(rawGroup, groupNodes)
                val awgNode = groupNodes.firstOrNull { it.protocol == Protocol.AmneziaWG }
                val title = if (provider.id == LOCAL_PROVIDER_ID) {
                    MANUAL_GROUP_TITLE
                } else if (awgNode != null) {
                    awgConnectionLabel(awgNode)
                } else {
                    rawGroup.ifBlank { providerDisplayTitle(provider, manualTitle, nodes) }
                }
                val description = if (awgNode != null) "" else {
                    groupNodes.firstOrNull { it.groupDescription.isNotBlank() }?.groupDescription
                        ?: groupNodes.firstOrNull()?.let { protocolSummary(it) }.orEmpty()
                }
                val subtitle = description.ifBlank {
                    stringResource(R.string.tv_group_nodes, groupNodes.size)
                }
                val pingValue = pings[groupKey] ?: if (targetKey != groupKey) pings[targetKey] else null
                val hasPing = pings.containsKey(groupKey) ||
                    (targetKey != groupKey && pings.containsKey(targetKey))
                val rowActive = isRowActive(rawGroup, groupNodes)
                val rowPicked = isRowPicked(rawGroup, groupNodes)
                val isActive = isBusy && !isConnecting && rowActive
                val isConnectingRow = isConnecting && rowActive
                val isErrorRow = connState == ConnState.ERROR && rowActive
                val isSelected = !isBusy && rowPicked
                val rowFocusKey = if (provider.id == LOCAL_PROVIDER_ID || rawGroup.isBlank()) {
                    targetKey
                } else {
                    groupKey
                }
                val first = groupNodes.firstOrNull()
                val flag = tvGroupFlag(title)
                val displayTitle = if (flag != null) tvStripFlags(title).ifBlank { title } else title
                TvServerRow(
                    scale = scale,
                    title = displayTitle,
                    subtitle = subtitle,
                    avatar = flag ?: tvGroupAvatar(title),
                    avatarIsFlag = flag != null,
                    avatarColor = TvAvatarPalette[
                        (title.hashCode() and 0x7fffffff) % TvAvatarPalette.size
                    ],
                    isStar = false,
                    pingValue = pingValue,
                    showPing = hasPing,
                    pingAsIcon = pingAsIcon,
                    isPingMeasuring = provider.id in pingingProviders && !hasPing,
                    isActive = isActive,
                    isConnecting = isConnectingRow,
                    isError = isErrorRow,
                    isSelected = isSelected,
                    isInitialFocus = rowFocusKey == focusKey,
                    focusRequester = initialFocus,
                    pingHost = first?.address,
                    pingPort = first?.port ?: 0,
                    pingTestUrl = pingTestUrl,
                    onClick = { if (first != null) onSelect(provider, first) }
                )
            }
        }
    }
}

@Composable
private fun TvServerRow(
    scale: Float,
    title: String,
    subtitle: String,
    avatar: String,
    avatarIsFlag: Boolean = false,
    avatarColor: Color,
    isStar: Boolean,
    pingValue: Long?,
    showPing: Boolean,
    pingAsIcon: Boolean,
    isPingMeasuring: Boolean = false,
    isActive: Boolean,
    isConnecting: Boolean,
    isError: Boolean,
    isSelected: Boolean,
    isInitialFocus: Boolean,
    focusRequester: FocusRequester,
    pingHost: String? = null,
    pingPort: Int = 0,
    pingTestUrl: String? = null,
    onClick: () -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    val pingScope = rememberCoroutineScope()
    var pingBusy by remember { mutableStateOf(false) }
    var localPing by remember { mutableStateOf<Long?>(null) }
    val shownPing = localPing ?: pingValue
    val hasPingNow = showPing || localPing != null
    // Пинг строки — как в обычном режиме: по первому узлу группы через туннель.
    val canPing = !pingHost.isNullOrBlank() && pingPort > 0
    fun d(v: Float) = (v * scale).dp
    fun f(v: Float) = (v * scale).sp
    val shape = RoundedCornerShape(d(14f))
    val highlighted = isActive || isSelected
    val dark = scheme.background.luminance() < 0.5f
    val pingColor = when {
        shownPing == null -> scheme.onSurfaceVariant
        shownPing < 150 -> if (dark) Color(0xFF7BD88F) else Color(0xFF1B7F3B)
        shownPing < 400 -> if (dark) Color(0xFFF3C64E) else Color(0xFF8A6D00)
        else -> if (dark) Color(0xFFF08A85) else Color(0xFFB3261E)
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (isInitialFocus) Modifier.focusRequester(focusRequester) else Modifier)
            .tvFocus(shape = shape, scale = 1.015f)
            .clip(shape)
            .background(
                when {
                    isActive -> scheme.primary.copy(alpha = 0.14f)
                    isSelected -> scheme.primary.copy(alpha = 0.08f)
                    else -> scheme.surface.copy(alpha = 0.6f)
                }
            )
            .border(
                width = if (highlighted) d(2f) else d(1f),
                color = if (highlighted) scheme.primary else scheme.outlineVariant.copy(alpha = 0.40f),
                shape = shape
            )
            .clickable(onClick = onClick)
            .padding(horizontal = d(12f), vertical = d(8f)),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(d(34f)),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = avatar,
                fontSize = if (avatarIsFlag) f(24f) else if (isStar) f(16f) else f(14f),
                fontWeight = if (avatarIsFlag) FontWeight.Normal else FontWeight.Bold,
                color = if (avatarIsFlag) Color.Unspecified else avatarColor,
                maxLines = 1
            )
        }
        Spacer(Modifier.width(d(11f)))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                fontSize = f(15f),
                fontWeight = if (highlighted) FontWeight.Bold else FontWeight.SemiBold,
                color = if (isActive) scheme.primary else scheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = subtitle,
                fontSize = f(10.5f),
                color = if (isActive) scheme.primary.copy(alpha = 0.8f) else scheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Spacer(Modifier.width(d(8f)))
        if (canPing) {
            val chipShape = RoundedCornerShape(d(999f))
            Box(
                modifier = Modifier
                    .tvFocus(shape = chipShape, scale = 1.06f)
                    .clip(chipShape)
                    .background(scheme.primary.copy(alpha = 0.14f))
                    .clickable(enabled = !pingBusy) {
                        pingBusy = true
                        pingScope.launch {
                            localPing = NetPing.tcpLatency(
                                host = pingHost!!,
                                port = pingPort,
                                timeoutMs = 5000,
                                viaTunnel = true,
                                testUrl = pingTestUrl?.ifBlank { null }
                            )
                            pingBusy = false
                        }
                    }
                    .padding(horizontal = d(8f), vertical = d(4f)),
                contentAlignment = Alignment.Center
            ) {
                if (pingBusy) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(d(12f)),
                        strokeWidth = d(2f),
                        color = scheme.primary
                    )
                } else {
                    Text(
                        text = stringResource(R.string.ping_action),
                        fontSize = f(10f),
                        fontWeight = FontWeight.Medium,
                        color = scheme.primary,
                        maxLines = 1
                    )
                }
            }
            Spacer(Modifier.width(d(6f)))
        }
        when {
            isConnecting -> {
                CircularProgressIndicator(
                    modifier = Modifier.size(d(16f)),
                    strokeWidth = d(2f),
                    color = scheme.primary
                )
            }
            isPingMeasuring && !showPing -> {
                CircularProgressIndicator(
                    modifier = Modifier.size(d(16f)),
                    strokeWidth = d(2f),
                    color = scheme.primary
                )
            }
            isActive || isError -> {
                if (hasPingNow) {
                    TvPingPill(
                        scale = scale,
                        pingValue = shownPing,
                        pingColor = pingColor
                    )
                    Spacer(Modifier.width(d(8f)))
                }
                val okColor = if (dark) Color(0xFF2E9E5B) else Color(0xFF1B7F3B)
                val errColor = if (dark) Color(0xFFD64545) else Color(0xFFB3261E)
                Box(
                    modifier = Modifier
                        .size(d(24f))
                        .clip(CircleShape)
                        .background(if (isError) errColor else okColor),
                    contentAlignment = Alignment.Center
                ) {
                    if (isError) {
                        Text(
                            text = "✕",
                            fontSize = f(13f),
                            fontWeight = FontWeight.Bold,
                            color = Color.White,
                            maxLines = 1
                        )
                    }
                }
            }
            else -> {
                if (hasPingNow) {
                    if (pingAsIcon) {
                        Box(
                            modifier = Modifier
                                .size(d(10f))
                                .clip(CircleShape)
                                .background(pingColor)
                        )
                    } else {
                        TvPingPill(
                            scale = scale,
                            pingValue = shownPing,
                            pingColor = pingColor
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TvPingPill(
    scale: Float,
    pingValue: Long?,
    pingColor: Color
) {
    fun d(v: Float) = (v * scale).dp
    fun f(v: Float) = (v * scale).sp
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(d(999f)))
            .background(pingColor.copy(alpha = 0.18f))
            .padding(horizontal = d(10f), vertical = d(3f)),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = pingValue?.let { "$it мс" } ?: stringResource(R.string.ping_not_available),
            fontSize = f(10.5f),
            fontWeight = FontWeight.Medium,
            color = pingColor,
            maxLines = 1
        )
    }
}

@Composable
private fun TvFooter(
    scale: Float,
    isBusy: Boolean,
    actionsEnabled: Boolean,
    onActions: () -> Unit
) {
    fun d(v: Float) = (v * scale).dp
    val okColor = if (isBusy) MaterialTheme.colorScheme.error else Color.Unspecified
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        TvKeyHint(
            scale = scale,
            key = stringResource(R.string.tv_footer_ok),
            label = stringResource(
                if (isBusy) R.string.tv_footer_disconnect else R.string.tv_footer_connect
            ),
            color = okColor
        )
        Spacer(Modifier.width(d(18f)))
        TvKeyHint(scale, "◀▶", stringResource(R.string.tv_footer_columns))
        Spacer(Modifier.width(d(18f)))
        TvKeyHint(
            scale = scale,
            key = "≡",
            label = stringResource(R.string.tv_footer_actions),
            onClick = if (actionsEnabled) onActions else null
        )
    }
}

@Composable
private fun TvKeyHint(
    scale: Float,
    key: String,
    label: String,
    color: Color = Color.Unspecified,
    onClick: (() -> Unit)? = null
) {
    val scheme = MaterialTheme.colorScheme
    val accent = if (color == Color.Unspecified) scheme.primary else color
    fun d(v: Float) = (v * scale).dp
    fun f(v: Float) = (v * scale).sp
    val shape = RoundedCornerShape(d(8f))
    Row(
        modifier = Modifier.then(
            if (onClick != null) {
                Modifier
                    .tvFocus(shape = shape, scale = 1.04f)
                    .clip(shape)
                    .clickable(onClick = onClick)
                    .padding(horizontal = d(4f), vertical = d(2f))
            } else {
                Modifier.padding(horizontal = d(4f), vertical = d(2f))
            }
        ),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .clip(shape)
                .background(accent.copy(alpha = 0.08f))
                .border(d(1f), accent.copy(alpha = 0.45f), shape)
                .padding(horizontal = d(8f), vertical = d(3f)),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = key,
                fontSize = f(10.5f),
                fontWeight = FontWeight.Bold,
                color = accent,
                maxLines = 1
            )
        }
        Spacer(Modifier.width(d(6f)))
        Text(
            text = label,
            fontSize = f(11.5f),
            color = if (color == Color.Unspecified) scheme.onSurfaceVariant else accent,
            maxLines = 1
        )
    }
}
