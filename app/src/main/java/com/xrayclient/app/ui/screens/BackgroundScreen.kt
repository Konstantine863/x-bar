package com.xrayclient.app.ui.screens

import android.content.Intent
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.xrayclient.app.R
import com.xrayclient.app.data.DataStoreManager
import com.xrayclient.app.ui.theme.BackgroundStyle
import kotlinx.coroutines.launch

private const val MODE_DEFAULT = "default"
private const val MODE_ACCENT = "accent"
private const val MODE_CUSTOM = "custom"

/**
 * Выбор фона приложения: градиент темы, акцентные цвета или своя картинка
 * с затемнением и размытием.
 */
@Composable
fun BackgroundScreen(
    onBack: () -> Unit,
    background: BackgroundStyle,
    onBackgroundChange: (BackgroundStyle) -> Unit
) {
    val context = LocalContext.current
    val store = remember { DataStoreManager(context.applicationContext) }
    val scope = rememberCoroutineScope()
    val custom = background as? BackgroundStyle.Custom
    // Последние сохранённые параметры картинки: возвращают её без повторной настройки.
    var savedUri by remember { mutableStateOf("") }
    var savedDim by remember { mutableStateOf(DataStoreManager.DEFAULT_BACKGROUND_DIM) }
    var savedBlur by remember { mutableStateOf(DataStoreManager.DEFAULT_BACKGROUND_BLUR) }

    LaunchedEffect(Unit) {
        savedUri = store.loadBackgroundUri()
        savedDim = store.loadBackgroundDim()
        savedBlur = store.loadBackgroundBlur()
    }

    val pickImage = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            }
            val dim = custom?.dim ?: savedDim
            val blur = custom?.blur ?: savedBlur
            savedUri = uri.toString()
            savedDim = dim
            savedBlur = blur
            scope.launch {
                store.saveBackgroundMode(MODE_CUSTOM)
                store.saveBackgroundUri(uri.toString())
                store.saveBackgroundDim(dim)
                store.saveBackgroundBlur(blur)
            }
            onBackgroundChange(BackgroundStyle.Custom(uri.toString(), dim, blur))
        }
    }

    fun selectMode(mode: String) {
        val style = when (mode) {
            MODE_ACCENT -> BackgroundStyle.Accent
            MODE_CUSTOM -> {
                val uri = custom?.uri ?: savedUri
                if (uri.isBlank()) {
                    pickImage.launch(
                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                    )
                    return
                }
                BackgroundStyle.Custom(
                    uri = uri,
                    dim = custom?.dim ?: savedDim,
                    blur = custom?.blur ?: savedBlur
                )
            }
            else -> BackgroundStyle.Default
        }
        scope.launch { store.saveBackgroundMode(mode) }
        onBackgroundChange(style)
    }

    val dim = custom?.dim ?: savedDim
    val shownUri = custom?.uri ?: savedUri

    TunnelScaffold(titleRes = R.string.section_background, onBack = onBack) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            TunnelSectionTitle(stringResource(R.string.background_mode))
            TunnelCard {
                ModeRow(
                    titleRes = R.string.background_mode_default,
                    selected = background is BackgroundStyle.Default,
                    onClick = { selectMode(MODE_DEFAULT) }
                )
                ModeRow(
                    titleRes = R.string.background_mode_accent,
                    selected = background is BackgroundStyle.Accent,
                    onClick = { selectMode(MODE_ACCENT) }
                )
                ModeRow(
                    titleRes = R.string.background_mode_custom,
                    selected = custom != null,
                    onClick = { selectMode(MODE_CUSTOM) }
                )
            }

            TunnelSectionTitle(stringResource(R.string.background_image))
            TunnelCard {
                Text(
                    text = if (shownUri.isBlank()) {
                        stringResource(R.string.background_not_set)
                    } else {
                        shownUri
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis
                )
                Button(
                    onClick = {
                        pickImage.launch(
                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                        )
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(stringResource(R.string.background_pick))
                }
            }

            TunnelSectionTitle(stringResource(R.string.background_effects))
            TunnelCard {
                Text(
                    text = stringResource(R.string.background_dim),
                    style = MaterialTheme.typography.bodyLarge
                )
                Slider(
                    value = dim,
                    onValueChange = { value ->
                        custom?.let { onBackgroundChange(it.copy(dim = value)) }
                    },
                    onValueChangeFinished = {
                        scope.launch { store.saveBackgroundDim(dim) }
                    },
                    valueRange = 0f..0.8f,
                    enabled = custom != null
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.background_blur),
                            style = MaterialTheme.typography.bodyLarge
                        )
                        Text(
                            text = stringResource(R.string.background_blur_note),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = custom?.blur ?: savedBlur,
                        onCheckedChange = { checked ->
                            savedBlur = checked
                            custom?.let { onBackgroundChange(it.copy(blur = checked)) }
                            scope.launch { store.saveBackgroundBlur(checked) }
                        },
                        enabled = custom != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
                    )
                }
            }

            TextButton(
                onClick = {
                    scope.launch {
                        store.saveBackgroundMode(DataStoreManager.DEFAULT_BACKGROUND_MODE)
                        store.saveBackgroundUri(DataStoreManager.DEFAULT_BACKGROUND_URI)
                        store.saveBackgroundDim(DataStoreManager.DEFAULT_BACKGROUND_DIM)
                        store.saveBackgroundBlur(DataStoreManager.DEFAULT_BACKGROUND_BLUR)
                    }
                    savedUri = DataStoreManager.DEFAULT_BACKGROUND_URI
                    savedDim = DataStoreManager.DEFAULT_BACKGROUND_DIM
                    savedBlur = DataStoreManager.DEFAULT_BACKGROUND_BLUR
                    onBackgroundChange(BackgroundStyle.Default)
                },
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(stringResource(R.string.background_reset))
            }
        }
    }
}

@Composable
private fun ModeRow(
    @StringRes titleRes: Int,
    selected: Boolean,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick),
        verticalAlignment = Alignment.CenterVertically
    ) {
        RadioButton(selected = selected, onClick = null)
        Text(
            text = stringResource(titleRes),
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.padding(start = 8.dp)
        )
    }
}
