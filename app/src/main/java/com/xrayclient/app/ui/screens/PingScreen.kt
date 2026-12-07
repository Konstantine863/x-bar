package com.xrayclient.app.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.xrayclient.app.R
import com.xrayclient.app.data.DataStoreManager
import kotlinx.coroutines.launch

/** Тип пинга: value, заголовок, пояснение. */
private data class PingMethodOption(
    val value: String,
    val titleRes: Int,
    val noteRes: Int
)

private val PING_METHODS = listOf(
    PingMethodOption("proxy-head", R.string.ping_method_proxy_head, R.string.ping_method_proxy_head_note),
    PingMethodOption("proxy-get", R.string.ping_method_proxy_get, R.string.ping_method_proxy_get_note),
    PingMethodOption("tcp", R.string.ping_method_tcp, R.string.ping_method_tcp_note),
    PingMethodOption("icmp", R.string.ping_method_icmp, R.string.ping_method_icmp_note),
    PingMethodOption("tunnel", R.string.ping_method_tunnel, R.string.ping_method_tunnel_note)
)

private val VIA_PROXY_MODES = listOf(
    Triple("double", R.string.ping_viaproxy_double, R.string.ping_viaproxy_double_note),
    Triple("keepalive", R.string.ping_viaproxy_keepalive, R.string.ping_viaproxy_keepalive_note)
)

@Composable
fun PingScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val ds = remember { DataStoreManager(context.applicationContext) }
    val scope = rememberCoroutineScope()

    var method by remember { mutableStateOf(DataStoreManager.DEFAULT_PING_METHOD) }
    var viaProxy by remember { mutableStateOf(DataStoreManager.DEFAULT_PING_VIAPROXY) }
    var timeout by remember { mutableStateOf(DataStoreManager.DEFAULT_PING_TIMEOUT.toFloat()) }
    var testUrl by remember { mutableStateOf(DataStoreManager.DEFAULT_PING_URL) }
    var result by remember { mutableStateOf(DataStoreManager.DEFAULT_PING_RESULT) }

    fun save() {
        scope.launch {
            ds.savePingMethod(method)
            ds.savePingViaProxyMode(viaProxy)
            ds.savePingTimeout(timeout.toInt().coerceIn(5, 15).toString())
            ds.savePingUrl(testUrl.trim())
            ds.savePingResult(result)
        }
    }

    LaunchedEffect(Unit) {
        method = ds.loadPingMethod()
        viaProxy = ds.loadPingViaProxyMode()
        timeout = (ds.loadPingTimeout().toIntOrNull() ?: 13).coerceIn(5, 15).toFloat()
        testUrl = ds.loadPingUrl()
        result = ds.loadPingResult()
    }

    TunnelScaffold(
        titleRes = R.string.ping_page_title,
        onBack = onBack,
        actions = {
            TextButton(onClick = { save(); onBack() }) { Text(stringResource(R.string.save)) }
        }
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            TunnelSectionTitle(stringResource(R.string.ping_section_method))
            TunnelCard {
                PING_METHODS.forEachIndexed { index, option ->
                    if (index > 0) HorizontalDivider()
                    PingRadioRow(
                        title = stringResource(option.titleRes),
                        note = stringResource(option.noteRes),
                        selected = method == option.value,
                        onSelect = {
                            method = option.value
                            scope.launch { ds.savePingMethod(option.value) }
                        }
                    )
                }
            }

            // Режим имеет смысл только для замеров через прокси.
            TunnelSectionTitle(stringResource(R.string.ping_section_viaproxy))
            TunnelCard {
                VIA_PROXY_MODES.forEachIndexed { index, (value, titleRes, noteRes) ->
                    if (index > 0) HorizontalDivider()
                    PingRadioRow(
                        title = stringResource(titleRes),
                        note = stringResource(noteRes),
                        selected = viaProxy == value,
                        onSelect = {
                            viaProxy = value
                            scope.launch { ds.savePingViaProxyMode(value) }
                        }
                    )
                }
            }

            TunnelSectionTitle(stringResource(R.string.ping_timeout_title))
            TunnelCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = stringResource(R.string.ping_timeout_title),
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        text = stringResource(R.string.ping_timeout_value, timeout.toInt()),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                Slider(
                    value = timeout,
                    onValueChange = { timeout = it },
                    onValueChangeFinished = {
                        scope.launch { ds.savePingTimeout(timeout.toInt().coerceIn(5, 15).toString()) }
                    },
                    valueRange = 5f..15f,
                    steps = 9
                )
            }

            TunnelSectionTitle(stringResource(R.string.ping_section_url))
            TunnelCard {
                TunnelTextField(
                    stringResource(R.string.ping_url_title),
                    testUrl,
                    { testUrl = it },
                    KeyboardType.Uri
                )
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = {
                        testUrl = DataStoreManager.DEFAULT_PING_URL
                        scope.launch { ds.savePingUrl(DataStoreManager.DEFAULT_PING_URL) }
                    }) {
                        Text(stringResource(R.string.ping_url_reset))
                    }
                }
            }

            TunnelSectionTitle(stringResource(R.string.ping_result_title))
            TunnelCard {
                PingRadioRow(
                    title = stringResource(R.string.ping_result_time),
                    note = "",
                    selected = result == "time",
                    onSelect = {
                        result = "time"
                        scope.launch { ds.savePingResult("time") }
                    }
                )
                HorizontalDivider()
                PingRadioRow(
                    title = stringResource(R.string.ping_result_icon),
                    note = "",
                    selected = result == "icon",
                    onSelect = {
                        result = "icon"
                        scope.launch { ds.savePingResult("icon") }
                    }
                )
            }
        }
    }
}

@Composable
private fun PingRadioRow(
    title: String,
    note: String,
    selected: Boolean,
    onSelect: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onSelect)
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(text = title, style = MaterialTheme.typography.bodyLarge)
            if (note.isNotBlank()) {
                Text(
                    text = note,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        RadioButton(selected = selected, onClick = onSelect)
    }
}
