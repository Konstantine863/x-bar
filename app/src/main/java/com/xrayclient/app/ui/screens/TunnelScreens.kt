package com.xrayclient.app.ui.screens

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.Drawable
import androidx.annotation.StringRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.xrayclient.app.R
import com.xrayclient.app.data.DataStoreManager
import com.xrayclient.app.core.PerAppSelection
import com.xrayclient.app.model.Managed
import com.xrayclient.app.model.Provider
import com.xrayclient.app.ui.components.GradientTitle
import com.xrayclient.app.ui.components.XrayBackground
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

// ---------------------------------------------------------------- Inbounds

@Composable
fun InboundsScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val ds = remember { DataStoreManager(context.applicationContext) }
    val scope = rememberCoroutineScope()

    var socksPort by remember { mutableStateOf("10808") }
    var auth by remember { mutableStateOf(false) }
    var socksUser by remember { mutableStateOf("") }
    var socksPass by remember { mutableStateOf("") }
    var httpOn by remember { mutableStateOf(false) }
    var httpPort by remember { mutableStateOf("10809") }

    fun save() {
        val socks = socksPort.toIntOrNull()?.coerceIn(1, 65535)?.toString() ?: "10808"
        val http = httpPort.toIntOrNull()?.coerceIn(1, 65535)?.toString() ?: "10809"
        socksPort = socks
        httpPort = http
        scope.launch {
            ds.saveSocksPort(socks)
            ds.saveSocksAuth(auth)
            ds.saveSocksUser(socksUser)
            ds.saveSocksPass(socksPass)
            ds.saveHttpInbound(httpOn)
            ds.saveHttpPort(http)
        }
    }

    LaunchedEffect(Unit) {
        socksPort = ds.loadSocksPort()
        auth = ds.loadSocksAuth()
        socksUser = ds.loadSocksUser()
        socksPass = ds.loadSocksPass()
        httpOn = ds.loadHttpInbound()
        httpPort = ds.loadHttpPort()
    }

    TunnelScaffold(
        titleRes = R.string.inbounds_title,
        onBack = onBack,
        actions = { TextButton(onClick = { save() }) { Text(stringResource(R.string.save)) } }
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            TunnelSectionTitle(stringResource(R.string.inbounds_section_socks))
            TunnelCard {
                TunnelTextField(stringResource(R.string.inbounds_socks_port), socksPort,
                    { socksPort = it }, KeyboardType.Number)
                TunnelSwitchRow(stringResource(R.string.inbounds_socks_auth),
                    stringResource(R.string.inbounds_socks_auth_note), auth) { auth = it }
                if (auth) {
                    TunnelTextField(stringResource(R.string.inbounds_user), socksUser,
                        { socksUser = it }, KeyboardType.Text)
                    TunnelTextField(stringResource(R.string.inbounds_pass), socksPass,
                        { socksPass = it }, KeyboardType.Password, password = true)
                    Text(
                        text = stringResource(R.string.inbounds_socks_note),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            TunnelSectionTitle(stringResource(R.string.inbounds_section_http))
            TunnelCard {
                TunnelSwitchRow(stringResource(R.string.inbounds_http_enable),
                    stringResource(R.string.inbounds_http_enable_note), httpOn) { httpOn = it }
                if (httpOn) {
                    TunnelTextField(stringResource(R.string.inbounds_http_port), httpPort,
                        { httpPort = it }, KeyboardType.Number)
                }
            }

            Text(
                text = stringResource(R.string.inbounds_note),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

// ---------------------------------------------------------------- VPN

@Composable
fun VpnSettingsScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val ds = remember { DataStoreManager(context.applicationContext) }
    val scope = rememberCoroutineScope()

    var dnsLocal by remember { mutableStateOf(false) }
    var dnsPort by remember { mutableStateOf("10853") }
    var dnsJson by remember { mutableStateOf(true) }
    var dnsIp by remember { mutableStateOf("8.8.8.8") }
    var dnsDoh by remember { mutableStateOf("https://dns.google/dns-query") }
    var sniffing by remember { mutableStateOf(true) }
    var excluded by remember { mutableStateOf("") }

    fun save() {
        val port = dnsPort.toIntOrNull()?.coerceIn(1, 65535)?.toString() ?: "10853"
        dnsPort = port
        scope.launch {
            ds.saveDnsLocal(dnsLocal)
            ds.saveDnsPort(port)
            ds.saveDnsJson(dnsJson)
            ds.saveDnsIp(dnsIp.trim())
            ds.saveDnsDoh(dnsDoh.trim())
            ds.saveSniffing(sniffing)
        }
    }

    LaunchedEffect(Unit) {
        dnsLocal = ds.loadDnsLocal()
        dnsPort = ds.loadDnsPort()
        dnsJson = ds.loadDnsJson()
        dnsIp = ds.loadDnsIp()
        dnsDoh = ds.loadDnsDoh()
        sniffing = ds.loadSniffing()
        excluded = ds.loadProviders().firstOrNull()?.param(Managed.EXCLUDE_ROUTES).orEmpty()
    }

    TunnelScaffold(
        titleRes = R.string.vpn_title,
        onBack = onBack,
        actions = { TextButton(onClick = { save() }) { Text(stringResource(R.string.save)) } }
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            TunnelSectionTitle(stringResource(R.string.vpn_section_dns))
            TunnelCard {
                TunnelSwitchRow(stringResource(R.string.vpn_dns_local),
                    stringResource(R.string.vpn_dns_local_note), dnsLocal) { dnsLocal = it }
                if (dnsLocal) {
                    TunnelTextField(stringResource(R.string.vpn_dns_port), dnsPort,
                        { dnsPort = it }, KeyboardType.Number)
                }
                TunnelSwitchRow(stringResource(R.string.vpn_dns_json),
                    stringResource(R.string.vpn_dns_json_note), dnsJson) { dnsJson = it }
                if (!dnsJson) {
                    TunnelTextField(stringResource(R.string.vpn_dns_ip), dnsIp,
                        { dnsIp = it }, KeyboardType.Uri)
                    TunnelTextField(stringResource(R.string.vpn_dns_doh), dnsDoh,
                        { dnsDoh = it }, KeyboardType.Uri)
                }
            }

            TunnelSectionTitle(stringResource(R.string.vpn_section_packets))
            TunnelCard {
                TunnelSwitchRow(stringResource(R.string.vpn_sniffing),
                    stringResource(R.string.vpn_sniffing_note), sniffing) { sniffing = it }
                TunnelInfoRow(
                    title = stringResource(R.string.vpn_excluded_routes),
                    note = excluded.ifBlank { stringResource(R.string.vpn_excluded_routes_none) }
                )
            }

            Text(
                text = stringResource(R.string.vpn_note),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

// ---------------------------------------------------------------- Mux

@Composable
fun MuxScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val ds = remember { DataStoreManager(context.applicationContext) }
    val scope = rememberCoroutineScope()

    var enabled by remember { mutableStateOf(true) }
    var tcp by remember { mutableStateOf("8") }
    var xudp by remember { mutableStateOf("8") }
    var quic by remember { mutableStateOf("skip") }

    fun save() {
        val tcpValue = tcp.toIntOrNull()?.coerceIn(-1, 1024)?.toString() ?: "8"
        val xudpValue = xudp.toIntOrNull()?.coerceIn(-1, 1024)?.toString() ?: "8"
        tcp = tcpValue
        xudp = xudpValue
        scope.launch {
            ds.saveMux(enabled)
            ds.saveMuxTcp(tcpValue)
            ds.saveMuxXudp(xudpValue)
            ds.saveMuxQuic(quic)
        }
    }

    LaunchedEffect(Unit) {
        enabled = ds.loadMux()
        tcp = ds.loadMuxTcp()
        xudp = ds.loadMuxXudp()
        quic = ds.loadMuxQuic()
    }

    TunnelScaffold(
        titleRes = R.string.mux_screen_title,
        onBack = onBack,
        actions = { TextButton(onClick = { save() }) { Text(stringResource(R.string.save)) } }
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            TunnelCard {
                TunnelSwitchRow(stringResource(R.string.mux_title), null, enabled) { enabled = it }
            }
            Text(
                text = stringResource(R.string.mux_screen_note),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            TunnelSectionTitle(stringResource(R.string.mux_section_params))
            TunnelCard {
                TunnelTextField(stringResource(R.string.mux_tcp), tcp, { tcp = it }, KeyboardType.Number)
                TunnelTextField(stringResource(R.string.mux_xudp), xudp, { xudp = it }, KeyboardType.Number)
                TunnelChoiceRow(
                    title = stringResource(R.string.mux_quic),
                    options = listOf(
                        "skip" to stringResource(R.string.mux_quic_skip),
                        "reject" to stringResource(R.string.mux_quic_reject),
                        "accept" to stringResource(R.string.mux_quic_accept)
                    ),
                    selected = quic,
                    onSelect = { quic = it }
                )
                Text(
                    text = stringResource(R.string.mux_range_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

// ---------------------------------------------------------------- Прокси для приложений

private data class AppEntry(
    val pkg: String,
    val label: String,
    val icon: ImageBitmap
)

@Composable
fun AppProxyScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val ds = remember { DataStoreManager(context.applicationContext) }
    val scope = rememberCoroutineScope()

    var listTab by remember { mutableStateOf(0) } // 0 — через VPN, 1 — напрямую
    var selection by remember { mutableStateOf(PerAppSelection()) }
    var query by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(true) }
    val apps = remember { mutableStateListOf<AppEntry>() }

    LaunchedEffect(Unit) {
        selection = PerAppSelection(
            vpn = ds.loadPerAppVpnList(),
            direct = ds.loadPerAppDirectList()
        )
        // queryIntentActivities + loadIcon для всех приложений — IO, в главном потоке это фриз UI.
        val entries = withContext(Dispatchers.IO) {
            val pm = context.packageManager
            val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            runCatching {
                pm.queryIntentActivities(intent, 0)
                    .mapNotNull { info ->
                        val appInfo = info.activityInfo?.applicationInfo ?: return@mapNotNull null
                        val label = pm.getApplicationLabel(appInfo).toString()
                        val icon = runCatching { appInfo.loadIcon(pm).toImageBitmap() }.getOrNull()
                            ?: return@mapNotNull null
                        AppEntry(appInfo.packageName, label, icon)
                    }
                    .distinctBy { it.pkg }
                    .sortedBy { it.label.lowercase() }
            }.getOrDefault(emptyList())
        }
        apps.addAll(entries)
        loading = false
    }

    val filtered = remember(query, apps.size) {
        val q = query.trim().lowercase()
        apps.filter { q.isEmpty() || it.label.lowercase().contains(q) || it.pkg.contains(q) }
    }
    val visible = filtered.take(200)

    TunnelScaffold(titleRes = R.string.perapp_title, onBack = onBack) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            TunnelCard {
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilterChip(
                        selected = listTab == 0,
                        onClick = { listTab = 0 },
                        label = { Text(stringResource(R.string.perapp_tab_vpn)) }
                    )
                    FilterChip(
                        selected = listTab == 1,
                        onClick = { listTab = 1 },
                        label = { Text(stringResource(R.string.perapp_tab_direct)) }
                    )
                }
                Text(
                    text = stringResource(R.string.perapp_mode_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = stringResource(R.string.perapp_count_vpn, selection.vpn.size) +
                        " · " + stringResource(R.string.perapp_count_direct, selection.direct.size),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary
                )
            }

            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                modifier = Modifier.fillMaxWidth(),
                placeholder = { Text(stringResource(R.string.perapp_search)) },
                leadingIcon = {
                    Icon(Icons.Default.Search, contentDescription = null)
                },
                singleLine = true,
                shape = RoundedCornerShape(14.dp)
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = {
                        val updated = selection.selectAll(filtered.map { it.pkg }, toVpn = listTab == 0)
                        selection = updated
                        scope.launch {
                            ds.savePerAppVpnList(updated.vpn)
                            ds.savePerAppDirectList(updated.direct)
                        }
                    },
                    enabled = filtered.isNotEmpty(),
                    modifier = Modifier.weight(1f)
                ) {
                    Text(stringResource(R.string.perapp_select_all))
                }
                OutlinedButton(
                    onClick = {
                        val updated = selection.clearList(toVpn = listTab == 0)
                        selection = updated
                        scope.launch {
                            ds.savePerAppVpnList(updated.vpn)
                            ds.savePerAppDirectList(updated.direct)
                        }
                    },
                    enabled = if (listTab == 0) selection.vpn.isNotEmpty() else selection.direct.isNotEmpty(),
                    modifier = Modifier.weight(1f)
                ) {
                    Text(stringResource(R.string.perapp_clear_all))
                }
            }

            when {
                loading -> Text(
                    text = stringResource(R.string.perapp_loading),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                visible.isEmpty() -> Text(
                    text = stringResource(R.string.perapp_empty),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                else -> {
                    LazyColumn(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        contentPadding = PaddingValues(bottom = 16.dp)
                    ) {
                        items(visible, key = { it.pkg }) { app ->
                            AppRow(
                                app = app,
                                checked = if (listTab == 0) app.pkg in selection.vpn else app.pkg in selection.direct,
                                enabled = true
                            ) {
                                val updated = selection.toggle(app.pkg, toVpn = listTab == 0)
                                selection = updated
                                scope.launch {
                                    ds.savePerAppVpnList(updated.vpn)
                                    ds.savePerAppDirectList(updated.direct)
                                }
                            }
                        }
                        if (filtered.size > 200) {
                            item {
                                Text(
                                    text = stringResource(R.string.perapp_limit_note, 200),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AppRow(app: AppEntry, checked: Boolean, enabled: Boolean, onToggle: () -> Unit) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled, onClick = onToggle),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.75f)
        )
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Image(
                bitmap = app.icon,
                contentDescription = null,
                modifier = Modifier.size(32.dp)
            )
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = app.label,
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = app.pkg,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Checkbox(checked = checked, onCheckedChange = { onToggle() }, enabled = enabled)
        }
    }
}

// ---------------------------------------------------------------- Маршрутизация

private data class RuleInfo(val tag: String, val target: String)

@Composable
fun RoutingScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val ds = remember { DataStoreManager(context.applicationContext) }
    val scope = rememberCoroutineScope()

    val custom = "custom"
    var choice by remember { mutableStateOf("chrome-android") }
    var customValue by remember { mutableStateOf("") }

    fun save() {
        val value = if (choice == custom) customValue.trim() else choice
        scope.launch { ds.saveRoutingUa(value) }
    }

    LaunchedEffect(Unit) {
        val stored = ds.loadRoutingUa()
        when (stored) {
            "chrome-android", "xray", "v2rayNG" -> choice = stored
            else -> {
                choice = custom
                customValue = stored
            }
        }
    }

    TunnelScaffold(
        titleRes = R.string.routing_title,
        onBack = onBack,
        actions = { TextButton(onClick = { save() }) { Text(stringResource(R.string.save)) } }
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            TunnelCard {
                TunnelChoiceRow(
                    title = stringResource(R.string.routing_ua),
                    options = listOf(
                        "chrome-android" to stringResource(R.string.routing_ua_chrome),
                        "xray" to stringResource(R.string.routing_ua_xray),
                        "v2rayNG" to stringResource(R.string.routing_ua_v2rayng),
                        custom to stringResource(R.string.routing_ua_custom)
                    ),
                    selected = choice,
                    onSelect = { choice = it }
                )
                if (choice == custom) {
                    TunnelTextField(stringResource(R.string.routing_ua_custom_hint), customValue,
                        { customValue = it }, KeyboardType.Text)
                }
                Text(
                    text = stringResource(R.string.routing_ua_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

        }
    }
}

@Composable
private fun RuleTag(tag: String) {
    val normalized = tag.lowercase()
    val (label, color) = when {
        normalized.contains("block") -> R.string.routing_tag_block to MaterialTheme.colorScheme.error
        normalized.contains("direct") -> R.string.routing_tag_direct to
                MaterialTheme.colorScheme.onSurfaceVariant
        else -> R.string.routing_tag_proxy to MaterialTheme.colorScheme.primary
    }
    Text(
        text = stringResource(label),
        style = MaterialTheme.typography.labelSmall,
        fontWeight = FontWeight.SemiBold,
        color = color
    )
}

private fun parseRules(provider: Provider): List<RuleInfo> {
    provider.rawConfigs.values.forEach { raw ->
        parseRulesFromJson(raw)?.takeIf { it.isNotEmpty() }?.let { return it }
    }
    return emptyList()
}

private fun parseRulesFromJson(raw: String): List<RuleInfo>? {
    val routing = try {
        JSONObject(raw).optJSONObject("routing")
    } catch (e: Exception) {
        null
    } ?: return null
    val array = routing.optJSONArray("rules") ?: return null
    val result = mutableListOf<RuleInfo>()
    for (i in 0 until array.length()) {
        val rule = array.optJSONObject(i) ?: continue
        val tag = rule.optString("outboundTag", "proxy")
        var target: String? = null
        for (key in listOf("domain", "ip", "domain_suffix", "geosite", "geoip", "process_name")) {
            val value = rule.opt(key)
            target = when (value) {
                is JSONArray -> (0 until value.length())
                    .joinToString(", ") { value.optString(it) }
                    .ifBlank { null }
                is String -> value.ifBlank { null }
                else -> null
            }
            if (target != null) break
        }
        if (target != null) result.add(RuleInfo(tag, target))
    }
    return result
}

// ---------------------------------------------------------------- общие элементы

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TunnelScaffold(
    @StringRes titleRes: Int,
    onBack: () -> Unit,
    actions: @Composable RowScope.() -> Unit = {},
    content: @Composable (PaddingValues) -> Unit
) {
    XrayBackground {
        Scaffold(
            containerColor = Color.Transparent,
            topBar = {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent),
                    title = { GradientTitle(stringResource(titleRes)) },
                    navigationIcon = {
                        IconButton(onClick = onBack) {
                            Icon(Icons.Default.ArrowBack, contentDescription = stringResource(R.string.back))
                        }
                    },
                    actions = actions
                )
            }
        ) { padding -> content(padding) }
    }
}

@Composable
internal fun TunnelCard(content: @Composable ColumnScope.() -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.9f)
        )
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            content = content
        )
    }
}

@Composable
internal fun TunnelSectionTitle(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 4.dp, top = 8.dp)
    )
}

@Composable
private fun TunnelSwitchRow(
    title: String,
    note: String?,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(text = title, style = MaterialTheme.typography.bodyLarge)
            if (!note.isNullOrBlank()) {
                Text(
                    text = note,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun TunnelInfoRow(title: String, note: String) {
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(text = title, style = MaterialTheme.typography.bodyLarge)
            Text(
                text = note,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
internal fun TunnelTextField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    keyboardType: KeyboardType,
    password: Boolean = false
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        modifier = Modifier.fillMaxWidth(),
        singleLine = true,
        shape = RoundedCornerShape(12.dp),
        keyboardOptions = KeyboardOptions(keyboardType = keyboardType),
        visualTransformation = if (password) PasswordVisualTransformation() else VisualTransformation.None
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TunnelChoiceRow(
    title: String?,
    options: List<Pair<String, String>>,
    selected: String,
    onSelect: (String) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (title != null) {
            Text(text = title, style = MaterialTheme.typography.bodyLarge)
        }
        Row(
            Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            options.forEach { (value, label) ->
                FilterChip(
                    selected = selected == value,
                    onClick = { onSelect(value) },
                    label = { Text(label) },
                    leadingIcon = if (selected == value) {
                        { Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(16.dp)) }
                    } else null
                )
            }
        }
    }
}

private fun Drawable.toImageBitmap(): ImageBitmap {
    val width = intrinsicWidth.takeIf { it > 0 } ?: 96
    val height = intrinsicHeight.takeIf { it > 0 } ?: 96
    val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    setBounds(0, 0, width, height)
    draw(canvas)
    return bitmap.asImageBitmap()
}
