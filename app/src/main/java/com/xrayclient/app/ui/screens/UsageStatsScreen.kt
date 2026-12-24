package com.xrayclient.app.ui.screens

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.core.graphics.drawable.toBitmap
import com.xrayclient.app.R
import com.xrayclient.app.data.DataStoreManager
import com.xrayclient.app.stats.*
import com.xrayclient.app.ui.components.GradientTitle
import java.util.Locale
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val VpnColor = Color(0xFFC4B5FD)
private val DirectColor = Color(0xFF5EEAD4)

/**
 * Статистика использования в «О приложении». Выключена по умолчанию.
 * Пока пользователь сам не включил тумблер, экран не обращается ни к AppOps, ни к NetworkStats.
 * VPN / напрямую — оценка по системным счётчикам во время работы туннеля, не обход шифрования.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun UsageStatsScreen(onBack: () -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val appContext = context.applicationContext
    val scope = rememberCoroutineScope()
    val dataStore = remember { DataStoreManager(appContext) }
    var prefsLoaded by remember { mutableStateOf(false) }
    var enabled by remember { mutableStateOf(false) }
    var mode by remember { mutableStateOf(UsageStatsMode.SIMPLE) }
    var period by remember { mutableStateOf(UsageStatsPeriod.TODAY) }
    var result by remember { mutableStateOf<UsageStatsResult?>(null) }
    var loading by remember { mutableStateOf(false) }
    var resumeGeneration by remember { mutableStateOf(0) }
    val lifecycleOwner = LocalLifecycleOwner.current

    // Возврат из системного экрана доступа должен перепроверить разрешение и обновить данные.
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) resumeGeneration++
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(Unit) {
        enabled = runCatching { dataStore.loadUsageStatsEnabled() }.getOrDefault(false)
        mode = UsageStatsMode.fromStored(runCatching { dataStore.loadUsageStatsMode() }.getOrNull())
        prefsLoaded = true
        if (!enabled) runCatching { UsageStatsTracker.reset(appContext) }
    }

    LaunchedEffect(prefsLoaded, enabled, period, resumeGeneration) {
        if (!prefsLoaded) return@LaunchedEffect
        if (!enabled) {
            result = null
            loading = false
            return@LaunchedEffect
        }
        // Явная проверка AppOps только после включения пользователем.
        if (!UsageStatsAccess.hasAccess(context)) {
            result = UsageStatsResult.AccessRequired
            loading = false
            return@LaunchedEffect
        }
        loading = true
        result = null
        try {
            result = UsageStatsRepository.load(appContext, period)
        } finally {
            loading = false
        }
    }

    fun onEnabledChange(checked: Boolean) {
        if (checked) {
            scope.launch {
                dataStore.saveUsageStatsEnabled(true)
                enabled = true
                // Системный экран открывается только вследствие этого явного действия.
                UsageStatsAccess.openSettings(context)
            }
        } else {
            scope.launch {
                dataStore.saveUsageStatsEnabled(false)
                enabled = false
                result = null
                UsageStatsTracker.reset(appContext)
            }
        }
    }

    fun onModeChange(next: UsageStatsMode) {
        mode = next
        scope.launch { dataStore.saveUsageStatsMode(next.storedValue) }
    }

    Scaffold(
        modifier = modifier,
        containerColor = Color.Transparent,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent),
                title = {
                    GradientTitle(
                        stringResource(R.string.usage_stats_title),
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold)
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Default.ArrowBack, contentDescription = stringResource(R.string.usage_stats_back))
                    }
                },
                actions = {
                    if (enabled) {
                        IconButton(onClick = { resumeGeneration++ }) {
                            Icon(Icons.Default.Refresh, contentDescription = stringResource(R.string.usage_stats_refresh))
                        }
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
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            EnabledCard(enabled = enabled, onEnabledChange = ::onEnabledChange)
            if (!prefsLoaded) {
                LoadingBlock()
            } else if (!enabled) {
                OffExplanation()
            } else when (val state = result) {
                null, UsageStatsResult.Disabled -> if (loading) LoadingBlock()
                UsageStatsResult.AccessRequired -> AccessRequiredCard(
                    onOpenSettings = { UsageStatsAccess.openSettings(context) }
                )
                UsageStatsResult.Unavailable -> MessageCard(
                    title = stringResource(R.string.usage_stats_error),
                    note = null,
                    actionLabel = stringResource(R.string.usage_stats_refresh),
                    onAction = { resumeGeneration++ }
                )
                is UsageStatsResult.Available -> {
                    val snapshot = state.snapshot
                    if (snapshot.totalBytes <= 0L && snapshot.apps.isEmpty()) {
                        MessageCard(
                            title = stringResource(R.string.usage_stats_empty_title),
                            note = stringResource(R.string.usage_stats_empty_note),
                            actionLabel = null,
                            onAction = null
                        )
                    } else {
                        ModeSelector(mode = mode, onSelect = ::onModeChange)
                        PeriodSelector(period = period, onSelect = { period = it })
                        SummaryCard(snapshot = snapshot, mode = mode, period = period)
                        AppsBreakdown(snapshot = snapshot, mode = mode)
                        if (mode == UsageStatsMode.SIMPLE) {
                            Text(
                                text = stringResource(R.string.usage_stats_footer),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.85f),
                                modifier = Modifier.padding(horizontal = 4.dp)
                            )
                        } else {
                            Text(
                                text = stringResource(R.string.usage_stats_how),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.9f),
                                modifier = Modifier.padding(horizontal = 4.dp)
                            )
                        }
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
        }
    }
}

@Composable
private fun glassSurface(alpha: Float = 0.72f) = MaterialTheme.colorScheme.surface.copy(alpha = alpha)

@Composable
private fun EnabledCard(enabled: Boolean, onEnabledChange: (Boolean) -> Unit) {
    Surface(shape = RoundedCornerShape(22.dp), color = glassSurface(0.78f)) {
        Column(Modifier.fillMaxWidth().padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.size(44.dp).clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.22f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Default.BarChart, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                }
                Column(Modifier.weight(1f).padding(start = 12.dp)) {
                    Text(stringResource(R.string.usage_stats_title), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Text(
                        stringResource(if (enabled) R.string.usage_stats_subtitle_on else R.string.usage_stats_subtitle_off),
                        style = MaterialTheme.typography.bodySmall,
                        color = if (enabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(checked = enabled, onCheckedChange = onEnabledChange)
            }
            if (!enabled) {
                Spacer(Modifier.height(8.dp))
                Text(stringResource(R.string.usage_stats_off), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(8.dp))
                Surface(shape = RoundedCornerShape(10.dp), color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)) {
                    Row(Modifier.padding(horizontal = 10.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Lock, contentDescription = null, modifier = Modifier.size(14.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.usage_stats_permission_not_used), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

@Composable
private fun OffExplanation() {
    Surface(shape = RoundedCornerShape(22.dp), color = glassSurface(0.72f)) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text(stringResource(R.string.usage_stats_after_enable), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            OffFeature(Icons.Default.Apps, R.string.usage_stats_feature_apps, R.string.usage_stats_feature_apps_note)
            OffFeature(Icons.Default.Public, R.string.usage_stats_feature_split, R.string.usage_stats_feature_split_note)
            OffFeature(Icons.Default.DateRange, R.string.usage_stats_feature_period, R.string.usage_stats_feature_period_note)
        }
    }
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.10f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.28f))
    ) {
        Column(Modifier.fillMaxWidth().padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Lock, contentDescription = null, modifier = Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.usage_stats_privacy_title), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            }
            Spacer(Modifier.height(6.dp))
            Text(stringResource(R.string.usage_stats_privacy_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun OffFeature(icon: androidx.compose.ui.graphics.vector.ImageVector, titleRes: Int, noteRes: Int) {
    Row(verticalAlignment = Alignment.Top) {
        Box(
            Modifier.size(32.dp).clip(RoundedCornerShape(10.dp)).background(MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary)
        }
        Column(Modifier.weight(1f).padding(start = 10.dp)) {
            Text(stringResource(titleRes), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
            Text(stringResource(noteRes), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun AccessRequiredCard(onOpenSettings: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(22.dp),
        color = glassSurface(0.78f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.28f))
    ) {
        Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Icon(Icons.Default.Lock, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            Text(stringResource(R.string.usage_stats_access_title), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Text(stringResource(R.string.usage_stats_access_note), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Button(onClick = onOpenSettings, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.usage_stats_open_access))
            }
        }
    }
}

@Composable
private fun MessageCard(title: String, note: String?, actionLabel: String?, onAction: (() -> Unit)?) {
    Surface(shape = RoundedCornerShape(22.dp), color = glassSurface(0.78f)) {
        Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            if (note != null) Text(note, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (actionLabel != null && onAction != null) {
                OutlinedButton(onClick = onAction) { Text(actionLabel) }
            }
        }
    }
}

@Composable
private fun LoadingBlock() {
    Row(Modifier.fillMaxWidth().padding(24.dp), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
        CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
        Spacer(Modifier.width(10.dp))
        Text(stringResource(R.string.usage_stats_loading), style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun ModeSelector(mode: UsageStatsMode, onSelect: (UsageStatsMode) -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(glassSurface(0.72f)).padding(4.dp)
    ) {
        for (item in UsageStatsMode.entries) {
            val selected = item == mode
            val label = stringResource(if (item == UsageStatsMode.SIMPLE) R.string.usage_stats_mode_simple else R.string.usage_stats_mode_detailed)
            Box(
                Modifier.weight(1f).clip(RoundedCornerShape(14.dp))
                    .background(if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.30f) else Color.Transparent)
                    .selectable(selected = selected, role = Role.Tab, onClick = { onSelect(item) })
                    .padding(vertical = 9.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(label, style = MaterialTheme.typography.bodyMedium, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal)
            }
        }
    }
}

@Composable
private fun PeriodSelector(period: UsageStatsPeriod, onSelect: (UsageStatsPeriod) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for (item in UsageStatsPeriod.entries) {
            val selected = item == period
            val label = stringResource(when (item) {
                UsageStatsPeriod.TODAY -> R.string.usage_stats_today
                UsageStatsPeriod.WEEK -> R.string.usage_stats_week
                UsageStatsPeriod.MONTH -> R.string.usage_stats_month
            })
            Surface(
                shape = CircleShape,
                color = if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.28f)
                else MaterialTheme.colorScheme.surface.copy(alpha = 0.62f),
                border = if (selected) BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)) else null,
                modifier = Modifier.clip(CircleShape).selectable(selected = selected, role = Role.RadioButton, onClick = { onSelect(item) })
            ) {
                Text(
                    label,
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                    modifier = Modifier.padding(horizontal = 15.dp, vertical = 8.dp)
                )
            }
        }
    }
}

@Composable
private fun SummaryCard(snapshot: UsageSnapshot, mode: UsageStatsMode, period: UsageStatsPeriod) {
    val window = stringResource(when (period) {
        UsageStatsPeriod.TODAY -> R.string.usage_stats_window_today
        UsageStatsPeriod.WEEK -> R.string.usage_stats_window_week
        UsageStatsPeriod.MONTH -> R.string.usage_stats_window_month
    })
    Surface(shape = RoundedCornerShape(22.dp), color = glassSurface(0.76f)) {
        Column(Modifier.fillMaxWidth().padding(16.dp)) {
            Row(verticalAlignment = Alignment.Bottom) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.usage_stats_total, window), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(formatTrafficBytes(snapshot.totalBytes), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                }
                if (mode == UsageStatsMode.DETAILED && snapshot.totalBytes > 0L) {
                    val vpnPercent = snapshot.vpnBytes.toDouble() / snapshot.totalBytes * 100.0
                    Column(horizontalAlignment = Alignment.End) {
                        Text("VPN ${formatPercent(vpnPercent)}%", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold)
                        Text("${stringResource(R.string.usage_stats_direct)} ${formatPercent(100.0 - vpnPercent)}%", style = MaterialTheme.typography.bodySmall, color = DirectColor)
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
            SplitBar(vpn = snapshot.vpnBytes, direct = snapshot.directBytes, Modifier.fillMaxWidth())
            Spacer(Modifier.height(10.dp))
            if (mode == UsageStatsMode.SIMPLE) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    SplitLegend(Modifier.weight(1f), VpnColor, stringResource(R.string.usage_stats_vpn), snapshot.vpnBytes, bold = true)
                    SplitLegend(Modifier.weight(1f), DirectColor, stringResource(R.string.usage_stats_direct), snapshot.directBytes, bold = true)
                }
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SplitLegend(Modifier.weight(1f), VpnColor, stringResource(R.string.usage_stats_vpn), snapshot.vpnBytes)
                    SplitLegend(Modifier.weight(1f), DirectColor, stringResource(R.string.usage_stats_direct), snapshot.directBytes)
                }
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    DirectionCard(
                        Modifier.weight(1f),
                        stringResource(R.string.usage_stats_sent),
                        formatTrafficBytes(snapshot.totalTxBytes),
                        stringResource(R.string.usage_stats_sent_note, formatTrafficBytes(snapshot.vpnTxBytes))
                    )
                    DirectionCard(
                        Modifier.weight(1f),
                        stringResource(R.string.usage_stats_received),
                        formatTrafficBytes(snapshot.totalRxBytes),
                        stringResource(R.string.usage_stats_received_note, formatTrafficBytes(snapshot.vpnRxBytes))
                    )
                }
            }
        }
    }
}

private fun formatPercent(value: Double): String = String.format(Locale.US, "%.1f", value.coerceIn(0.0, 100.0))

@Composable
private fun SplitBar(vpn: Long, direct: Long, modifier: Modifier = Modifier) {
    val total = vpn.coerceAtLeast(0L) + direct.coerceAtLeast(0L)
    Row(modifier.height(7.dp).clip(RoundedCornerShape(4.dp)).background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.10f))) {
        if (total > 0L) {
            if (vpn > 0L) Box(Modifier.weight(vpn.toFloat()).fillMaxHeight().background(VpnColor))
            if (direct > 0L) Box(Modifier.weight(direct.toFloat()).fillMaxHeight().background(DirectColor))
        }
    }
}

@Composable
private fun SplitLegend(modifier: Modifier, color: Color, label: String, value: Long, bold: Boolean = false) {
    Column(modifier) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(7.dp).clip(CircleShape).background(color))
            Spacer(Modifier.width(5.dp))
            Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
        }
        Text(
            formatTrafficBytes(value),
            style = if (bold) MaterialTheme.typography.titleMedium else MaterialTheme.typography.bodyMedium,
            fontWeight = if (bold) FontWeight.SemiBold else FontWeight.Normal
        )
    }
}

@Composable
private fun DirectionCard(modifier: Modifier, title: String, total: String, viaVpn: String) {
    Surface(modifier, shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.38f)) {
        Column(Modifier.padding(10.dp)) {
            Text(title, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(total, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Text(viaVpn, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun AppsBreakdown(snapshot: UsageSnapshot, mode: UsageStatsMode) {
    val otherLabel = stringResource(R.string.usage_stats_other_apps)
    val rows = remember(snapshot, mode, otherLabel) {
        if (mode == UsageStatsMode.SIMPLE && snapshot.apps.size > 4) {
            snapshot.apps.take(4) + aggregateOtherApps(snapshot.apps.drop(4), otherLabel)
        } else snapshot.apps
    }
    Text(stringResource(R.string.usage_stats_by_apps), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 2.dp))
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        for (row in rows) {
            AppUsageCard(row, mode)
        }
    }
}

@Composable
private fun AppUsageCard(row: UsageAppRow, mode: UsageStatsMode) {
    Surface(shape = RoundedCornerShape(18.dp), color = glassSurface(0.66f)) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 11.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                AppAvatar(row)
                Spacer(Modifier.width(10.dp))
                Text(
                    row.label,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.width(8.dp))
                Text(formatTrafficBytes(row.totalBytes), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            }
            Spacer(Modifier.height(9.dp))
            SplitBar(vpn = row.vpnBytes, direct = row.directBytes, Modifier.fillMaxWidth())
            Spacer(Modifier.height(7.dp))
            if (mode == UsageStatsMode.SIMPLE) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    Text(stringResource(R.string.usage_stats_app_vpn, formatTrafficBytes(row.vpnBytes)), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.width(10.dp))
                    Text(stringResource(R.string.usage_stats_app_direct, formatTrafficBytes(row.directBytes)), style = MaterialTheme.typography.bodySmall, color = DirectColor)
                }
            } else {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Column(Modifier.weight(1f)) {
                        Text("↑ ${formatTrafficBytes(row.txBytes)}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text("↓ ${formatTrafficBytes(row.rxBytes)}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(R.string.usage_stats_app_vpn, formatTrafficBytes(row.vpnBytes)), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                        Text(stringResource(R.string.usage_stats_app_direct, formatTrafficBytes(row.directBytes)), style = MaterialTheme.typography.bodySmall, color = DirectColor)
                    }
                }
            }
        }
    }
}

@Composable
private fun AppAvatar(row: UsageAppRow) {
    val context = LocalContext.current
    val icon by produceState<ImageBitmap?>(initialValue = null, key1 = row.uid, key2 = row.label) {
        value = if (row.isOther || row.uid < 10000) null else withContext(Dispatchers.IO) {
            loadApplicationIcon(context.applicationContext, row.uid, row.label)
        }
    }
    val bitmap = icon
    if (bitmap != null) {
        Image(
            bitmap = bitmap,
            contentDescription = null,
            contentScale = ContentScale.Fit,
            modifier = Modifier.size(38.dp).clip(RoundedCornerShape(10.dp))
        )
    } else {
        // Агрегированная группа и системные/неустановленные UID не имеют своей иконки приложения.
        Box(
            Modifier.size(38.dp).clip(RoundedCornerShape(10.dp))
                .background(MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.16f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                Icons.Default.Apps,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(22.dp)
            )
        }
    }
}

/** Берёт настоящую иконку пакета, которому принадлежит UID из системной статистики. */
private fun loadApplicationIcon(context: Context, uid: Int, label: String): ImageBitmap? {
    val pm = context.packageManager
    val packages = runCatching { pm.getPackagesForUid(uid) }.getOrNull()?.filter { it.isNotBlank() } ?: return null
    val candidates = packages.mapNotNull { pkg ->
        runCatching {
            val info = pm.getApplicationInfo(pkg, 0)
            info to pm.getApplicationLabel(info).toString()
        }.getOrNull()
    }
    val info = (candidates.firstOrNull { it.second == label } ?: candidates.firstOrNull())?.first ?: return null
    val drawable = runCatching { info.loadIcon(pm) }.getOrNull() ?: return null
    return runCatching {
        drawable.toBitmap(width = 112, height = 112, config = Bitmap.Config.ARGB_8888).asImageBitmap()
    }.getOrNull()
}
