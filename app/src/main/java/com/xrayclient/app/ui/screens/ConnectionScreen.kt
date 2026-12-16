package com.xrayclient.app.ui.screens

import android.app.Activity
import android.content.Intent
import android.net.VpnService
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.navigation.NavController
import com.xrayclient.app.R
import com.xrayclient.app.core.ConnState
import com.xrayclient.app.core.RuntimeStatus
import com.xrayclient.app.data.DataStoreManager
import com.xrayclient.app.model.Server
import com.xrayclient.app.service.ProxyService
import com.xrayclient.app.ui.components.GradientButton
import com.xrayclient.app.ui.components.GradientTitle
import com.xrayclient.app.ui.components.XrayBackground
import com.xrayclient.app.ui.components.PulseDot
import com.xrayclient.app.ui.tv.LocalTvMode
import com.xrayclient.app.ui.tv.tvFocus
import com.xrayclient.app.util.AppLog
import kotlinx.coroutines.delay
import java.util.Locale

private const val TAG = "ConnectionScreen"

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ConnectionScreen(
    navController: NavController,
    serverId: String
) {
    val context = LocalContext.current
    val dataStoreManager = remember { DataStoreManager(context.applicationContext) }

    var server by remember { mutableStateOf<Server?>(null) }
    var isLoaded by remember { mutableStateOf(false) }
    var elapsedSeconds by remember { mutableLongStateOf(0L) }

    val state by RuntimeStatus.state.collectAsState()
    // На ТВ фокус сразу на главной кнопке: иначе пульт начинает с верхней панели.
    val tvActive = LocalTvMode.current
    val connectFocus = remember { FocusRequester() }
    LaunchedEffect(tvActive) {
        if (tvActive) runCatching { connectFocus.requestFocus() }
    }
    val activeServerId by RuntimeStatus.serverId.collectAsState()
    val upload by RuntimeStatus.upload.collectAsState()
    val download by RuntimeStatus.download.collectAsState()
    val error by RuntimeStatus.error.collectAsState()

    LaunchedEffect(serverId) {
        server = dataStoreManager.loadServers().firstOrNull { it.id == serverId }
        isLoaded = true
    }

    fun startProxy() {
        val target = server ?: run {
            AppLog.w(TAG, "[UI] startProxy: сервер не загружен")
            return
        }
        AppLog.i(TAG, "[UI] startProxy: serverId=${target.id}, ${target.address}:${target.port}")
        val intent = Intent(context, ProxyService::class.java)
            .setAction(ProxyService.ACTION_START)
            .putExtra(ProxyService.EXTRA_SERVER_ID, target.id)
        ContextCompat.startForegroundService(context, intent)
    }

    val vpnPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        AppLog.d(TAG, "[UI] VpnService.prepare результат: resultCode=${result.resultCode}")
        if (result.resultCode == Activity.RESULT_OK) {
            startProxy()
        } else {
            Toast.makeText(
                context,
                context.getString(R.string.error_vpn_permission),
                Toast.LENGTH_LONG
            ).show()
        }
    }

    fun connect() {
        val prepareIntent = VpnService.prepare(context)
        AppLog.d(TAG, "[UI] connect: подготовка VPN ${if (prepareIntent == null) "не требуется" else "требуется разрешение"}")
        if (prepareIntent != null) {
            vpnPermissionLauncher.launch(prepareIntent)
        } else {
            startProxy()
        }
    }

    fun disconnect() {
        AppLog.i(TAG, "[UI] disconnect: отправляю ACTION_STOP")
        context.startService(
            Intent(context, ProxyService::class.java).setAction(ProxyService.ACTION_STOP)
        )
    }

    val isThisServerActive = activeServerId == serverId
    val isConnected = isThisServerActive && state == ConnState.CONNECTED
    val isConnecting = isThisServerActive && state == ConnState.CONNECTING
    val hasError = isThisServerActive && state == ConnState.ERROR

    LaunchedEffect(state, activeServerId) {
        if (state == ConnState.CONNECTED && activeServerId == serverId) {
            elapsedSeconds = 0L
            while (true) {
                delay(1000)
                elapsedSeconds += 1
            }
        } else {
            elapsedSeconds = 0L
        }
    }

    val scheme = MaterialTheme.colorScheme
    val cardShape = MaterialTheme.shapes.medium
    val panelBrush = Brush.linearGradient(
        listOf(scheme.surface.copy(alpha = 0.92f), scheme.primary.copy(alpha = 0.12f))
    )

    XrayBackground {
    Scaffold(
        containerColor = Color.Transparent,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent),
                title = {
                    GradientTitle(server?.name?.ifBlank { server?.address.orEmpty() } ?: "")
                },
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

        val current = server
        if (current == null) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .padding(32.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = stringResource(R.string.server_not_found),
                    textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.bodyLarge
                )
            }
            return@Scaffold
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(16.dp)
                .verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(color = scheme.surface, shape = cardShape)
                    .background(brush = panelBrush, shape = cardShape),
                shape = cardShape,
                colors = CardDefaults.cardColors(containerColor = Color.Transparent)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    InfoRow(
                        label = stringResource(R.string.protocol),
                        value = current.protocol.name
                    )
                    InfoRow(
                        label = stringResource(R.string.server_address),
                        value = "${current.address}:${current.port}"
                    )
                    InfoRow(
                        label = stringResource(R.string.field_tls),
                        value = current.tls.uppercase(Locale.getDefault())
                    )
                }
            }

            Spacer(Modifier.height(24.dp))

            StatusIndicator(
                state = state,
                isThisServerActive = isThisServerActive,
                elapsedSeconds = elapsedSeconds
            )

            Spacer(Modifier.height(24.dp))

            if (isConnected || isConnecting) {
                Button(
                    onClick = { disconnect() },
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 56.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error
                    )
                ) {
                    if (isConnecting) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(20.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onError
                        )
                        Spacer(Modifier.width(10.dp))
                    }
                    Text(
                        text = stringResource(R.string.disconnect),
                        style = MaterialTheme.typography.titleMedium
                    )
                }
            } else {
                GradientButton(
                    text = stringResource(R.string.connect),
                    onClick = { connect() },
                    modifier = Modifier
                        .tvFocus()
                        .focusRequester(connectFocus)
                )
            }

            if (isConnected) {
                Spacer(Modifier.height(16.dp))
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(color = scheme.surface, shape = cardShape)
                        .background(brush = panelBrush, shape = cardShape),
                    shape = cardShape,
                    colors = CardDefaults.cardColors(containerColor = Color.Transparent)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        horizontalArrangement = Arrangement.SpaceEvenly
                    ) {
                        TrafficItem(
                            icon = {
                                Icon(Icons.Default.CloudUpload, contentDescription = null)
                            },
                            label = stringResource(R.string.upload),
                            value = formatBytes(upload)
                        )
                        TrafficItem(
                            icon = {
                                Icon(Icons.Default.CloudDownload, contentDescription = null)
                            },
                            label = stringResource(R.string.download),
                            value = formatBytes(download)
                        )
                    }
                }
            }

            if (hasError) {
                Spacer(Modifier.height(16.dp))
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.errorContainer
                    )
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text(
                            text = stringResource(R.string.connection_error),
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onErrorContainer
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = error ?: stringResource(R.string.error_unknown),
                            color = MaterialTheme.colorScheme.onErrorContainer
                        )
                        Spacer(Modifier.height(8.dp))
                        Button(
                            onClick = { connect() },
                            modifier = Modifier.align(Alignment.End)
                        ) {
                            Text(stringResource(R.string.retry))
                        }
                    }
                }
            }
        }
    }
    }
}

@Composable
private fun InfoRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium
        )
    }
}

@Composable
private fun StatusIndicator(
    state: ConnState,
    isThisServerActive: Boolean,
    elapsedSeconds: Long
) {
    val currentState = if (isThisServerActive) state else ConnState.DISCONNECTED
    val (label, color) = when (currentState) {
        ConnState.CONNECTED -> stringResource(R.string.connected) to MaterialTheme.colorScheme.primary
        ConnState.CONNECTING -> stringResource(R.string.connecting) to MaterialTheme.colorScheme.tertiary
        ConnState.ERROR -> stringResource(R.string.state_error) to MaterialTheme.colorScheme.error
        ConnState.DISCONNECTED -> stringResource(R.string.disconnected) to MaterialTheme.colorScheme.onSurfaceVariant
    }
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (currentState == ConnState.CONNECTED) {
                PulseDot(color = color, pulsing = true)
                Spacer(Modifier.width(8.dp))
            }
            Text(
                text = label,
                style = MaterialTheme.typography.headlineSmall,
                color = color
            )
        }
        if (currentState == ConnState.CONNECTED) {
            Text(
                text = formatDuration(elapsedSeconds),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun TrafficItem(
    icon: @Composable () -> Unit,
    label: String,
    value: String
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        icon()
        Spacer(Modifier.height(4.dp))
        Text(
            text = value,
            style = MaterialTheme.typography.titleMedium
        )
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

private fun formatBytes(bytes: Long): String {
    if (bytes < 1024) return "$bytes B"
    val units = arrayOf("KB", "MB", "GB", "TB")
    var value = bytes.toDouble() / 1024.0
    var index = 0
    while (value >= 1024.0 && index < units.size - 1) {
        value /= 1024.0
        index++
    }
    return String.format(Locale.getDefault(), "%.1f %s", value, units[index])
}

private fun formatDuration(seconds: Long): String {
    val hours = seconds / 3600
    val minutes = (seconds % 3600) / 60
    val secs = seconds % 60
    return if (hours > 0) {
        String.format(Locale.getDefault(), "%02d:%02d:%02d", hours, minutes, secs)
    } else {
        String.format(Locale.getDefault(), "%02d:%02d", minutes, secs)
    }
}
