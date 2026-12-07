package com.xrayclient.app.service

import android.content.Intent
import android.graphics.drawable.Icon
import android.os.Build
import android.os.SystemClock
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import androidx.core.content.ContextCompat
import com.xrayclient.app.MainActivity
import com.xrayclient.app.R
import com.xrayclient.app.core.ConnState
import com.xrayclient.app.core.RuntimeStatus
import com.xrayclient.app.data.DataStoreManager
import com.xrayclient.app.util.AppLog
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Плитка в панели быстрых настроек: тап — подключиться к последнему узлу / отключиться.
 * Долгое нажатие открывает приложение (система шлёт QS_TILE_PREFERENCES, Android 13+).
 */
class TunnelTileService : TileService() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var stateJob: Job? = null
    private var lastTapAt = 0L

    override fun onStartListening() {
        super.onStartListening()
        updateTile()
        stateJob?.cancel()
        stateJob = scope.launch {
            RuntimeStatus.state.collect {
                withContext(Dispatchers.Main) { updateTile() }
            }
        }
    }

    override fun onStopListening() {
        stateJob?.cancel()
        stateJob = null
        super.onStopListening()
    }

    override fun onClick() {
        super.onClick()
        // На Android 13+ долгое нажатие обрабатывает система (QS_TILE_PREFERENCES),
        // поэтому тап сразу переключает туннель. На старых версиях оставляем
        // двойной тап как способ открыть приложение.
        val now = SystemClock.elapsedRealtime()
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU && now - lastTapAt < DOUBLE_TAP_MS) {
            lastTapAt = 0L
            AppLog.d(TAG, "плитка: двойной тап — открываю приложение")
            openApp()
            return
        }
        lastTapAt = now
        toggleTunnel()
    }

    private fun openApp() {
        val intent = Intent(this, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { startActivityAndCollapse(intent) }
            .onFailure { runCatching { startActivity(intent) } }
    }

    private fun toggleTunnel() {
        val connected = RuntimeStatus.state.value == ConnState.CONNECTED ||
            RuntimeStatus.state.value == ConnState.CONNECTING
        if (connected) {
            AppLog.d(TAG, "плитка: отключение")
            startService(
                Intent(this, ProxyService::class.java).setAction(ProxyService.ACTION_STOP)
            )
            updateTile()
            return
        }

        scope.launch {
            // Разрешение VPN спрашивается только из Activity: без него открываем приложение.
            val needsConsent = runCatching { android.net.VpnService.prepare(this@TunnelTileService) }
                .getOrNull() != null
            if (needsConsent) {
                AppLog.i(TAG, "плитка: нет разрешения VPN — открываю приложение")
                withContext(Dispatchers.Main) { openApp() }
                return@launch
            }
            val serverId = runCatching { DataStoreManager(applicationContext).loadLastServerId() }
                .getOrNull()
            if (serverId.isNullOrBlank()) {
                AppLog.w(TAG, "плитка: нет последнего узла")
                withContext(Dispatchers.Main) { updateTile() }
                return@launch
            }
            AppLog.d(TAG, "плитка: подключение к последнему узлу $serverId")
            val groupSplit = serverId.removePrefix("group:").split('|', limit = 2)
            val isGroup = serverId.startsWith("group:") && groupSplit.size == 2
            val intent = Intent(applicationContext, ProxyService::class.java)
                .setAction(ProxyService.ACTION_START)
                .putExtra(ProxyService.EXTRA_SERVER_ID, serverId)
            if (isGroup) {
                intent.putExtra(ProxyService.EXTRA_PROVIDER_ID, groupSplit[0])
                intent.putExtra(ProxyService.EXTRA_GROUP, groupSplit[1])
            }
            runCatching {
                ContextCompat.startForegroundService(applicationContext, intent)
            }.onFailure { AppLog.e(TAG, "плитка: не удалось запустить сервис", it) }
            withContext(Dispatchers.Main) { updateTile() }
        }
    }

    override fun onDestroy() {
        stateJob?.cancel()
        scope.cancel()
        super.onDestroy()
    }

    private fun updateTile() {
        val tile = qsTile ?: return
        val connected = RuntimeStatus.state.value == ConnState.CONNECTED
        val connecting = RuntimeStatus.state.value == ConnState.CONNECTING
        tile.state = when {
            connected -> Tile.STATE_ACTIVE
            connecting -> Tile.STATE_UNAVAILABLE
            else -> Tile.STATE_INACTIVE
        }
        tile.label = getString(R.string.app_name)
        tile.subtitle = getString(
            when {
                connected -> R.string.tile_connected
                connecting -> R.string.tile_connecting
                else -> R.string.tile_disconnected
            }
        )
        tile.icon = Icon.createWithResource(this, R.drawable.ic_tile_logo)
        tile.updateTile()
    }

    private companion object {
        const val TAG = "QuickTile"
        const val DOUBLE_TAP_MS = 450L
    }
}
