package com.xrayclient.app.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.net.IpPrefix
import android.net.Network
import android.net.VpnService
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.os.PowerManager
import android.os.SystemClock
import android.system.OsConstants
import androidx.core.app.NotificationCompat
import com.xrayclient.app.MainActivity
import com.xrayclient.app.R
import com.xrayclient.app.awg.AwgEngineClient
import com.xrayclient.app.core.AwgConfig
import com.xrayclient.app.core.ConnState
import com.xrayclient.app.core.FastPing
import com.xrayclient.app.core.GeoAssets
import com.xrayclient.app.core.RuntimeStatus
import com.xrayclient.app.core.RustXrayEngine
import com.xrayclient.app.core.requiresGoXrayCore
import com.xrayclient.app.core.XrayBackend
import com.xrayclient.app.core.XrayCore
import com.xrayclient.app.core.XrayCoreEngine
import com.xrayclient.app.core.XrayEngine
import com.xrayclient.app.core.XraySettings
import com.xrayclient.app.data.DataStoreManager
import com.xrayclient.app.model.Managed
import com.xrayclient.app.model.Protocol
import com.xrayclient.app.model.Provider
import com.xrayclient.app.model.Server
import com.xrayclient.app.stats.UsageStatsTracker
import com.xrayclient.app.util.AppLog
import com.xrayclient.app.util.NetPing
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import java.io.File
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.URL

/**
 * VPN-сервис: xray-core (SOCKS 127.0.0.1:10808) + hev-socks5-tunnel в один tun.
 */
class ProxyService : VpnService() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val releaseScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val session = Mutex()

    /** Ядро пересоздаётся под socks-порт из настроек (порт нужен ещё до чтения настроек). */
    @Volatile
    private var engine: XrayCoreEngine = XrayEngine()

    private var connectJob: Job? = null
    private var statsJob: Job? = null
    private var pingJob: Job? = null
    private var lastNotificationText: String? = null
    private var notifLines: DataStoreManager.NotificationLines? = null
    @Volatile private var exitIp: String? = null
    @Volatile private var exitIpAtMs: Long = 0L
    @Volatile private var exitIpRefreshing: Boolean = false
    /** Человекочитаемое имя текущего подключения для строки уведомления. */
    @Volatile private var activeConnectionLabel: String? = null
    /** SOCKS-порт текущей сессии — нужен для периодического обновления выходного IP. */
    @Volatile private var currentSocksPort: Int = DEFAULT_SOCKS_PORT
    /** Когда последний раз планировали обновление IP (монотонные мс). */
    private var lastIpTickMs: Long = 0L
    private var connectedAtMs: Long = 0L
    private var speedUpBps: Double = 0.0
    private var speedDownBps: Double = 0.0
    private var lastTickMs: Long = 0L

    /** До этого момента (elapsedRealtime) показывается результат пинга; тикер трафика текст не трогает. */
    @Volatile
    private var pingResultUntil = 0L

    /** Watchdog: перезапуски подряд без трафика; исчерпание держится до смены состояния. */
    private var watchdogRestarts = 0
    private var watchdogExhausted = false
    private val powerManager by lazy { getSystemService(PowerManager::class.java) }
    private var tun: ParcelFileDescriptor? = null
    private var tunnelStarted = false

    /** AmneziaWG поднят нативным движком: tun2socks и xray-core в этой сессии не участвуют. */
    private var awgActive = false
    private var lastAwgRx = 0L
    private var lastAwgTx = 0L

    // === specs/004-network-handover: автоматическое восстановление Wi-Fi <-> SIM (T006-T008, T012-T013, T017-T018, T020) ===
    private val handoverCoordinator = NetworkHandoverCoordinator()
    private val handoverHandler = Handler(Looper.getMainLooper())
    private val handoverMonitor by lazy { NetworkHandoverMonitor(applicationContext) }

    /** Монотонный id логической сессии handover; новый на каждый явный ACTION_START/ACTION_RECONNECT. */
    private var handoverSessionSeq = 0L

    @Volatile private var handoverSessionId: Long? = null
    private var handoverTimerRunnable: Runnable? = null
    private var handoverTimerId = -1L

    /** Последний запрос пользователя — цель автоматического пересоздания соединения (T007). */
    @Volatile private var lastUserRequest: UserRequest? = null

    /** Идентификатор текущего автоматического запроса (для CancelActive, T012). */
    @Volatile private var activeAutoRequestId: Long? = null

    private data class UserRequest(val serverId: String, val providerId: String?, val group: String?)

    private data class AutoAttempt(val sessionId: Long, val requestId: Long)

    @Volatile
    private var generation = 0

    override fun onCreate() {
        super.onCreate()
        AppLog.i(TAG, "[SERVICE] onCreate")
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        AppLog.i(
            TAG,
            "[SERVICE] onStartCommand: action=${intent?.action}, startId=$startId, flags=$flags, " +
                "extras=${intent?.extras?.keySet()}, serverId=${intent?.getStringExtra(EXTRA_SERVER_ID)}, " +
                "state=${RuntimeStatus.state.value}, engine.isRunning=${engine.isRunning()}, generation=$generation"
        )
        return when (intent?.action) {
            ACTION_START -> {
                AppLog.d(TAG, "[CONNECT] ACTION_START получен")
                // Явный старт пользователя/системы снимает блокировку watchdog.
                watchdogRestarts = 0
                watchdogExhausted = false
                beginHandoverSession()
                val serverId = intent.getStringExtra(EXTRA_SERVER_ID)
                if (serverId.isNullOrBlank()) {
                    AppLog.i(TAG, "[NOTIF] connect: serverId не передан, беру lastServerId")
                    restartLastSession("[NOTIF] connect")
                } else {
                    startSession(
                        serverId = serverId,
                        providerId = intent.getStringExtra(EXTRA_PROVIDER_ID),
                        group = intent.getStringExtra(EXTRA_GROUP)
                    )
                }
                START_STICKY
            }

            ACTION_STOP -> {
                AppLog.i(TAG, "[SERVICE] ACTION_STOP получен")
                ensureForeground()
                stopTunnel()
                START_NOT_STICKY
            }

            ACTION_RECONNECT -> {
                AppLog.i(TAG, "[NOTIF] reconnect: получен ACTION_RECONNECT")
                watchdogRestarts = 0
                watchdogExhausted = false
                beginHandoverSession()
                restartLastSession("[NOTIF] reconnect")
                START_STICKY
            }

            ACTION_PING -> {
                AppLog.d(TAG, "[NOTIF] пинг: получен ACTION_PING")
                pingCurrentServer()
                START_STICKY
            }

            else -> {
                AppLog.w(TAG, "[SERVICE] неизвестный/пустой action=${intent?.action}, останавливаю сервис")
                ensureForeground()
                stopSelf()
                START_NOT_STICKY
            }
        }
    }

    /** Перезапуск последней сессии из DataStore: reconnect из уведомления и старт без serverId. */
    private fun restartLastSession(logPrefix: String, preferredServerId: String? = null, watchdog: Boolean = false) {
        scope.launch {
            val saved = preferredServerId?.takeIf { it.isNotBlank() } ?: try {
                DataStoreManager(applicationContext).loadLastServerId()
            } catch (t: Throwable) {
                AppLog.e(TAG, "$logPrefix: не удалось прочитать lastServerId", t)
                null
            }
            if (saved.isNullOrBlank()) {
                AppLog.w(TAG, "$logPrefix: нет сохранённого сервера")
                updateNotification(getString(R.string.notif_no_saved_server))
                return@launch
            }
            val groupKey = groupKeyOf(saved)
            AppLog.i(
                TAG,
                "$logPrefix: старт сессии serverId=$saved, providerId=${groupKey?.first}, group=${groupKey?.second}"
            )
            startSession(saved, groupKey?.first, groupKey?.second, watchdog = watchdog)
        }
    }

    /** Пинг текущего сервера через FastPing, fallback на TCP; результат — в тексте уведомления. */
    private fun pingCurrentServer() {
        pingJob?.cancel()
        pingJob = scope.launch {
            val serverId = RuntimeStatus.serverId.value
            if (serverId.isNullOrBlank()) {
                AppLog.w(TAG, "[NOTIF] пинг: активный сервер неизвестен")
                updateNotification(getString(R.string.notif_ping_failed))
                return@launch
            }
            val startedAt = System.currentTimeMillis()
            pingResultUntil = SystemClock.elapsedRealtime() + PING_RESULT_RESET_MS
            AppLog.i(TAG, "[NOTIF] пинг: замер до $serverId")
            var config: String? = null
            var host: String? = null
            var port = 0
            try {
                val ds = DataStoreManager(applicationContext)
                val groupKey = groupKeyOf(serverId)
                if (groupKey != null) {
                    val (providerId, group) = groupKey
                    val provider = ds.loadProviders().firstOrNull { it.id == providerId }
                    config = provider?.rawConfigs?.get(group)
                    val node = ds.loadServers().firstOrNull { it.providerId == providerId && it.group == group }
                    host = node?.address
                    port = node?.port ?: 0
                    AppLog.d(
                        TAG,
                        "[NOTIF] пинг: группа \"$group\", config из подписки=${config != null}, fallback=$host:$port"
                    )
                } else {
                    val server = ds.loadServers().firstOrNull { it.id == serverId }
                    if (server == null) {
                        AppLog.w(TAG, "[NOTIF] пинг: сервер $serverId не найден")
                    } else {
                        config = XrayCore.buildConfig(server)
                        host = server.address
                        port = server.port
                        AppLog.d(TAG, "[NOTIF] пинг: узел $host:$port")
                    }
                }
            } catch (t: Throwable) {
                AppLog.e(TAG, "[NOTIF] пинг: не удалось подготовить конфиг", t)
            }
            val fast = if (config != null) {
                try {
                    FastPing.measure(config!!)
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (t: Throwable) {
                    AppLog.w(TAG, "[NOTIF] пинг: FastPing ошибка ${t.javaClass.simpleName}: ${t.message}")
                    null
                }
            } else {
                null
            }
            val latency = fast ?: run {
                val targetHost = host
                if (targetHost.isNullOrBlank() || port <= 0) {
                    AppLog.w(TAG, "[NOTIF] пинг: нет узла для TCP-fallback")
                    null
                } else {
                    AppLog.d(TAG, "[NOTIF] пинг: FastPing без ответа, TCP-fallback $targetHost:$port")
                    try {
                        NetPing.tcpLatency(targetHost, port, PING_TIMEOUT_MS)
                    } catch (e: kotlinx.coroutines.CancellationException) {
                        throw e
                    } catch (t: Throwable) {
                        AppLog.w(TAG, "[NOTIF] пинг: TCP-fallback ошибка ${t.javaClass.simpleName}: ${t.message}")
                        null
                    }
                }
            }
            val text = latency?.let { getString(R.string.notif_ping_result, "$it мс") }
                ?: getString(R.string.notif_ping_failed)
            AppLog.i(TAG, "[NOTIF] пинг: $text (${System.currentTimeMillis() - startedAt} мс)")
            updateNotification(text)
            delay(PING_RESULT_RESET_MS)
            pingResultUntil = 0L
            if (RuntimeStatus.state.value == ConnState.CONNECTED) {
                updateNotification(notificationText())
                AppLog.d(TAG, "[NOTIF] пинг: обычный текст уведомления восстановлен")
            }
        }
    }

    override fun onRevoke() {
        AppLog.w(TAG, "[SERVICE] onRevoke: VPN-разрешение отозвано пользователем/системой")
        stopTunnel()
        super.onRevoke()
    }

    override fun onDestroy() {
        AppLog.i(TAG, "[SERVICE] onDestroy: generation=$generation")
        generation++
        teardownHandover("destroy")
        scope.cancel()
        // Синхронно доводим очистку: если уйти в фон, процесс могут убить раньше,
        // чем закроется TUN, и VPN-интерфейс останется поднятым.
        val destroyStartedAt = System.currentTimeMillis()
        runCatching {
            kotlinx.coroutines.runBlocking {
                kotlinx.coroutines.withTimeoutOrNull(3_000) {
                    session.withLock { releaseTunnel() }
                }
            }
        }.onFailure { AppLog.e(TAG, "[SERVICE] onDestroy: очистка с ошибкой", it) }
        AppLog.i(TAG, "[SERVICE] onDestroy: очистка завершена за ${System.currentTimeMillis() - destroyStartedAt} мс")
        releaseScope.cancel()
        stopForeground(STOP_FOREGROUND_REMOVE)
        super.onDestroy()
    }

    /**
     * auto != null — попытка автоматического восстановления handover (T007/T017): цель берётся
     * из последнего пользовательского запроса, выбор сервера не меняется, saveLastServerId не пишется,
     * промежуточный FAILED не переводит сервис в ERROR и не останавливает его.
     */
    private fun startSession(
        serverId: String?,
        providerId: String? = null,
        group: String? = null,
        auto: AutoAttempt? = null,
        watchdog: Boolean = false,
    ) {
        val gen = ++generation
        if (auto == null) {
            activeAutoRequestId = null
            if (!watchdog && !serverId.isNullOrBlank()) lastUserRequest = UserRequest(serverId, providerId, group)
        } else {
            activeAutoRequestId = auto.requestId
        }
        AppLog.i(TAG, "[CONNECT] startSession: serverId=$serverId, providerId=$providerId, group=$group, generation=$gen, autoReq=${auto?.requestId}")

        RuntimeStatus.serverId.value = serverId
        RuntimeStatus.state.value = ConnState.CONNECTING
        RuntimeStatus.error.value = null
        RuntimeStatus.upload.value = 0L
        RuntimeStatus.download.value = 0L
        updateNotification(
            getString(R.string.notification_connecting) + " · " + (group ?: connectionLabel())
        )

        statsJob?.cancel()
        connectJob?.cancel()
        pingJob?.cancel()
        pingJob = null
        pingResultUntil = 0L
        ensureForeground()

        connectJob = scope.launch {
            session.withLock {
                AppLog.d(TAG, "[CONNECT] захвачена сессия, освобождаю предыдущие ресурсы")
                val releaseStartedAt = System.currentTimeMillis()
                releaseTunnel()
                AppLog.d(TAG, "[CONNECT] предыдущие ресурсы освобождены за ${System.currentTimeMillis() - releaseStartedAt} мс")
                try {
                    val settings = loadSettings()
                    AppLog.i(
                        TAG,
                        "[TUN] настройки: socks=${settings.socksPort}, http=${if (settings.httpInbound) "on:${settings.httpPort}" else "off"}, " +
                            "sniffing=${settings.sniffing}, dnsJson=${settings.dnsJson}, dnsLocal=${settings.dnsLocal}, " +
                            "fragment=${settings.fragment}, mux=${settings.mux}/${settings.muxTcp}/${settings.muxXudp}/${settings.muxQuic}, " +
            "lan=${settings.lan}, perAppVpn=${settings.perAppVpnList.size}, perAppDirect=${settings.perAppDirectList.size}, " +
                            "socksAuth=${settings.socksAuth}, ua=${settings.routingUa}"
                    )
                    val ds = DataStoreManager(this@ProxyService)
                    val backend = XrayBackend.fromStored(ds.loadCoreBackend())
                    engine = when (backend) {
                        XrayBackend.GO -> XrayEngine(settings.socksPort)
                        XrayBackend.RUST -> RustXrayEngine(settings.socksPort)
                    }
                    AppLog.i(TAG, "[CORE] Xray-ядро: ${backend.storedValue}, socks=${settings.socksPort}")
                    val loadStartedAt = System.currentTimeMillis()
                    val servers = DataStoreManager(this@ProxyService).loadServers()
                    AppLog.d(
                        TAG,
                        "[CONNECT] loadServers: ${servers.size} серверов за ${System.currentTimeMillis() - loadStartedAt} мс"
                    )
                    val resolvedId = serverId ?: throw IllegalStateException("Не передан server_id")
                    val isGroup = !group.isNullOrBlank()
                    val server = if (isGroup) {
                        null
                    } else {
                        servers.firstOrNull { it.id == resolvedId }
                            ?: throw IllegalStateException("Сервер не найден: $resolvedId")
                    }
                    if (server != null) {
                        AppLog.i(
                            TAG,
                            "[CONNECT] сервер: id=${server.id}, protocol=${server.protocol}, " +
                                "${server.address}:${server.port}, network=${server.network}, tls=${server.tls}"
                        )
                    } else {
                        AppLog.i(TAG, "[CONNECT] группа: provider=$providerId, \"$group\"")
                    }
                    val target = server
                        ?: servers.firstOrNull { it.providerId == providerId && it.group == group }
                    RuntimeStatus.host.value = target?.address
                    RuntimeStatus.port.value = target?.port ?: 0

                    val providers = DataStoreManager(this@ProxyService).loadProviders()
                    val provider = if (isGroup) {
                        providers.firstOrNull { it.id == providerId }
                    } else {
                        providers.firstOrNull { it.id == server?.providerId }
                    }
                    AppLog.i(
                        TAG,
                        "[PARAM] провайдер: " + (
                            provider?.let { "id=${it.id}, title=\"${it.title}\", params=${it.params.size}, disabled=${it.disabledParams.size}" }
                                ?: "нет (ручной сервер/группа без подписки)"
                            )
                    )
                    if (provider != null) logUnsupportedParams(provider)

                    activeConnectionLabel = when {
                        isGroup -> group.orEmpty()
                        target?.protocol == Protocol.AmneziaWG -> {
                            val awgConfig = target?.awgConfig.orEmpty()
                            val cfg = runCatching { AwgConfig.parse(awgConfig) }.getOrNull()
                            if (cfg != null && cfg.obfuscation.isNotEmpty()) "AmneziaWG" else "Wireguard"
                        }
                        else -> target?.name?.takeIf { it.isNotBlank() } ?: "VPN"
                    }.ifBlank { "VPN" }

                    if (gen != generation) {
                        AppLog.w(TAG, "[CONNECT] generation $gen устарел (текущая $generation), отмена")
                        releaseTunnel()
                        return@withLock
                    }

                    val awgNode = (server ?: target)?.takeIf { it.protocol == Protocol.AmneziaWG }
                    if (awgNode != null) {
                        connectAmnezia(gen, awgNode, provider, settings, auto)
                        return@withLock
                    }

                    val tunStartedAt = System.currentTimeMillis()
                    AppLog.d(
                        TAG,
                        "[TUN] Builder: session=X-BAR, addr=10.1.10.1/30, route=0.0.0.0/0, " +
                            "dns=1.1.1.1, mtu=8500"
                    )
                    val builder = Builder()
                        .setSession("X-BAR")
                        .addAddress("10.1.10.1", 30)
                        .addRoute("0.0.0.0", 0)
                        .addDnsServer("1.1.1.1")
                        .setMtu(8500)
                    applyTunParams(builder, provider, settings)
                    // T008: привязка туннеля к текущей физической сети handover; null — систему выбираем по умолчанию.
                    handoverUpstreamNetwork()?.let { builder.setUnderlyingNetworks(arrayOf(it)) }
                    val fd = builder.establish()
                        ?: throw IllegalStateException("VPN не разрешён пользователем")
                    tun = fd
                    AppLog.i(
                        TAG,
                        "[TUN] establish: fd=${fd.fd}, mtu=8500, прошло ${System.currentTimeMillis() - tunStartedAt} мс"
                    )

                    if (gen != generation) {
                        AppLog.w(TAG, "[CONNECT] generation $gen устарел после establish, отмена")
                        releaseTunnel()
                        return@withLock
                    }

                    val engineStartedAt = System.currentTimeMillis()
                    val geoDir = ensureGeoAssets()

                    val custom = customConfig(provider)
                    val baseConfig = when {
                        custom != null -> custom
                        isGroup -> {
                            val groupNodes = servers.filter { it.providerId == providerId && it.group == group }
                            AppLog.d(TAG, "[CONFIG] группа \"$group\": узлов в подписке=${groupNodes.size}")
                            val fromPanel = provider?.rawConfigs?.get(group.orEmpty())
                            when {
                                fromPanel != null -> {
                                    AppLog.i(TAG, "[CONFIG] беру конфиг группы из подписки (${fromPanel.length} симв.) — балансировщик панели")
                                    AppLog.i(TAG, "[CONFIG] панель: " + XrayCore.describePanelBalancing(fromPanel))
                                    fromPanel
                                }
                                groupNodes.isNotEmpty() -> XrayCore.buildGroupConfig(group.orEmpty(), groupNodes, settings.socksPort)
                                else -> throw IllegalStateException("В группе \"$group\" нет узлов")
                            }
                        }
                        else -> XrayCore.buildConfig(server!!, settings.socksPort)
                    }
                    val socksAuth = XrayCore.resolveSocksAuth(provider, settings)
                    val config = XrayCore.applySocksAuth(
                        XrayCore.applyMux(
                            XrayCore.applyLocalSettings(XrayCore.ensureStats(baseConfig), settings, provider),
                            provider,
                            settings.mux,
                            settings.muxTcp,
                            settings.muxXudp,
                            settings.muxQuic
                        ),
                        socksAuth.first,
                        socksAuth.second
                    )
                    AppLog.d(TAG, "[XRAY] запуск ядра, socks-port=${settings.socksPort}, конфиг ${config.length} симв.")
                    if (engine is RustXrayEngine && requiresGoXrayCore(config)) {
                        AppLog.w(TAG, "[CORE] VLESS поверх Hysteria не поддерживается xray-rust — для этого профиля выбран Go Xray-core")
                        engine = XrayEngine(settings.socksPort)
                    }
                    if (!engine.start(config, geoDir)) {
                        throw IllegalStateException(engine.lastError() ?: "xray-core не запустился")
                    }
                    AppLog.i(
                        TAG,
                        "[XRAY] ядро готово: SOCKS 127.0.0.1:${settings.socksPort}, прошло ${System.currentTimeMillis() - engineStartedAt} мс"
                    )

                    if (gen != generation) {
                        AppLog.w(TAG, "[CONNECT] generation $gen устарел после запуска ядра, отмена")
                        releaseTunnel()
                        return@withLock
                    }

                    val tunnelStartedAt = System.currentTimeMillis()
                    if (socksAuth.first.isNotEmpty() && socksAuth.second.isEmpty()) {
                        AppLog.w(TAG, "[INBOUND] socks-логин задан, но пароль пуст: tun2socks пойдёт с пустым паролем")
                    }
                    HevTunnel.start(
                        this@ProxyService,
                        fd.fd,
                        socksAuth.first,
                        socksAuth.second,
                        settings.socksPort
                    )
                    tunnelStarted = true
                    AppLog.i(
                        TAG,
                        "[TUN] tun2socks запущен: fd=${fd.fd}, socks-port=${settings.socksPort}, " +
                            "socks-auth=${if (socksAuth.second.isNotEmpty()) "manual" else "noauth"}, " +
                            "прошло ${System.currentTimeMillis() - tunnelStartedAt} мс"
                    )

                    if (gen != generation) {
                        AppLog.w(TAG, "[CONNECT] generation $gen устарел после запуска tun2socks, отмена")
                        releaseTunnel()
                        return@withLock
                    }

                    RuntimeStatus.state.value = ConnState.CONNECTED
                    connectedAtMs = System.currentTimeMillis()
                    speedUpBps = 0.0
                    speedDownBps = 0.0
                    lastTickMs = SystemClock.elapsedRealtime()
                    AppLog.i(TAG, "[CONNECT] состояние CONNECTED (serverId=$resolvedId, generation=$gen)")
                    updateNotification(notificationText())
                    if (auto == null) {
                        scope.launch {
                            try {
                                DataStoreManager(this@ProxyService).saveLastServerId(resolvedId)
                                AppLog.d(TAG, "[CONNECT] lastServerId сохранён: $resolvedId")
                            } catch (t: Throwable) {
                                AppLog.e(TAG, "[CONNECT] не удалось сохранить lastServerId=$resolvedId", t)
                            }
                        }
                    }
                    reportExternalTunnelEstablished(auto, gen)
                    statsJob = scope.launch { statsLoop(gen) }
                    val checkUrl = provider?.let { p ->
                        p.param(Managed.CHECK_URL)?.takeIf { p.isParamEnabled(Managed.CHECK_URL) }
                    }
                    if (checkUrl != null && gen == generation) {
                        scope.launch { checkUrlViaProxy(checkUrl, gen, settings.socksPort, settings.routingUa) }
                    }
                    currentSocksPort = settings.socksPort
                    lastIpTickMs = SystemClock.elapsedRealtime()
                    // новое подключение — прежний адрес мог быть с другого узла, показываем актуальный
                    exitIp = null
                    exitIpAtMs = 0L
                    exitIpRefreshing = false
                    scope.launch {
                        // ядро уже готово к CONNECTED — пробуем получить IP сразу, дальше повторяем раз в 5 секунд
                        repeat(3) { attempt ->
                            if (gen != generation || exitIp != null) return@launch
                            if (attempt > 0) delay(EXIT_IP_RETRY_DELAY_MS)
                            refreshExitIp(gen, settings.socksPort)
                        }
                    }
                } catch (e: CancellationException) {
                    // Отмена — не сетевая ошибка (T017): координатор уже получил CancelActive/endSession.
                    AppLog.i(TAG, "[CONNECT] подключение отменено (generation=$gen)")
                    releaseTunnel()
                    throw e
                } catch (e: Exception) {
                    AppLog.e(TAG, "[CONNECT] ошибка подключения (serverId=$serverId, generation=$gen)", e)
                    releaseTunnel()
                    if (gen != generation) {
                        AppLog.d(TAG, "[CONNECT] ошибка устаревшей сессии проигнорирована")
                    } else if (auto != null) {
                        // Промежуточный FAILED авто-попытки: сервис остаётся в foreground/CONNECTING (T017).
                        reportAutoAttemptFinished(auto, AttemptOutcome.FAILED, gen)
                    } else {
                        RuntimeStatus.state.value = ConnState.ERROR
                        RuntimeStatus.error.value = e.message ?: e.javaClass.simpleName
                        stopSelf()
                    }
                }
            }
        }
    }

    /**
     * AmneziaWG: собственный VpnService-туннель из .conf узла, дальше трафик ведёт нативный движок.
     * xray-core и tun2socks в этой сессии не запускаются.
     */
    private suspend fun connectAmnezia(
        gen: Int,
        node: Server,
        provider: Provider?,
        settings: XraySettings,
        auto: AutoAttempt?,
    ) {
        val cfg = AwgConfig.parse(node.awgConfig)
            ?: throw IllegalStateException("AmneziaWG: не удалось разобрать .conf узла")
        val endpointPrefixes = resolveAwgEndpointPrefixes(cfg.endpointHost)
        val resolvedHost = endpointPrefixes.firstOrNull()?.address?.hostAddress
            ?.takeIf { it.isNotBlank() } ?: cfg.endpointHost
        val uapiCfg = if (resolvedHost != cfg.endpointHost) cfg.copy(endpointHost = resolvedHost) else cfg
        val connectionType = if (cfg.obfuscation.isNotEmpty()) "AmneziaWG" else "Wireguard"
        val dns = cfg.dns.ifEmpty { listOf("1.1.1.1") }
        AppLog.i(
            TAG,
            "[AWG] подключение: тип=$connectionType, провайдер=\"${provider?.title.orEmpty()}\" (id=${provider?.id.orEmpty()}), " +
                "узел=${node.name} (id=${node.id}), endpoint=${cfg.endpointHost}:${cfg.endpointPort} -> $resolvedHost:${cfg.endpointPort}, " +
                "адреса=${cfg.addresses.joinToString(",")}, маршруты=${cfg.allowedIps.joinToString(",")}, " +
                "dns=${dns.joinToString(",")}, mtu=${cfg.mtu}, обфускация=${cfg.obfuscation.joinToString(",") { it.first }}"
        )
        val tunStartedAt = System.currentTimeMillis()
        val builder = Builder()
            .setSession("X-BAR")
            .setMtu(cfg.mtu)
        var added = 0
        cfg.addressParts().forEach { (address, prefix) ->
            builder.addAddress(address, prefix)
            added++
        }
        if (added == 0) throw IllegalStateException("AmneziaWG: в .conf нет Address")
        dns.forEach { builder.addDnsServer(it) }
        cfg.allowedIps.forEach { route ->
            val parts = route.split("/")
            val prefix = parts.getOrNull(1)?.toIntOrNull()
            if (prefix == null) {
                AppLog.w(TAG, "[AWG] маршрут '$route' пропущен: нет префикса")
            } else {
                runCatching { builder.addRoute(parts[0], prefix) }
                    .onFailure { AppLog.w(TAG, "[AWG] маршрут '$route' пропущен: ${it.message}") }
            }
        }
        applyTunParams(builder, provider, settings, endpointPrefixes)
        AppLog.i(
            TAG,
            "[AWG] маршрутизация: perAppVpn=${settings.perAppVpnList.size}, perAppDirect=${settings.perAppDirectList.size}, lan=${settings.lan}, " +
                "endpoint-префиксов=${endpointPrefixes.size}, собственное приложение в VPN=true"
        )
        // T008: привязка туннеля к текущей физической сети handover; null — систему выбираем по умолчанию.
        handoverUpstreamNetwork()?.let { builder.setUnderlyingNetworks(arrayOf(it)) }
        val pfd = builder.establish() ?: throw IllegalStateException("VPN не разрешён пользователем")
        // tun остаётся у VpnService; Binder передаёт в :awg дубликат fd для нативного движка
        tun = pfd
        AppLog.i(TAG, "[AWG] establish: fd=${pfd.fd}, mtu=${cfg.mtu}, прошло ${System.currentTimeMillis() - tunStartedAt} мс")

        val startError = withContext(Dispatchers.IO) {
            AwgEngineClient.start(this@ProxyService, pfd, cfg.mtu.toLong(), uapiCfg.toUapi())
        }
        if (startError.isNotEmpty()) throw IllegalStateException("AmneziaWG: $startError")
        awgActive = true
        lastAwgRx = 0L
        lastAwgTx = 0L
        AppLog.i(TAG, "[AWG] движок поднят, generation=$gen")

        if (gen != generation) {
            AppLog.w(TAG, "[AWG] generation $gen устарел после старта движка, отмена")
            releaseTunnel()
            return
        }

        RuntimeStatus.state.value = ConnState.CONNECTED
        connectedAtMs = System.currentTimeMillis()
        speedUpBps = 0.0
        speedDownBps = 0.0
        lastTickMs = SystemClock.elapsedRealtime()
        exitIp = null
        exitIpAtMs = 0L
        exitIpRefreshing = false
        lastIpTickMs = SystemClock.elapsedRealtime()
        AppLog.i(TAG, "[AWG] состояние CONNECTED, generation=$gen")
        updateNotification(notificationText())
        reportExternalTunnelEstablished(auto, gen)
        // В AmneziaWG нет локального SOCKS: внешний адрес узнаём напрямую через TUN.
        scope.launch {
            repeat(4) { attempt ->
                if (gen != generation || exitIp != null) return@launch
                if (attempt > 0) delay(EXIT_IP_RETRY_DELAY_MS)
                refreshExitIp(gen, 0, useSocks = false)
            }
        }
        if (auto == null) {
            scope.launch {
                try {
                    DataStoreManager(this@ProxyService).saveLastServerId(node.id)
                } catch (t: Throwable) {
                    AppLog.e(TAG, "[AWG] не удалось сохранить lastServerId=${node.id}", t)
                }
            }
        }
        statsJob = scope.launch { awgStatsLoop(gen) }
    }

    /** Трафик AmneziaWG: счётчики rx/tx из uapi нативного движка. */
    private suspend fun awgStatsLoop(gen: Int) {
        AppLog.d(TAG, "[AWG] тикер трафика запущен (generation=$gen, интервал 1 с)")
        var tick = 0
        var totalUp = 0L
        var totalDown = 0L
        while (true) {
            if (gen != generation) {
                AppLog.d(TAG, "[AWG] тикер остановлен: generation=$gen устарел (текущая $generation)")
                return
            }
            if (tick % 5 == 0) {
                notifLines = runCatching { DataStoreManager(applicationContext).loadNotificationLines() }
                    .getOrNull() ?: notifLines
            }
            val raw = withContext(Dispatchers.IO) { AwgEngineClient.stats() }
            if (raw.isNotEmpty()) {
                val parts = raw.split('\t')
                val rx = parts.getOrNull(0)?.toLongOrNull() ?: -1L
                val tx = parts.getOrNull(1)?.toLongOrNull() ?: -1L
                if (rx >= 0 && tx >= 0) {
                    // счётчики устройства накопительные — дельты считаем сами
                    val up = (tx - lastAwgTx).coerceAtLeast(0L)
                    val down = (rx - lastAwgRx).coerceAtLeast(0L)
                    lastAwgRx = rx
                    lastAwgTx = tx
                    totalUp += up
                    totalDown += down
                    RuntimeStatus.upload.value = totalUp
                    RuntimeStatus.download.value = totalDown
                    val nowTick = SystemClock.elapsedRealtime()
                    val dtMs = nowTick - lastTickMs
                    if (lastTickMs > 0L && dtMs > 200L) {
                        speedUpBps = up * 1000.0 / dtMs
                        speedDownBps = down * 1000.0 / dtMs
                    }
                    lastTickMs = nowTick
                    if (tick % 10 == 0) {
                        AppLog.d(TAG, "[AWG] итого upload=$totalUp, download=$totalDown (дельта $up/$down)")
                    }
                }
            }
            updateNotification(notificationText())
            val ipTickNow = SystemClock.elapsedRealtime()
            if (ipTickNow - lastIpTickMs >= IP_REFRESH_MS) {
                lastIpTickMs = ipTickNow
                if (gen == generation) {
                    scope.launch { refreshExitIp(gen, 0, useSocks = false) }
                }
            }
            if (tick % 5 == 0) sampleUsageStats(gen)
            tick++
            delay(1_000)
        }
    }

    /** Оценка VPN-расхода по системным счётчикам; Off по умолчанию и без запроса доступа. */
    private suspend fun sampleUsageStats(gen: Int) {
        try {
            UsageStatsTracker.sample(applicationContext, gen)
        } catch (c: CancellationException) {
            throw c
        } catch (t: Throwable) {
            AppLog.w(TAG, "[USAGE] ошибка фонового замера, генерация=$gen", t)
        }
    }

    /** Кастомный конфиг xray из подписки: используется целиком, если передан и включён. */
    private fun customConfig(provider: Provider?): String? {
        if (provider == null || !provider.isParamEnabled(Managed.CUSTOM_CONFIG)) return null
        val raw = provider.param(Managed.CUSTOM_CONFIG) ?: return null
        return try {
            val element = Json.parseToJsonElement(raw)
            if (element !is JsonObject) {
                AppLog.w(TAG, "[CONFIG] custom-tunnel-config не JSON-объект, откат на обычный конфиг")
                return null
            }
            AppLog.i(TAG, "[CONFIG] кастомный конфиг из подписки, ${raw.length} симв.")
            element.toString()
        } catch (t: Throwable) {
            AppLog.e(TAG, "[CONFIG] кастомный конфиг не разобран, откат на обычный", t)
            null
        }
    }

    /** Один раз читает локальные настройки туннеля из DataStore. */
    private suspend fun loadSettings(): XraySettings {
        val ds = DataStoreManager(this)
        return XraySettings(
            socksPort = ds.loadSocksPort().toIntOrNull()?.coerceIn(1, 65535) ?: DEFAULT_SOCKS_PORT,
            httpInbound = ds.loadHttpInbound(),
            httpPort = ds.loadHttpPort().toIntOrNull()?.coerceIn(1, 65535) ?: DEFAULT_HTTP_PORT,
            sniffing = ds.loadSniffing(),
            fragment = ds.loadFragment(),
            fragmentPackets = ds.loadFragmentPackets(),
            fragmentLength = ds.loadFragmentLength(),
            fragmentInterval = ds.loadFragmentInterval(),
            dnsLocal = ds.loadDnsLocal(),
            dnsJson = ds.loadDnsJson(),
            dnsIp = ds.loadDnsIp(),
            dnsPort = ds.loadDnsPort().toIntOrNull()?.coerceIn(1, 65535) ?: DEFAULT_DNS_PORT,
            dnsDoh = ds.loadDnsDoh(),
            mux = ds.loadMux(),
            muxTcp = ds.loadMuxTcp().toIntOrNull() ?: DEFAULT_MUX_CONCURRENCY,
            muxXudp = ds.loadMuxXudp().toIntOrNull() ?: DEFAULT_MUX_CONCURRENCY,
            muxQuic = normalizeMuxQuic(ds.loadMuxQuic()),
            lan = ds.loadLan(),
            // Явный выбор пользователя в «Прокси для приложений»: ключ появляется только по его действию.
            perAppMode = ds.loadPerAppMode(),
            perAppList = ds.loadPerAppList(),
            perAppVpnList = ds.loadPerAppVpnList(),
            perAppDirectList = ds.loadPerAppDirectList(),
            socksAuth = ds.loadSocksAuth(),
            socksUser = ds.loadSocksUser(),
            socksPass = ds.loadSocksPass(),
            routingUa = ds.loadRoutingUa()
        )
    }

    /** Параметры Xray, которые на Android не реализуемы: пишем один раз при старте сессии. */
    private fun logUnsupportedParams(provider: Provider) {
        provider.params.forEach { (key, _) ->
            if (key in UNSUPPORTED_PARAMS || UNSUPPORTED_PREFIXES.any { key.startsWith(it) }) {
                AppLog.i(TAG, "[PARAM] не поддерживается на Android: $key")
            }
        }
        provider.param(Managed.TUN_ENABLE)?.let { value ->
            AppLog.i(TAG, "[PARAM] tun-enable=$value: на Android всегда поднимается VPN-туннель")
        }
    }

    /** Маршруты и per-app правила VpnService.Builder: настройки приложения, затем параметры подписки. */
    private fun applyTunParams(
        builder: Builder,
        provider: Provider?,
        settings: XraySettings,
        awgEndpointPrefixes: List<IpPrefix> = emptyList()
    ) {
        // Для AmneziaWG приложение остаётся в VPN, чтобы замер внешнего IP шёл через туннель.
        // Возможную петлю снимаем исключением маршрута до endpoint движка (API 33+).
        val awgIncludeSelf = awgEndpointPrefixes.isNotEmpty()
        // Себя из per-app списков убираем: в allowlist это даёт петлю, в bypass — дубль с addDisallowedApplication ниже.
        val removeSelf = packageName in settings.perAppList ||
            packageName in settings.perAppVpnList || packageName in settings.perAppDirectList
        val safeSettings = if (removeSelf) {
            AppLog.w(TAG, "[PERAPP] пакет приложения $packageName убран из списка (петля/дубль)")
            settings.copy(
                perAppList = settings.perAppList - packageName,
                perAppVpnList = settings.perAppVpnList - packageName,
                perAppDirectList = settings.perAppDirectList - packageName
            )
        } else {
            settings
        }
        // Подписка — источник истины: если она передала per-app-proxy-mode, применяем его,
        // даже когда пользователь выбрал свой режим между обновлениями.
        val providerPerApp = provider != null && provider.isParamEnabled(Managed.PER_APP_MODE)
        val settingsAllowList = !providerPerApp &&
            safeSettings.perAppVpnList.isNotEmpty()
        // себя из VPN исключаем всегда (иначе петля: xray -> tun -> xray), кроме allowlist-режима:
        // приложение в белый список не входит и ходит напрямую.
        if (!settingsAllowList && !awgIncludeSelf) {
            try {
                builder.addDisallowedApplication(packageName)
                AppLog.d(TAG, "[PARAM] $packageName исключён из VPN (нет петли)")
            } catch (e: Exception) {
                AppLog.w(TAG, "[PARAM] addDisallowedApplication($packageName) не удался: ${e.message}", e)
            }
        } else if (awgIncludeSelf) {
            AppLog.i(TAG, "[AWG] приложение включено в VPN для замера IP, endpoint будет исключён из маршрутов")
        } else {
            AppLog.d(TAG, "[PERAPP] allowlist: $packageName не исключаю — не в списке, идёт напрямую")
        }
        if (providerPerApp) {
            applyPerApp(builder, provider, awgIncludeSelf)
        } else {
            applySettingsPerApp(builder, safeSettings, awgIncludeSelf)
        }
        if (awgIncludeSelf) {
            var excluded = 0
            awgEndpointPrefixes.forEach { prefix ->
                try {
                    builder.excludeRoute(prefix)
                    excluded++
                } catch (e: Exception) {
                    AppLog.e(TAG, "[AWG] excludeRoute(endpoint $prefix) ошибка", e)
                }
            }
            AppLog.i(TAG, "[AWG] endpoint исключён из VPN-маршрутов: $excluded из ${awgEndpointPrefixes.size}")
        }
        if (settings.lan) applyLan(builder)
        if (provider == null) {
            AppLog.d(TAG, "[PARAM] маршрутизация по умолчанию: 0.0.0.0/0, локальные сети в туннеле")
            return
        }
        if (provider.param(Managed.INCLUDE_ALL) != null) {
            if (provider.paramBool(Managed.INCLUDE_ALL)) {
                AppLog.d(TAG, "[PARAM] include-all-networks-enable=true: маршрут по умолчанию 0.0.0.0/0")
            } else {
                AppLog.w(TAG, "[PARAM] include-all-networks-enable=false не реализуемо: Android-туннель всегда ловит 0.0.0.0/0")
            }
        }
        val cidrs = LinkedHashSet<String>()
        if (provider.param(Managed.EXCLUDE_LOCAL) != null) {
            if (provider.paramBool(Managed.EXCLUDE_LOCAL)) {
                cidrs += LOCAL_CIDRS
            } else {
                AppLog.i(TAG, "[PARAM] exclude-local-networks-enable=false: локальные сети остаются в туннеле")
            }
        }
        val routesParam = provider.param(Managed.EXCLUDE_ROUTES)
        if (!routesParam.isNullOrBlank()) {
            val routes = routesParam.split(',').map { it.trim() }.filter { it.isNotEmpty() }
            cidrs += routes
            AppLog.i(TAG, "[PARAM] exclude-routes из подписки: ${routes.size} подсетей")
        }
        if (cidrs.isEmpty()) return
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            AppLog.w(
                TAG,
                "[PARAM] excludeRoute недоступен на API ${Build.VERSION.SDK_INT} (< 33): " +
                    "${cidrs.size} подсетей не исключены"
            )
            return
        }
        var applied = 0
        cidrs.forEach { cidr ->
            val prefix = parseCidr(cidr)
            if (prefix == null) {
                AppLog.w(TAG, "[PARAM] exclude-routes: некорректный CIDR '$cidr', пропуск")
            } else {
                try {
                    builder.excludeRoute(prefix)
                    applied++
                } catch (e: Exception) {
                    AppLog.e(TAG, "[PARAM] excludeRoute($cidr) ошибка", e)
                }
            }
        }
        AppLog.i(TAG, "[PARAM] excludeRoute: $applied из ${cidrs.size} подсетей (${cidrs.joinToString()})")
    }

    /**
     * per-app-proxy-mode: on — allowlist, bypass/off — denylist; per-app-proxy-list-invert меняет местами.
     */
    private fun applyPerApp(builder: Builder, provider: Provider?, includeSelfForAwg: Boolean = false) {
        if (provider == null || !provider.isParamEnabled(Managed.PER_APP_MODE)) return
        val rawMode = provider.param(Managed.PER_APP_MODE) ?: return
        val mode = rawMode.trim().lowercase()
        val allowFromMode = when (mode) {
            "on" -> true
            "bypass", "off" -> false
            else -> {
                AppLog.w(TAG, "[PARAM] per-app-proxy-mode неизвестен: '$rawMode', обычный режим")
                return
            }
        }
        val invert = provider.paramBool(Managed.PER_APP_BYPASS)
        val allow = if (invert) !allowFromMode else allowFromMode
        val packages = provider.param(Managed.PER_APP_LIST).orEmpty()
            .split(',')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
        val installed = packages.filter {
            isPackageInstalled(it) && !(includeSelfForAwg && it == packageName)
        }
        if (installed.size != packages.size) {
            AppLog.w(TAG, "[PARAM] per-app: ${packages.size - installed.size} пакетов не установлены и пропущены")
        }
        installed.forEach { pkg ->
            try {
                if (allow) builder.addAllowedApplication(pkg) else builder.addDisallowedApplication(pkg)
            } catch (e: Exception) {
                AppLog.e(TAG, "[PARAM] per-app: не удалось применить '$pkg'", e)
            }
        }
        if (allow && includeSelfForAwg) {
            try {
                builder.addAllowedApplication(packageName)
            } catch (e: Exception) {
                AppLog.e(TAG, "[AWG] не удалось добавить приложение в allowlist для замера IP", e)
            }
        }
        AppLog.i(
            TAG,
            "[PARAM] per-app ${if (allow) "allow" else "bypass"}: ${installed.size} приложений" +
                if (invert) " (invert)" else ""
        )
    }

    /**
     * per-app из настроек: отдельные списки «через VPN» (allowlist) и «напрямую» (denylist).
     * Если список «через VPN» не пуст, через VPN идут только его приложения; «напрямую» — для остальных.
     * Применяется, только если подписка не передала свой per-app-proxy-mode.
     */
    private fun applySettingsPerApp(
        builder: Builder,
        settings: XraySettings,
        includeSelfForAwg: Boolean = false
    ) {
        val vpnList = settings.perAppVpnList
        val directList = settings.perAppDirectList
        if (vpnList.isEmpty() && directList.isEmpty()) {
            AppLog.d(TAG, "[PERAPP] выключен (оба списка пусты)")
            return
        }
        val allow = vpnList.isNotEmpty()
        val packages = if (allow) vpnList else directList
        val installed = packages.filter { isPackageInstalled(it) }
        if (installed.size != packages.size) {
            AppLog.w(TAG, "[PERAPP] ${packages.size - installed.size} пакетов не установлены и пропущены")
        }
        installed.forEach { pkg ->
            try {
                if (allow) builder.addAllowedApplication(pkg) else builder.addDisallowedApplication(pkg)
            } catch (e: Exception) {
                AppLog.e(TAG, "[PERAPP] не удалось применить '$pkg'", e)
            }
        }
        if (allow && includeSelfForAwg) {
            try {
                builder.addAllowedApplication(packageName)
            } catch (e: Exception) {
                AppLog.e(TAG, "[AWG] не удалось добавить приложение в allowlist для замера IP", e)
            }
        }
        AppLog.i(
            TAG,
            "[PERAPP] ${if (allow) "через VPN (allowlist)" else "напрямую (bypass)"}: ${installed.size} приложений; " +
                "через VPN=${vpnList.size}, напрямую=${directList.size}"
        )
    }

    /** IP-адреса endpoint AmneziaWG для excludeRoute: трафик движка к серверу должен идти мимо VPN. */
    private fun resolveAwgEndpointPrefixes(host: String): List<IpPrefix> {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || host.isBlank()) return emptyList()
        return runCatching {
            InetAddress.getAllByName(host).mapNotNull { addr ->
                val prefix = if (addr.address.size == 4) 32 else 128
                runCatching { IpPrefix(addr, prefix) }.getOrNull()
            }.distinct()
        }.onFailure {
            AppLog.w(TAG, "[AWG] не удалось определить IP endpoint '$host': ${it.message}")
        }.getOrDefault(emptyList())
    }

    /** LAN из настроек: IPv4-only семейство + allowBypass (локальная сеть не блокируется). */
    private fun applyLan(builder: Builder) {
        try {
            builder.allowFamily(OsConstants.AF_INET)
        } catch (e: Exception) {
            AppLog.w(TAG, "[LAN] allowFamily(AF_INET) не удался: ${e.message}", e)
        }
        try {
            builder.allowBypass()
        } catch (e: Exception) {
            AppLog.w(TAG, "[LAN] allowBypass() не удался: ${e.message}", e)
        }
        AppLog.i(TAG, "[LAN] allowFamily(AF_INET) + allowBypass(): локальная сеть не блокируется")
    }

    private fun isPackageInstalled(pkg: String): Boolean = try {
        packageManager.getPackageInfo(pkg, 0)
        true
    } catch (e: Exception) {
        false
    }

    /** "10.0.0.0/8" -> IpPrefix; null, если строка некорректна. */
    private fun parseCidr(cidr: String): IpPrefix? {
        val (address, length) = parseCidrParts(cidr) ?: return null
        return try {
            IpPrefix(InetAddress.getByName(address), length)
        } catch (e: Exception) {
            null
        }
    }

    /** Проверка живости из подписки: HTTP GET через локальный SOCKS xray (порт и UA из настроек). */
    private fun checkUrlViaProxy(url: String, gen: Int, socksPort: Int, userAgent: String) {
        val target = url.trim()
        if (!target.startsWith("http://") && !target.startsWith("https://")) {
            AppLog.w(TAG, "[CHECK] check-url-via-proxy не HTTP(S): схема='${target.substringBefore("://", "?")}', проверка пропущена")
            return
        }
        val startedAt = System.currentTimeMillis()
        AppLog.i(TAG, "[CHECK] GET через SOCKS 127.0.0.1:$socksPort: ${AppLog.maskUrl(target)} (UA=$userAgent)")
        var connection: HttpURLConnection? = null
        try {
            val proxy = Proxy(Proxy.Type.SOCKS, InetSocketAddress("127.0.0.1", socksPort))
            val conn = URL(target).openConnection(proxy) as? HttpURLConnection
                ?: throw IllegalStateException("URL не HTTP(S)")
            connection = conn
            conn.requestMethod = "GET"
            conn.connectTimeout = 10_000
            conn.readTimeout = 10_000
            conn.instanceFollowRedirects = true
            conn.setRequestProperty("User-Agent", userAgent.ifBlank { "Xray/3.5.0" })
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val bytes = stream?.use { it.readBytes() }?.size ?: 0
            if (gen == generation) {
                AppLog.i(
                    TAG,
                    "[CHECK] ответ $code, тело $bytes байт, ${System.currentTimeMillis() - startedAt} мс: ${AppLog.maskUrl(target)}"
                )
            }
        } catch (t: Throwable) {
            AppLog.w(
                TAG,
                "[CHECK] ошибка проверки ${AppLog.maskUrl(target)} за ${System.currentTimeMillis() - startedAt} мс: " +
                    "${t.javaClass.simpleName}: ${t.message}",
                t
            )
        } finally {
            connection?.disconnect()
        }
    }

    private suspend fun statsLoop(gen: Int) {
        AppLog.d(TAG, "[TRAFFIC] тикер запущен (generation=$gen, интервал 1 с, лог раз в 10 с)")
        var tick = 0
        // ядро отдаёт дельты с момента прошлого запроса — накапливаем сами
        var totalUp = 0L
        var totalDown = 0L
        val watchdogEnabled = try {
            DataStoreManager(applicationContext).loadWatchdogEnabled()
        } catch (t: Throwable) {
            AppLog.e(TAG, "[WATCHDOG] не удалось прочитать настройку", t)
            false
        }
        AppLog.i(
            TAG,
            "[WATCHDOG] включён=$watchdogEnabled, порог ${WATCHDOG_IDLE_SECONDS} с, " +
                "максимум перезапусков подряд $MAX_WATCHDOG_RESTARTS"
        )
        var watchdogLastTotal = -1L
        var watchdogLastChangeAt = SystemClock.elapsedRealtime()
        while (true) {
            if (gen != generation) {
                AppLog.d(TAG, "[TRAFFIC] тикер остановлен: generation=$gen устарел (текущая $generation)")
                return
            }
            if (tick % 5 == 0) {
                notifLines = runCatching { DataStoreManager(applicationContext).loadNotificationLines() }.getOrNull() ?: notifLines
            }
            val (up, down) = engine.traffic()
            totalUp += up
            totalDown += down
            RuntimeStatus.upload.value = totalUp
            RuntimeStatus.download.value = totalDown

            // T018: пока handover-координатор восстанавливает сессию, watchdog молчит;
            // при отсутствии сети-замены он остаётся отдельным fallback-перезапуском.
            if (watchdogEnabled && RuntimeStatus.state.value == ConnState.CONNECTED &&
                !handoverCoordinator.isRecoveryInProgress
            ) {
                val total = totalUp + totalDown
                val now = SystemClock.elapsedRealtime()
                if (watchdogLastTotal < 0L || total != watchdogLastTotal) {
                    watchdogLastTotal = total
                    watchdogLastChangeAt = now
                    // трафик пошёл — соединение живо, блокировка исчерпания снимается
                    watchdogExhausted = false
                    if (watchdogRestarts > 0) {
                        AppLog.i(TAG, "[WATCHDOG] трафик возобновился, счётчик перезапусков сброшен")
                        watchdogRestarts = 0
                    }
                } else if (!watchdogExhausted) {
                    val idleSeconds = (now - watchdogLastChangeAt) / 1_000
                    if (idleSeconds >= WATCHDOG_IDLE_SECONDS) {
                        if (watchdogRestarts >= MAX_WATCHDOG_RESTARTS) {
                            watchdogExhausted = true
                            AppLog.w(TAG, "[WATCHDOG] попытки исчерпаны")
                        } else {
                            watchdogRestarts++
                            watchdogLastChangeAt = now
                            val currentId = RuntimeStatus.serverId.value
                            AppLog.w(
                                TAG,
                                "[WATCHDOG] трафика нет $idleSeconds с, переподключаюсь к $currentId"
                            )
                            restartLastSession("[WATCHDOG]", currentId, watchdog = true)
                        }
                    }
                }
            }

            // скорость считаем из дельты ядра за прошедший интервал
            val nowTick = SystemClock.elapsedRealtime()
            val dtMs = nowTick - lastTickMs
            if (lastTickMs > 0L && dtMs > 200L) {
                speedUpBps = up * 1000.0 / dtMs
                speedDownBps = down * 1000.0 / dtMs
            }
            lastTickMs = nowTick

            if (tick++ % 10 == 0) {
                AppLog.d(TAG, "[TRAFFIC] итого upload=$totalUp, download=$totalDown (дельта $up/$down)")
            }
            if ((tick - 1) % 5 == 0) sampleUsageStats(gen)
            // уведомление обновляем каждую секунду, чтобы время и скорость тикали
            val pingWindow = SystemClock.elapsedRealtime() < pingResultUntil
            if (!pingWindow) {
                updateNotification(notificationText())
            }
            // внешний IP перепроверяем раз в 5 минут, пока туннель активен
            val ipTickNow = SystemClock.elapsedRealtime()
            if (ipTickNow - lastIpTickMs >= IP_REFRESH_MS) {
                lastIpTickMs = ipTickNow
                if (gen == generation) {
                    scope.launch { refreshExitIp(gen, currentSocksPort) }
                }
            }
            // опрос ядра раз в секунду (по просьбе: строка уведомления обновляется каждую секунду)
            delay(1_000)
        }
    }

    private fun stopTunnel() {
        AppLog.i(TAG, "[SERVICE] stopTunnel: generation=$generation, state=${RuntimeStatus.state.value}")
        generation++
        // T013: централизованное завершение наблюдения handover (ACTION_STOP/onRevoke).
        teardownHandover("stop-tunnel")
        connectJob?.cancel()
        statsJob?.cancel()
        pingJob?.cancel()
        connectJob = null
        statsJob = null
        pingJob = null
        pingResultUntil = 0L
        watchdogRestarts = 0
        watchdogExhausted = false
        RuntimeStatus.reset()
        lastNotificationText = null
        AppLog.d(TAG, "[SERVICE] stopTunnel: RuntimeStatus сброшен, освобождаю ресурсы, потом останов сервиса")
        val stopRequestedAt = System.currentTimeMillis()
        // Сначала реально снимаем туннель (TUN + ядро), только потом теряем foreground и останавливаем сервис.
        // Иначе система может убить процесс в середине очистки и VPN-интерфейс останется поднятым.
        releaseScope.launch {
            session.withLock { releaseTunnel() }
            AppLog.i(TAG, "[SERVICE] stopTunnel: туннель снят за ${System.currentTimeMillis() - stopRequestedAt} мс")
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
    }

    // === specs/004-network-handover: мост ProxyService <-> координатор (T006/T007/T012/T013/T017/T020) ===

    /** Текущая физическая сеть для привязки туннеля (T008); null — наблюдение недоступно или сеть потеряна. */
    private fun handoverUpstreamNetwork(): Network? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) handoverMonitor.currentNetwork() else null

    /** Не оставляем живой TUN привязанным к исчезнувшей сети: до пересоздания идём по системному default. */
    private fun bindHandoverUnderlying(snapshot: NetworkSnapshot) {
        if (tun == null && !tunnelStarted && !awgActive) return
        val network = snapshot.selected?.let { handoverMonitor.networkFor(it.token) }
        runCatching { setUnderlyingNetworks(network?.let { arrayOf(it) }) }
            .onFailure { AppLog.w(TAG, "[HANDOVER] не удалось обновить underlying network", it) }
    }

    /** Явный старт пользователя: новое наблюдение + новая логическая сессия (только ACTION_START/ACTION_RECONNECT, T006). */
    private fun beginHandoverSession() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
            AppLog.i(TAG, "[HANDOVER] наблюдение недоступно ниже Android 12, сессия handover не создаётся")
            return
        }
        val sid = ++handoverSessionSeq
        handoverSessionId = sid
        val started = handoverMonitor.start { snapshot ->
            val current = handoverSessionId ?: return@start
            bindHandoverUnderlying(snapshot)
            applyHandoverCommands(handoverCoordinator.onSnapshot(current, SystemClock.elapsedRealtime(), snapshot))
        }
        AppLog.i(
            TAG,
            "[HANDOVER] session start sid=$sid, monitorStarted=$started, " +
                "baselineToken=${handoverMonitor.currentSnapshot()?.selected?.token}"
        )
        applyHandoverCommands(
            handoverCoordinator.beginUserSession(sid, SystemClock.elapsedRealtime(), handoverMonitor.currentSnapshot()?.selected)
        )
    }

    /** Централизованное завершение наблюдения: STOP/onRevoke/итоговая остановка/onDestroy (T013). */
    private fun teardownHandover(reason: String) {
        val sid = handoverSessionId
        handoverSessionId = null
        activeAutoRequestId = null
        cancelHandoverTimer()
        // Снимаем и таймер, и ещё не выполненные команды старой сессии.
        handoverHandler.removeCallbacksAndMessages(null)
        handoverMonitor.stop()
        if (sid != null) {
            AppLog.i(TAG, "[HANDOVER] session end sid=$sid, reason=$reason")
            applyHandoverCommands(handoverCoordinator.endSession(sid))
        }
    }

    private fun cancelHandoverTimer() {
        handoverTimerRunnable?.let { handoverHandler.removeCallbacks(it) }
        handoverTimerRunnable = null
        handoverTimerId = -1L
    }

    /** Команды координатора применяются на главном Handler (единый текущий Runnable таймера, T006). */
    private fun applyHandoverCommands(commands: List<HandoverCommand>) {
        if (commands.isEmpty()) return
        val apply = Runnable { for (cmd in commands) applyHandoverCommand(cmd) }
        if (Looper.myLooper() == Looper.getMainLooper()) apply.run() else handoverHandler.post(apply)
    }

    private fun applyHandoverCommand(cmd: HandoverCommand) {
        when (cmd) {
            is HandoverCommand.Schedule -> {
                if (handoverSessionId != cmd.sessionId) {
                    AppLog.i(TAG, "[HANDOVER] schedule пропущен: устаревшая сессия sid=${cmd.sessionId}")
                    return
                }
                cancelHandoverTimer()
                handoverTimerId = cmd.timerId
                val delayMs = (cmd.dueAtMs - SystemClock.elapsedRealtime()).coerceAtLeast(0L)
                val runnable = Runnable {
                    handoverTimerRunnable = null
                    if (handoverSessionId != cmd.sessionId || handoverTimerId != cmd.timerId) return@Runnable
                    AppLog.i(TAG, "[HANDOVER] timer fired sid=${cmd.sessionId} timer=${cmd.timerId}")
                    applyHandoverCommands(
                        handoverCoordinator.onTimer(cmd.sessionId, cmd.timerId, SystemClock.elapsedRealtime())
                    )
                }
                handoverTimerRunnable = runnable
                AppLog.i(TAG, "[HANDOVER] debounce scheduled sid=${cmd.sessionId} timer=${cmd.timerId} dueInMs=$delayMs")
                handoverHandler.postDelayed(runnable, delayMs)
            }

            is HandoverCommand.CancelTimer -> {
                if (handoverSessionId != cmd.sessionId) return
                AppLog.i(TAG, "[HANDOVER] timer cancelled sid=${cmd.sessionId}")
                cancelHandoverTimer()
            }

            is HandoverCommand.StartAutomatic -> startAutomatic(cmd)

            is HandoverCommand.CancelActive -> {
                AppLog.i(TAG, "[HANDOVER] cancel-active sid=${cmd.sessionId} req=${cmd.requestId} reason=${cmd.reason}")
                if (handoverSessionId == cmd.sessionId && activeAutoRequestId == cmd.requestId) {
                    activeAutoRequestId = null
                    // Старая попытка больше не имеет права опубликовать CONNECTED или запустить тикер.
                    generation++
                    connectJob?.cancel()
                    statsJob?.cancel()
                }
            }

            is HandoverCommand.FinalFailure -> {
                if (handoverSessionId != cmd.sessionId) {
                    AppLog.i(TAG, "[HANDOVER] final-failure пропущен: устаревшая сессия sid=${cmd.sessionId}")
                    return
                }
                AppLog.w(TAG, "[HANDOVER] попытки исчерпаны sid=${cmd.sessionId}, итоговая ошибка")
                teardownHandover("exhausted")
                RuntimeStatus.state.value = ConnState.ERROR
                RuntimeStatus.error.value = HANDOVER_EXHAUSTED_ERROR
                updateNotification(notificationText())
                stopSelf()
            }
        }
    }

    /** Запуск автоматической попытки: пересоздаёт последнее пользовательское подключение (T007/T012). */
    private fun startAutomatic(cmd: HandoverCommand.StartAutomatic) {
        if (handoverSessionId != cmd.sessionId) {
            AppLog.i(TAG, "[HANDOVER] start пропущен: устаревшая сессия sid=${cmd.sessionId}")
            return
        }
        val snapshot = handoverMonitor.currentSnapshot()?.selected
        AppLog.i(
            TAG,
            "[HANDOVER] START sid=${cmd.sessionId} req=${cmd.requestId} attempt=${cmd.attempt} " +
                "targetToken=${cmd.targetToken} transport=${snapshot?.transports} validated=${snapshot?.validated} generation=$generation"
        )
        val request = lastUserRequest
        if (request == null) {
            AppLog.w(TAG, "[HANDOVER] нет пользовательского запроса для пересоздания, attempt FAILED")
            activeAutoRequestId = cmd.requestId
            reportAutoAttemptFinished(AutoAttempt(cmd.sessionId, cmd.requestId), AttemptOutcome.FAILED, generation)
            return
        }
        startSession(request.serverId, request.providerId, request.group, AutoAttempt(cmd.sessionId, cmd.requestId))
    }

    /**
     * Донесёт итог авто-попытки координатору (T007/T017/T018): только текущее поколение, сессия и
     * идентификатор запроса; при успехе сбрасывает счётчики watchdog и логирует фактический baseline.
     */
    private fun reportAutoAttemptFinished(auto: AutoAttempt?, outcome: AttemptOutcome, gen: Int) {
        if (auto == null || gen != generation) return
        if (handoverSessionId != auto.sessionId || activeAutoRequestId != auto.requestId) return
        // Итог и снимок сети должны менять состояние в одном потоке: иначе уже отменённая
        // попытка могла бы очистить activeAutoRequestId у нового запроса.
        val complete = Runnable {
            if (gen != generation || handoverSessionId != auto.sessionId || activeAutoRequestId != auto.requestId) return@Runnable
            if (!handoverCoordinator.isAttemptActive(auto.sessionId, auto.requestId)) return@Runnable
            activeAutoRequestId = null
            val now = SystemClock.elapsedRealtime()
            if (outcome == AttemptOutcome.SUCCEEDED) {
                watchdogRestarts = 0
                watchdogExhausted = false
                AppLog.i(TAG, "[HANDOVER] CONNECTED sid=${auto.sessionId} req=${auto.requestId} baselineToken=${handoverCoordinator.baselineToken} elapsedRealtime=$now")
            } else {
                AppLog.i(TAG, "[HANDOVER] FAILED sid=${auto.sessionId} req=${auto.requestId} generation=$gen")
            }
            applyHandoverCommands(handoverCoordinator.onAttemptFinished(auto.sessionId, auto.requestId, outcome, now))
        }
        if (Looper.myLooper() == Looper.getMainLooper()) complete.run() else handoverHandler.post(complete)
    }

    /** Успех ручного подключения или watchdog сообщает координатору фактический baseline. */
    private fun reportExternalTunnelEstablished(auto: AutoAttempt?, gen: Int) {
        if (auto != null) {
            reportAutoAttemptFinished(auto, AttemptOutcome.SUCCEEDED, gen)
            return
        }
        if (gen != generation) return
        val sid = handoverSessionId ?: return
        val now = SystemClock.elapsedRealtime()
        val selected = handoverMonitor.currentSnapshot()?.selected
        AppLog.i(TAG, "[HANDOVER] ESTABLISHED sid=$sid gen=$gen baselineToken=${selected?.token} elapsedRealtime=$now")
        applyHandoverCommands(handoverCoordinator.onTunnelEstablishedExternally(sid, now, selected))
    }

    private fun ensureGeoAssets(): String = GeoAssets.ensure(this)

    private fun releaseTunnel() {
        AppLog.d(TAG, "[SERVICE] releaseTunnel: tunnelStarted=$tunnelStarted, tun=${tun?.fd}, awg=$awgActive")
        runCatching { setUnderlyingNetworks(null) }
        if (awgActive) {
            try {
                AppLog.i(TAG, "[AWG] отключение: тип=${activeConnectionLabel ?: "AmneziaWG"}, причина=releaseTunnel")
                AwgEngineClient.stop()
                AppLog.d(TAG, "[SERVICE] releaseTunnel: движок AmneziaWG остановлен")
            } catch (e: Exception) {
                AppLog.e(TAG, "[SERVICE] releaseTunnel: ошибка остановки AmneziaWG", e)
            }
            awgActive = false
        }
        if (tunnelStarted) {
            try {
                HevTunnel.stop()
                AppLog.d(TAG, "[SERVICE] releaseTunnel: TProxyStopService выполнен")
            } catch (e: Exception) {
                AppLog.e(TAG, "[SERVICE] releaseTunnel: TProxyStopService ошибка", e)
            }
            tunnelStarted = false
        }
        val engineStoppedAt = System.currentTimeMillis()
        // tun закрываем даже если остановка ядра бросила исключение: иначе fd утечёт.
        runCatching { engine.stop() }.onFailure {
            AppLog.e(TAG, "[SERVICE] releaseTunnel: ошибка остановки ядра", it)
        }
        AppLog.d(TAG, "[SERVICE] releaseTunnel: ядро остановлено за ${System.currentTimeMillis() - engineStoppedAt} мс")
        try {
            tun?.close()
            AppLog.d(TAG, "[SERVICE] releaseTunnel: tun закрыт")
        } catch (e: Exception) {
            AppLog.e(TAG, "[SERVICE] releaseTunnel: ошибка закрытия tun", e)
        }
        tun = null
        activeConnectionLabel = null
        AppLog.d(TAG, "[SERVICE] releaseTunnel: ресурсы освобождены")
    }

    private fun ensureForeground() {
        AppLog.d(TAG, "[SERVICE] startForeground (channel=$CHANNEL_ID)")
        notifLines = runCatching {
            kotlinx.coroutines.runBlocking { DataStoreManager(this@ProxyService).loadNotificationLines() }
        }.getOrElse { null }
        startForeground(NOTIFICATION_ID, buildNotification(notificationText()))
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Прокси",
                NotificationManager.IMPORTANCE_LOW
            ).apply { setShowBadge(false) }
            getSystemService(NotificationManager::class.java)?.createNotificationChannel(channel)
            AppLog.d(TAG, "[SERVICE] канал уведомлений создан: $CHANNEL_ID")
        }
    }

    private fun buildNotification(text: String = "Прокси активен"): Notification {
        val pendingIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        // Строки «скорость / трафик / подключение / время» — каждая с новой строки.
        val lines = text.split('\n').filter { it.isNotBlank() }
        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle(
                when (RuntimeStatus.state.value) {
                    ConnState.CONNECTED -> getString(R.string.notif_title_connected)
                    ConnState.DISCONNECTED -> getString(R.string.notif_title_disconnected)
                    else -> getString(R.string.notif_title_connecting)
                }
            )
            .setSmallIcon(R.drawable.ic_tile_logo)
            .setContentIntent(pendingIntent)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
        if (lines.isNotEmpty()) {
            builder.setStyle(NotificationCompat.BigTextStyle().bigText(lines.joinToString("\n")))
        }
        // requestCode у каждого действия свой, иначе PendingIntent'ы перезаписывают друг друга.
        when (RuntimeStatus.state.value) {
            ConnState.CONNECTED -> builder
                .addAction(0, getString(R.string.notif_action_disconnect), servicePendingIntent(1, ACTION_STOP))
                .addAction(0, getString(R.string.notif_action_reconnect), servicePendingIntent(2, ACTION_RECONNECT))
                .addAction(0, getString(R.string.notif_action_ping), servicePendingIntent(3, ACTION_PING))
            ConnState.DISCONNECTED -> builder
                .addAction(0, getString(R.string.notif_action_connect), servicePendingIntent(4, ACTION_START))
            else -> builder
                .addAction(0, getString(R.string.notif_action_disconnect), servicePendingIntent(1, ACTION_STOP))
        }
        return builder.build()
    }

    private fun servicePendingIntent(requestCode: Int, action: String): PendingIntent =
        PendingIntent.getService(
            this,
            requestCode,
            Intent(this, ProxyService::class.java).setAction(action),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

    /** Обновляет текст уведомления только когда он изменился (экономия батареи). */
    private fun updateNotification(text: String) {
        if (text == lastNotificationText) return
        lastNotificationText = text
        runCatching {
            getSystemService(NotificationManager::class.java)
                ?.notify(NOTIFICATION_ID, buildNotification(text))
        }
    }

    /** Собирает многострочный текст уведомления по настройкам пользователя. */
    private fun notificationText(): String {
        val lines = notifLines ?: return "${connectionLabel()} · ${trafficText()}"
        val parts = ArrayList<String>(5)
        if (lines.connection) parts += "Подключение: ${connectionLabel()}"
        if (lines.ip) {
            val ip = exitIp
            if (!ip.isNullOrBlank()) parts += getString(R.string.notif_ip_value, ip)
        }
        if (lines.speed) parts += "Скорость: ${speedText()}"
        if (lines.traffic) parts += "Передано: ${trafficText()}"
        if (lines.duration && connectedAtMs > 0) parts += "Время: ${durationText()}"
        // Пусто — значит пользователь отключил все строки: текст не подставляем,
        // иначе в уведомлении дублируется название приложения из шапки.
        return parts.joinToString("\n")
    }

    /** Внешний IP берём через туннель: сразу после подключения (параллельно все проверки) и дальше раз в 5 минут. */
    private suspend fun refreshExitIp(gen: Int, socksPort: Int, useSocks: Boolean = true) {
        val now = System.currentTimeMillis()
        if (exitIp != null && now - exitIpAtMs < IP_REFRESH_MS) return
        if (exitIpRefreshing) return
        exitIpRefreshing = true
        val proxy = if (useSocks) Proxy(Proxy.Type.SOCKS, InetSocketAddress("127.0.0.1", socksPort)) else null
        val results = kotlinx.coroutines.channels.Channel<Pair<String, String>?>(kotlinx.coroutines.channels.Channel.UNLIMITED)
        val jobs = IP_CHECK_URLS.map { url ->
            scope.launch(Dispatchers.IO) {
                var connection: HttpURLConnection? = null
                try {
                    val conn = (if (proxy != null) URL(url).openConnection(proxy) else URL(url).openConnection())
                        as? HttpURLConnection ?: throw IllegalStateException("URL не HTTP(S)")
                    connection = conn
                    conn.requestMethod = "GET"
                    conn.instanceFollowRedirects = true
                    conn.connectTimeout = IP_CHECK_TIMEOUT_MS
                    conn.readTimeout = IP_CHECK_TIMEOUT_MS
                    conn.setRequestProperty("User-Agent", "Xray/3.5.0")
                    conn.setRequestProperty("Accept", "text/plain, */*")
                    val raw = conn.inputStream.use { it.readBytes().toString(Charsets.UTF_8) }.trim()
                    val value = raw.takeIf { it.length in 7..15 && it.count { c -> c == '.' } == 3 }
                        ?: IPV4_REGEX.find(raw)?.value
                    if (value != null) {
                        results.trySend(URL(url).host to value)
                    } else {
                        AppLog.w(TAG, "[IP] ${URL(url).host}: ответ не похож на IP: ${raw.take(120)}")
                        results.trySend(null)
                    }
                } catch (t: Throwable) {
                    AppLog.w(TAG, "[IP] ${URL(url).host} через SOCKS: ${t.javaClass.simpleName}: ${t.message}")
                    results.trySend(null)
                } finally {
                    connection?.disconnect()
                }
            }
        }
        try {
            var remaining = jobs.size
            var found: Pair<String, String>? = null
            while (remaining > 0 && found == null) {
                val result = results.receive()
                remaining--
                if (result != null) found = result
            }
            if (gen == generation) {
                if (found != null) {
                    exitIp = found.second
                    exitIpAtMs = System.currentTimeMillis()
                    AppLog.i(TAG, "[IP] внешний адрес: ${found.second} (источник ${found.first})")
                    updateNotification(notificationText())
                } else {
                    AppLog.w(TAG, "[IP] не удалось получить внешний адрес: все проверки завершились ошибкой")
                }
            }
        } finally {
            jobs.forEach { it.cancel() }
            exitIpRefreshing = false
        }
    }

    private fun speedText(): String {
        if (connectedAtMs <= 0L) return getString(R.string.notification_none)
        return "${formatTraffic(speedUpBps.toLong())}/с ↑ · ${formatTraffic(speedDownBps.toLong())}/с ↓"
    }

    private fun durationText(): String {
        val seconds = ((System.currentTimeMillis() - connectedAtMs) / 1000).coerceAtLeast(0)
        val h = seconds / 3600
        val m = (seconds % 3600) / 60
        val s = seconds % 60
        return if (h > 0) String.format("%d:%02d:%02d", h, m, s) else String.format("%02d:%02d", m, s)
    }

    private fun connectionLabel(): String {
        activeConnectionLabel?.let { return it }
        val id = RuntimeStatus.serverId.value ?: return "VPN"
        val group = id.substringAfter('|', "")
        return group.ifBlank { "VPN" }
    }

    private fun trafficText(): String {
        val up = formatTraffic(RuntimeStatus.upload.value)
        val down = formatTraffic(RuntimeStatus.download.value)
        return "$up ↑ · $down ↓"
    }

    private fun formatTraffic(bytes: Long): String = when {
        bytes >= 1L shl 40 -> String.format("%.1f ТБ", bytes / (1L shl 40).toDouble())
        bytes >= 1L shl 30 -> String.format("%.1f ГБ", bytes / (1L shl 30).toDouble())
        bytes >= 1L shl 20 -> String.format("%.1f МБ", bytes / (1L shl 20).toDouble())
        bytes >= 1L shl 10 -> String.format("%.0f КБ", bytes / (1L shl 10).toDouble())
        else -> "$bytes Б"
    }

    companion object {
        const val ACTION_START = "com.xrayclient.app.action.START"
        const val ACTION_STOP = "com.xrayclient.app.action.STOP"
        const val ACTION_RECONNECT = "com.xrayclient.app.action.RECONNECT"
        const val ACTION_PING = "com.xrayclient.app.action.PING"
        const val EXTRA_SERVER_ID = "server_id"
        const val EXTRA_PROVIDER_ID = "provider_id"
        const val EXTRA_GROUP = "group"

        private const val CHANNEL_ID = "proxy_service"
        private const val NOTIFICATION_ID = 1
        private const val TAG = "ProxyService"

        private const val PING_TIMEOUT_MS = 1500
        private const val PING_RESULT_RESET_MS = 10_000L

        /** Watchdog: сколько секунд без изменения трафика считать простоем. */
        private const val WATCHDOG_IDLE_SECONDS = 30L
        private const val MAX_WATCHDOG_RESTARTS = 3

        /** Итоговое сообщение при исчерпании попыток авто-восстановления (T017; без текста исключений). */
        private const val HANDOVER_EXHAUSTED_ERROR = "Автоматическое восстановление соединения исчерпало попытки"

        private const val DEFAULT_SOCKS_PORT = 10808

        /** Куда обращаемся за внешним IP (первый доступный) и как часто повторяем, пока туннель активен. */
        private val IP_CHECK_URLS = listOf(
            // только домены, которые маршрутизируются через прокси (Amazon-эндпоинты уходят DIRECT)
            "https://ifconfig.me/ip",
            "https://api.ipify.org",
            "https://icanhazip.com",
            "http://ip-api.com/line?fields=query"
        )
        private val IPV4_REGEX = Regex("""\b(?:\d{1,3}\.){3}\d{1,3}\b""")
        private const val IP_REFRESH_MS = 5 * 60_000L
        private const val EXIT_IP_RETRY_DELAY_MS = 5_000L
        /** Узел балансировщика может выходить на связь около 4–5 с; 4 с обрывали первый ответ. */
        private const val IP_CHECK_TIMEOUT_MS = 10_000
        private const val DEFAULT_HTTP_PORT = 10809
        private const val DEFAULT_DNS_PORT = 10853
        private const val DEFAULT_MUX_CONCURRENCY = 8
        private val MUX_QUIC_VALUES = setOf("reject", "allow", "skip")

        /** "group:<providerId>|<group>" -> providerId/group; null для обычного узла. */
        internal fun groupKeyOf(serverId: String): Pair<String, String>? {
            if (!serverId.startsWith("group:")) return null
            val rest = serverId.removePrefix("group:")
            val providerId = rest.substringBefore('|', "")
            val group = rest.substringAfter('|', "")
            if (providerId.isBlank() || group.isBlank()) return null
            return providerId to group
        }

        /** mux-quic из настроек/подписки: "accept" -> "allow", неизвестное -> "skip". */
        internal fun normalizeMuxQuic(raw: String): String {
            val normalized = raw.trim().lowercase().let { if (it == "accept") "allow" else it }
            return if (normalized in MUX_QUIC_VALUES) normalized else "skip"
        }

        /** Строковая проверка CIDR; null, если адрес/длина некорректны. IpPrefix строит вызывающий. */
        internal fun parseCidrParts(cidr: String): Pair<String, Int>? {
            val address = cidr.substringBefore('/').trim()
            val length = cidr.substringAfter('/', "").trim().toIntOrNull() ?: return null
            if (address.isEmpty() || length !in 0..32) return null
            return address to length
        }

        /** Параметры Xray, которые на Android применить нельзя (пишем в лог при старте). */
        private val UNSUPPORTED_PARAMS = setOf(
            "tun-mode",
            "tun-type",
            "xray-tun-enable",
            "change-user-agent",
            "block-bind-to-tunnel-enable",
            "hide-vpn-icon",
            "manual-block-user-agent"
        )

        private val UNSUPPORTED_PREFIXES = listOf(
            "fragmentation-",
            "noises-",
            "http-auth-",
            "autoswitch-",
            "server-address-resolve-"
        )

        /** Локальные сети, которые обычно исключают из туннеля. */
        private val LOCAL_CIDRS = listOf(
            "10.0.0.0/8",
            "172.16.0.0/12",
            "192.168.0.0/16",
            "169.254.0.0/16",
            "127.0.0.0/8"
        )
    }
}