package com.xrayclient.app.ui.screens

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.net.VpnService
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import android.os.SystemClock
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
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
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Send
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.SupportAgent
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.luminance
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.repeatOnLifecycle
import androidx.navigation.NavController
import androidx.navigation.compose.currentBackStackEntryAsState
import com.xrayclient.app.R
import com.xrayclient.app.core.ConnState
import com.xrayclient.app.core.FastPing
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
import kotlinx.coroutines.withTimeoutOrNull
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

private const val TAG = "ServerList"

/** Пинг при запуске выполняется один раз за жизнь процесса, а не на каждое открытие экрана. */
private var startupPingDone = false

/** Бюджеты пинга: одна группа и весь список целиком. */
private const val PING_BUDGET_MS = 2_800L
private const val PING_RETRY_MS = 1_500L
private const val PING_SERIAL_BUDGET_MS = 9_000L
private const val PING_MEASURE_GUARD_MS = 6_000L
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

/** Цель подключения с главного экрана: узел или группа (балансировщик подписки). */
private sealed interface ConnectTarget {
    data class Node(val serverId: String) : ConnectTarget
    data class Group(val providerId: String, val group: String) : ConnectTarget
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ServerListScreen(navController: NavController, mainTextColor: Int? = null) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val dataStoreManager = remember { DataStoreManager(context.applicationContext) }
    val subscriptionManager = remember { SubscriptionManager(context.applicationContext) }

    var servers by remember { mutableStateOf<List<Server>>(emptyList()) }
    var providers by remember { mutableStateOf<List<Provider>>(emptyList()) }
    var lastServerId by remember { mutableStateOf<String?>(null) }
    var isLoaded by remember { mutableStateOf(false) }

    var collapsedProviders by remember { mutableStateOf<Set<String>>(emptySet()) }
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

    // Цель для кнопки «Подключиться»: активная группа/узел -> прошлая цель -> первый узел.
    val connectTarget = remember(activeServerId, lastServerId, pickedTargetKey, servers, providers, devShowDisabledProviders) {
        // proxy-enable: подписка может запретить использование провайдера целиком.
        val blocked = if (devShowDisabledProviders) emptySet() else providers.filter {
            it.isParamEnabled(Managed.PROXY_ENABLE) && !it.paramBool(Managed.PROXY_ENABLE)
        }.map { it.id }.toSet()
        val usable = servers.filter { it.providerId !in blocked }

        fun groupTarget(id: String?): ConnectTarget? {
            if (id == null || !id.startsWith("group:")) return null
            val rest = id.removePrefix("group:")
            val separator = rest.indexOf('|')
            if (separator <= 0) return null
            val providerId = rest.substring(0, separator)
            val group = rest.substring(separator + 1)
            if (providerId in blocked) return null
            if (group.isBlank()) {
                // группа без имени — балансировщика нет, подключаемся к первому узлу провайдера
                return usable.firstOrNull { it.providerId == providerId }
                    ?.let { ConnectTarget.Node(it.id) }
            }
            val known = providers.any { it.id == providerId } &&
                usable.any { it.providerId == providerId && it.group == group }
            return if (known) ConnectTarget.Group(providerId, group) else null
        }

        fun nodeTarget(id: String?): ConnectTarget? =
            usable.firstOrNull { it.id == id }?.let { ConnectTarget.Node(it.id) }

        // Выбор пользователя важнее «последнего» и «первого попавшегося».
        groupTarget(pickedTargetKey) ?: nodeTarget(pickedTargetKey)
            ?: groupTarget(activeServerId) ?: nodeTarget(activeServerId)
            ?: groupTarget(lastServerId) ?: nodeTarget(lastServerId)
            ?: usable.firstOrNull()?.let { ConnectTarget.Node(it.id) }
    }

    val isBusy = runtimeState == ConnState.CONNECTED || runtimeState == ConnState.CONNECTING
    val isConnecting = runtimeState == ConnState.CONNECTING

    fun toast(message: String) = Toast.makeText(context, message, Toast.LENGTH_SHORT).show()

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
            if (parsed.isEmpty()) {
                AppLog.w(TAG, "[UI] подписка не разобрана: узлов 0, skipped=${subscriptionManager.skippedCount}")
                null
            } else {
                val provider = meta.toProvider(url, previous)
                    .copy(backupUrls = (meta.backupUrls + backupUrls).distinct())
                val savedId = dataStoreManager.upsertProvider(provider)
                dataStoreManager.replaceProviderServers(
                    savedId,
                    parsed.map { it.copy(providerId = savedId) }
                )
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
                addProviderError = context.getString(R.string.provider_refresh_failed)
            } else {
                showAddProvider = false
                reload()
                toast(context.getString(R.string.provider_refreshed, count))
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
        if (body.startsWith("http://", true) || body.startsWith("https://", true)) {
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
                    toast(context.getString(R.string.provider_refreshed, parsed.size))
                }
            } catch (e: Exception) {
                AppLog.e(TAG, "[UI] ошибка импорта «$title»", e)
                addProviderError = context.getString(R.string.provider_refresh_failed)
            } finally {
                isAddingProvider = false
            }
        }
    }

    // Результат QR-сканера возвращается через savedStateHandle этого экрана.
    val currentEntry by navController.currentBackStackEntryAsState()
    LaunchedEffect(currentEntry) {
        val handle = currentEntry?.savedStateHandle ?: return@LaunchedEffect
        val scanned = handle.get<String>("qr_result")
        if (!scanned.isNullOrBlank()) {
            handle.remove<String>("qr_result")
            AppLog.i(TAG, "[UI] QR вернул значение длиной ${scanned.length}")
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
        val targets = providers.filter { SettingsMerge.providerAutoUpdates(it) && it.url.isNotBlank() }
        if (targets.isEmpty()) return@LaunchedEffect
        val userMinutes = userAutoUpdateMinutes
        val userSet = userMinutes != null && userMinutes > 0
        AppLog.i(TAG, "[AUTO] автообновление каждые $interval мин (источник=${if (userSet) "настройки" else "подписка"})")
        // Только пока экран на переднем плане: в фоне не будим сеть и не тратим батарею.
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                delay(interval * 60_000L)
                targets.forEach { provider ->
                    if (provider.url.isNotBlank() && SettingsMerge.providerAutoUpdates(provider)) {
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

    // пинг представителей групп: берём первый узел каждой группы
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
        val representatives = nodes.groupBy { it.group }.toList()
        // ping-type из подписки применяется, только если пользователь не выбрал тип в настройках.
        val method = SettingsMerge.pingMethod(
            userPingMethod,
            provider.param(Managed.PING_TYPE),
            DataStoreManager.DEFAULT_PING_METHOD
        )
        val timeoutSeconds = userPingTimeout.toIntOrNull()?.coerceIn(5, 15) ?: 5
        val timeoutMs = timeoutSeconds * 1000
        val testUrl = userPingUrl.ifBlank { null }
        // Double — два замера и минимум; KeepAlive — один.
        val attempts = if (userPingViaProxy == "double") 2 else 1
        val tunnelUp = RuntimeStatus.state.value == ConnState.CONNECTED
        val isViaProxy = method == "proxy-head" || method == "proxy-get"
        AppLog.i(
            TAG,
            "[UI] пинг групп провайдера ${provider.id}: групп=${representatives.size}, " +
                "узлов=${nodes.size}, тип=$method, тайм-аут=${timeoutSeconds}с, " +
                "замеров=$attempts, туннель поднят=$tunnelUp"
        )
        val job = scope.launch {
            pingingProviders = pingingProviders + provider.id
            try {
                val results = java.util.concurrent.ConcurrentHashMap<String, Long>()
                suspend fun measure(group: String, server: Server, socksPort: Int = 10809): Long? = when (method) {
                    "icmp" -> icmpLatency(server.address, timeoutSeconds)
                    "tunnel" -> bestOf(attempts) {
                        NetPing.tcpLatency(
                            server.address,
                            server.port,
                            timeoutMs = timeoutMs,
                            viaTunnel = tunnelUp,
                            testUrl = testUrl
                        )
                    }
                    "tcp" -> NetPing.tcpLatency(
                        server.address,
                        server.port,
                        timeoutMs = timeoutMs
                    )
                    else -> {
                        val config = provider.rawConfigs[group]
                            ?: runCatching {
                                XrayCore.buildGroupConfig(
                                    group,
                                    nodes.filter { it.group == group }
                                )
                            }.getOrNull()
                        if (config == null) {
                            bestOf(attempts) {
                                NetPing.tcpLatency(
                                    server.address,
                                    server.port,
                                    timeoutMs = timeoutMs,
                                    viaTunnel = tunnelUp,
                                    testUrl = testUrl
                                )
                            }
                        } else {
                            val defaultUrl = testUrl ?: "https://www.gstatic.com/generate_204"
                            // xhttp-узлы мерилка ядра не пробивает и виснет на них навсегда:
                            // для таких групп сразу показываем TCP-задержку до сервера.
                            val measured = if (server.streamJson.contains("\"xhttp\"")) {
                                NetPing.tcpLatency(server.address, server.port, timeoutMs = timeoutMs)
                            } else {
                                withTimeoutOrNull(PING_MEASURE_GUARD_MS) {
                                    FastPing.measure(config, defaultUrl)
                                }
                            }
                            measured
                        }
                    }
                }
                // Ядро меряет через один общий инстанс и не терпит параллельных вызовов.
                // Меряем по очереди, показывая цифры по мере готовности; если ядро подвисло
                // на группе (нативный вызов не отменяется), через 9 с добираем остаток по TCP.
                withTimeoutOrNull(PING_SERIAL_BUDGET_MS) {
                    for ((index, entry) in representatives.withIndex()) {
                        val (group, groupNodes) = entry
                        val measured = measure(group, groupNodes.first(), GroupPinger.portFor(index))
                        results[XrayServiceManager.groupKey(provider.id, group)] = measured ?: 0L
                        if (measured != null) {
                            pings = pings + (XrayServiceManager.groupKey(provider.id, group) to measured)
                        }
                    }
                }
                val missing = representatives.filter { (group, _) ->
                    (results[XrayServiceManager.groupKey(provider.id, group)] ?: 0L) <= 0L
                }
                if (missing.isNotEmpty()) {
                    AppLog.i(TAG, "[UI] быстрый пинг не успел для ${missing.size} групп — TCP-добор")
                    coroutineScope {
                        missing.map { (group, groupNodes) ->
                            async(Dispatchers.IO) {
                                val node = groupNodes.first()
                                val tcp = withTimeoutOrNull(PING_RETRY_MS) {
                                    NetPing.tcpLatency(node.address, node.port, timeoutMs = timeoutMs)
                                }
                                XrayServiceManager.groupKey(provider.id, group) to tcp
                            }
                        }.forEach { deferred ->
                            val (key, value) = deferred.await()
                            results[key] = value ?: 0L
                            if (value != null) pings = pings + (key to value)
                        }
                    }
                }
                // Явно проставляем и нули, чтобы строка показала «н/д», а не пустоту.
                pings = pings + representatives.associate { (group, _) ->
                    val key = XrayServiceManager.groupKey(provider.id, group)
                    key to results[key]?.takeIf { it > 0 }
                }
                AppLog.i(TAG, "[UI] пинг групп завершён: доступно ${results.values.count { it > 0 }}/${representatives.size}")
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
        AppLog.d(TAG, "[UI] textColor main=${mainTextColor} default=${LocalDefaultTextColor.current} scheme=${MaterialTheme.colorScheme.onBackground} screen=$screenTextColor")
    XrayBackground {
        MaterialTheme(
            colorScheme = MaterialTheme.colorScheme.copy(
                onBackground = screenTextColor,
                onSurface = screenTextColor,
                onSurfaceVariant = screenTextColor.copy(alpha = 0.78f)
            )
        ) {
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
                                onMenuAction = { action ->
                                    when (action) {
                                        ProviderMenuAction.CHANGE_URL -> {
                                            changeUrlError = null
                                            changeUrlTarget = provider
                                        }
                                        ProviderMenuAction.REFRESH -> refreshProvider(provider)
                                        ProviderMenuAction.PIN -> togglePin(provider)
                                        ProviderMenuAction.MOVE_UP -> moveProvider(provider, -1)
                                        ProviderMenuAction.MOVE_DOWN -> moveProvider(provider, 1)
                                        ProviderMenuAction.DELETE -> deleteProviderTarget = provider
                                    }
                                },
                                onGroupClick = { server ->
                                    val target = if (provider.id == LOCAL_PROVIDER_ID || server.group.isBlank()) {
                                        ConnectTarget.Node(server.id)
                                    } else {
                                        ConnectTarget.Group(provider.id, server.group)
                                    }
                                    val targetKey = when (target) {
                                        is ConnectTarget.Node -> target.serverId
                                        is ConnectTarget.Group ->
                                            XrayServiceManager.groupKey(target.providerId, target.group)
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
                                },
                                pingTestUrl = userPingUrl,
                                onGroupSelect = { server ->
                                    val targetKey = if (provider.id == LOCAL_PROVIDER_ID || server.group.isBlank()) {
                                        server.id
                                    } else {
                                        XrayServiceManager.groupKey(provider.id, server.group)
                                    }
                                    val now = SystemClock.elapsedRealtime()
                                    val isDoubleTap = targetKey == lastTapKey && now - lastTapAt <= TAP_WINDOW_MS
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
                filePicker.launch(arrayOf("text/*", "application/json", "application/octet-stream"))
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
            modifier = Modifier.width(260.dp)
        )
    }
}

private enum class ProviderMenuAction {
    CHANGE_URL,
    REFRESH,
    PIN,
    MOVE_UP,
    MOVE_DOWN,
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

    val headerTitle = provider.title.ifBlank {
        provider.url.substringAfter("://", provider.url).substringBefore('/').ifBlank { manualTitle }
    }

    jsonText?.let { config ->
        JsonConfigDialog(
            title = jsonTitle,
            text = config,
            nodeCount = jsonCount,
            onDismiss = { jsonText = null }
        )
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .background(color = scheme.surface, shape = cardShape)
            .background(brush = cardBrush, shape = cardShape),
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
                            text = "$updatedText В· $updateText",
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
                        showRefresh = devForceUpdateButton ||
                            !provider.featureTransmitted(Features.UPDATE_BUTTON) ||
                            provider.isFeatureEnabled(Features.UPDATE_BUTTON),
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
                    subStatus != null || disabledByProxyParam)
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
                        ProviderGroupRow(
                            title = if (isLocal) {
                                MANUAL_GROUP_TITLE
                            } else {
                                rawGroup.ifBlank { provider.title.ifBlank { manualTitle } }
                            },
                            description = groupNodes.firstOrNull { it.groupDescription.isNotBlank() }
                                ?.groupDescription
                                ?: groupNodes.firstOrNull()?.let { protocolSummary(it) }.orEmpty(),
                            pingMs = pings[groupKey],
                            hasPing = pings.containsKey(groupKey),
                            pingHost = groupNodes.firstOrNull()?.address,
                            pingPort = groupNodes.firstOrNull()?.port ?: 0,
                            pingTestUrl = pingTestUrl,
                            pingAsIcon = pingAsIcon,
                            isPinging = isConnecting && activeServerId == groupKey,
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
        DropdownMenuItem(
            text = { Text(stringResource(R.string.provider_menu_refresh)) },
            leadingIcon = { Icon(Icons.Default.Refresh, contentDescription = null) },
            enabled = provider.url.isNotBlank(),
            onClick = {
                onDismiss()
                onAction(ProviderMenuAction.REFRESH)
            }
        )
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
        if (isPinging) {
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

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column {
                OutlinedTextField(
                    value = url,
                    onValueChange = { url = it },
                    label = { Text(stringResource(R.string.url_hint)) },
                    placeholder = { Text(stringResource(R.string.url_placeholder)) },
                    minLines = 2,
                    maxLines = 4,
                    enabled = !loading,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                if (onScanQr != null && onPickFile != null) {
                    Spacer(Modifier.height(12.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = onScanQr,
                            enabled = !loading,
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(stringResource(R.string.qr_short))
                        }
                        OutlinedButton(
                            onClick = onPickFile,
                            enabled = !loading,
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(stringResource(R.string.file_short))
                        }
                    }
                }
                if (error != null) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = error,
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
/** Вторая строка группы, когда подписка не прислала description: «vless / hysteria / tls / JSON». */
private fun protocolSummary(server: Server): String = buildList {
    add(server.protocol.name.lowercase())
    if (server.network.isNotBlank()) add(server.network.replaceFirstChar { it.uppercase() })
    if (server.tls.isNotBlank() && server.tls != "none") add(server.tls)
    if (server.streamJson.isNotBlank()) add("JSON")
}.joinToString(" / ")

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

/** Период автообновления для шапки: «1 ч», «30 мин», «2 ч 30 мин». */
private fun formatInterval(minutes: Int): String {
    if (minutes < 60) return "$minutes мин"
    val hours = minutes / 60
    val rest = minutes % 60
    return if (rest == 0) "$hours ч" else "$hours ч $rest мин"
}

private fun formatDate(millis: Long): String =
    SimpleDateFormat("dd.MM.yyyy", Locale.getDefault()).format(Date(millis))




