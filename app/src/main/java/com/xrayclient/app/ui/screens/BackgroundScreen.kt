package com.xrayclient.app.ui.screens

import android.content.Intent
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.xrayclient.app.R
import com.xrayclient.app.data.DataStoreManager
import com.xrayclient.app.ui.theme.BackgroundStyle
import com.xrayclient.app.ui.theme.BackgroundAnimationKind
import com.xrayclient.app.ui.theme.MIN_ANIMATION_SPEED
import com.xrayclient.app.ui.theme.MAX_ANIMATION_SPEED
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.roundToInt

private const val MODE_CUSTOM = "custom"

/** Фон приложения: прежние темы, встроенные анимации с фиксированными палитрами или своя картинка. */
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
    val animated = background as? BackgroundStyle.Animated
    var savedImage by remember { mutableStateOf(BackgroundStyle.Custom(uri = "")) }
    var savedAnimationEnabled by remember { mutableStateOf(DataStoreManager.DEFAULT_BACKGROUND_ANIMATION_ENABLED) }
    var savedAnimationSpeed by remember { mutableStateOf(DataStoreManager.DEFAULT_BACKGROUND_ANIMATION_SPEED) }
    var savedAnimationColor by remember { mutableStateOf<Int?>(null) }

    LaunchedEffect(Unit) {
        savedImage = BackgroundStyle.Custom(
            uri = store.loadBackgroundUri(),
            dim = store.loadBackgroundDim(),
            blur = store.loadBackgroundBlur(),
            opacity = store.loadBackgroundImageOpacity(),
            scale = store.loadBackgroundImageScale(),
            offsetX = store.loadBackgroundImageOffsetX(),
            offsetY = store.loadBackgroundImageOffsetY(),
            rotation = store.loadBackgroundImageRotation()
        )
        savedAnimationEnabled = store.loadBackgroundAnimationEnabled()
        savedAnimationSpeed = store.loadBackgroundAnimationSpeed()
        savedAnimationColor = store.loadBackgroundAnimationColor()
    }

    fun saveImage(style: BackgroundStyle.Custom) {
        savedImage = style
        scope.launch {
            store.saveBackgroundMode(MODE_CUSTOM)
            store.saveBackgroundUri(style.uri)
            store.saveBackgroundDim(style.dim)
            store.saveBackgroundBlur(style.blur)
            store.saveBackgroundImageOpacity(style.opacity)
            store.saveBackgroundImageScale(style.scale)
            store.saveBackgroundImageOffsetX(style.offsetX)
            store.saveBackgroundImageOffsetY(style.offsetY)
            store.saveBackgroundImageRotation(style.rotation)
        }
    }

    fun updateImage(transform: (BackgroundStyle.Custom) -> BackgroundStyle.Custom) {
        val current = custom ?: return
        val updated = transform(current)
        savedImage = updated
        onBackgroundChange(updated)
    }

    fun updateAnimation(transform: (BackgroundStyle.Animated) -> BackgroundStyle.Animated) {
        val current = animated ?: return
        val updated = transform(current)
        savedAnimationEnabled = updated.enabled
        savedAnimationSpeed = updated.speed
        savedAnimationColor = updated.colorArgb
        onBackgroundChange(updated)
    }

    val pickImage = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri, Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            }
            val style = (custom ?: savedImage).copy(uri = uri.toString())
            saveImage(style)
            onBackgroundChange(style)
        }
    }

    TunnelScaffold(titleRes = R.string.section_background, onBack = onBack) { padding ->
        Column(
            modifier = Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            TunnelSectionTitle(stringResource(R.string.background_mode))
            TunnelCard {
                ModeRow(R.string.background_mode_default, background is BackgroundStyle.Default) {
                    onBackgroundChange(BackgroundStyle.Default)
                    scope.launch { store.saveBackgroundMode("default") }
                }
                ModeRow(R.string.background_mode_accent, background is BackgroundStyle.Accent) {
                    onBackgroundChange(BackgroundStyle.Accent)
                    scope.launch { store.saveBackgroundMode("accent") }
                }
                ModeRow(R.string.background_mode_black, background is BackgroundStyle.Black) {
                    onBackgroundChange(BackgroundStyle.Black)
                    scope.launch { store.saveBackgroundMode("black") }
                }
                ModeRow(R.string.background_mode_white, background is BackgroundStyle.White) {
                    onBackgroundChange(BackgroundStyle.White)
                    scope.launch { store.saveBackgroundMode("white") }
                }
                ModeRow(R.string.background_mode_custom, custom != null) {
                    val style = custom ?: savedImage
                    if (style.uri.isBlank()) {
                        pickImage.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                    } else {
                        savedImage = style
                        onBackgroundChange(style)
                        scope.launch { store.saveBackgroundMode(MODE_CUSTOM) }
                    }
                }
            }

            TunnelSectionTitle(stringResource(R.string.background_anim_selection))
            TunnelCard {
                BackgroundAnimationKind.entries.forEach { kind ->
                    ModeRow(kind.titleRes, animated?.kind == kind) {
                        val base = animated
                        val style = if (base != null) base.copy(kind = kind) else BackgroundStyle.Animated(
                            kind = kind, enabled = savedAnimationEnabled, speed = savedAnimationSpeed,
                            colorArgb = savedAnimationColor
                        )
                        savedAnimationEnabled = style.enabled
                        savedAnimationSpeed = style.speed
                        savedAnimationColor = style.colorArgb
                        onBackgroundChange(style)
                        scope.launch { store.saveBackgroundMode(kind.mode) }
                    }
                }
            }

            TunnelSectionTitle(stringResource(R.string.background_image))
            TunnelCard {
                Text(
                    text = savedImage.uri.ifBlank { stringResource(R.string.background_not_set) },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 3, overflow = TextOverflow.Ellipsis
                )
                Button(onClick = { pickImage.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                    modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.background_pick)) }
            }

            if (custom != null) {
                TunnelSectionTitle(stringResource(R.string.background_effects))
                TunnelCard {
                    BackgroundSlider(stringResource(R.string.background_dim), custom.dim, 0f..1f, "${(custom.dim * 100).roundToInt()}%",
                        { value -> updateImage { it.copy(dim = value) } }, { scope.launch { store.saveBackgroundDim(savedImage.dim) } })
                    BackgroundSlider(stringResource(R.string.background_image_opacity), custom.opacity, 0f..1f, "${(custom.opacity * 100).roundToInt()}%",
                        { value -> updateImage { it.copy(opacity = value) } }, { scope.launch { store.saveBackgroundImageOpacity(savedImage.opacity) } })
                    BackgroundSlider(stringResource(R.string.background_image_scale), custom.scale, 1f..3f, String.format(Locale.getDefault(), "%.2f×", custom.scale),
                        { value -> updateImage { it.copy(scale = value) } }, { scope.launch { store.saveBackgroundImageScale(savedImage.scale) } })
                    BackgroundSlider(stringResource(R.string.background_image_offset_x), custom.offsetX, -1f..1f, "${(custom.offsetX * 100).roundToInt()}%",
                        { value -> updateImage { it.copy(offsetX = value) } }, { scope.launch { store.saveBackgroundImageOffsetX(savedImage.offsetX) } })
                    BackgroundSlider(stringResource(R.string.background_image_offset_y), custom.offsetY, -1f..1f, "${(custom.offsetY * 100).roundToInt()}%",
                        { value -> updateImage { it.copy(offsetY = value) } }, { scope.launch { store.saveBackgroundImageOffsetY(savedImage.offsetY) } })
                    BackgroundSlider(stringResource(R.string.background_image_rotation), custom.rotation, -180f..180f, "${custom.rotation.roundToInt()}°",
                        { value -> updateImage { it.copy(rotation = value) } }, { scope.launch { store.saveBackgroundImageRotation(savedImage.rotation) } })
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(stringResource(R.string.background_blur), style = MaterialTheme.typography.bodyLarge)
                            Text(stringResource(R.string.background_blur_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Switch(checked = custom.blur, onCheckedChange = { checked ->
                            updateImage { it.copy(blur = checked) }
                            scope.launch { store.saveBackgroundBlur(checked) }
                        }, enabled = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S)
                    }
                }
            }

            if (animated != null) {
                TunnelSectionTitle(stringResource(R.string.animation_enabled))
                TunnelCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(stringResource(R.string.animation_enabled), style = MaterialTheme.typography.bodyLarge)
                            Text(stringResource(R.string.animation_enabled_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Switch(checked = animated.enabled, onCheckedChange = { checked ->
                            updateAnimation { it.copy(enabled = checked) }
                            scope.launch { store.saveBackgroundAnimationEnabled(checked) }
                        })
                    }
                    BackgroundSlider(stringResource(R.string.animation_speed_title), animated.speed, MIN_ANIMATION_SPEED..MAX_ANIMATION_SPEED,
                        String.format(Locale.getDefault(), "%.2f×", animated.speed),
                        { value -> updateAnimation { it.copy(speed = value) } },
                        { scope.launch { store.saveBackgroundAnimationSpeed(savedAnimationSpeed) } })
                    AnimationColorSelector(animated.colorArgb) { argb ->
                        updateAnimation { it.copy(colorArgb = argb) }
                        scope.launch { store.saveBackgroundAnimationColor(argb) }
                    }
                }
            }

            TextButton(onClick = {
                val defaults = DataStoreManager
                val image = BackgroundStyle.Custom(uri = defaults.DEFAULT_BACKGROUND_URI, dim = defaults.DEFAULT_BACKGROUND_DIM, blur = defaults.DEFAULT_BACKGROUND_BLUR,
                    opacity = defaults.DEFAULT_BACKGROUND_IMAGE_OPACITY, scale = defaults.DEFAULT_BACKGROUND_IMAGE_SCALE, rotation = defaults.DEFAULT_BACKGROUND_IMAGE_ROTATION)
                savedImage = image
                savedAnimationEnabled = defaults.DEFAULT_BACKGROUND_ANIMATION_ENABLED
                savedAnimationSpeed = defaults.DEFAULT_BACKGROUND_ANIMATION_SPEED
                savedAnimationColor = null
                onBackgroundChange(BackgroundStyle.Default)
                scope.launch {
                    store.saveBackgroundMode(defaults.DEFAULT_BACKGROUND_MODE)
                    store.saveBackgroundUri(defaults.DEFAULT_BACKGROUND_URI)
                    store.saveBackgroundDim(defaults.DEFAULT_BACKGROUND_DIM)
                    store.saveBackgroundBlur(defaults.DEFAULT_BACKGROUND_BLUR)
                    store.saveBackgroundImageOpacity(defaults.DEFAULT_BACKGROUND_IMAGE_OPACITY)
                    store.saveBackgroundImageScale(defaults.DEFAULT_BACKGROUND_IMAGE_SCALE)
                    store.saveBackgroundImageOffsetX(0f)
                    store.saveBackgroundImageOffsetY(0f)
                    store.saveBackgroundImageRotation(defaults.DEFAULT_BACKGROUND_IMAGE_ROTATION)
                    store.saveBackgroundAnimationEnabled(defaults.DEFAULT_BACKGROUND_ANIMATION_ENABLED)
                    store.saveBackgroundAnimationSpeed(defaults.DEFAULT_BACKGROUND_ANIMATION_SPEED)
                    store.saveBackgroundAnimationColor(null)
                }
            }, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.background_reset)) }
        }
    }
}

@Composable
@OptIn(ExperimentalLayoutApi::class)
private fun AnimationColorSelector(selected: Int?, onSelect: (Int?) -> Unit) {
    Spacer(Modifier.height(12.dp))
    Text(stringResource(R.string.animation_color_title), style = MaterialTheme.typography.bodyLarge)
    Text(stringResource(R.string.animation_color_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Spacer(Modifier.height(8.dp))
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        ANIMATION_COLORS.forEach { preset ->
            val selectedNow = if (preset.argb == null) selected == null else selected == preset.argb
            FilterChip(selected = selectedNow, onClick = { onSelect(preset.argb) }, label = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (preset.argb != null) {
                        Box(Modifier.size(12.dp).clip(CircleShape).background(Color(preset.argb)))
                        Spacer(Modifier.width(6.dp))
                    }
                    Text(stringResource(preset.labelRes))
                }
            })
        }
    }
}

private data class AnimationColorPreset(val argb: Int?, @StringRes val labelRes: Int)
private val ANIMATION_COLORS = listOf(
    AnimationColorPreset(null, R.string.animation_color_auto),
    AnimationColorPreset(0xFF22D3EE.toInt(), R.string.animation_color_teal),
    AnimationColorPreset(0xFF38BDF8.toInt(), R.string.animation_color_sky),
    AnimationColorPreset(0xFF3B82F6.toInt(), R.string.animation_color_blue),
    AnimationColorPreset(0xFFA78BFA.toInt(), R.string.animation_color_violet),
    AnimationColorPreset(0xFFF472B6.toInt(), R.string.animation_color_pink),
    AnimationColorPreset(0xFF34D399.toInt(), R.string.animation_color_green),
    AnimationColorPreset(0xFFFBBF24.toInt(), R.string.animation_color_amber),
    AnimationColorPreset(0xFFF87171.toInt(), R.string.animation_color_red),
    AnimationColorPreset(0xFFBAE6FD.toInt(), R.string.animation_color_ice),
    AnimationColorPreset(0xFFFFFFFF.toInt(), R.string.animation_color_white),
)

@Composable
private fun BackgroundSlider(title: String, value: Float, range: ClosedFloatingPointRange<Float>, valueText: String,
    onValueChange: (Float) -> Unit, onValueChangeFinished: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(title, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        Text(valueText, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    Slider(value = value, onValueChange = onValueChange, onValueChangeFinished = onValueChangeFinished, valueRange = range)
}

@Composable
private fun ModeRow(@StringRes titleRes: Int, selected: Boolean, onClick: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().selectable(selected = selected, role = Role.RadioButton, onClick = onClick),
        verticalAlignment = Alignment.CenterVertically
    ) {
        RadioButton(selected = selected, onClick = null)
        Text(text = stringResource(titleRes), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(start = 8.dp))
    }
}
