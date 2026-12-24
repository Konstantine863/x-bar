package com.xrayclient.app.ui.theme

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Вариант фона приложения: обычный градиент, усиленный акцент или своя картинка. */
sealed interface BackgroundStyle {
    data object Default : BackgroundStyle
    data object Accent : BackgroundStyle
    data class Custom(
        val uri: String,
        val dim: Float = 0.45f,
        val blur: Boolean = false,
        val opacity: Float = 1f,
        val scale: Float = 1f,
        val offsetX: Float = 0f,
        val offsetY: Float = 0f,
        val rotation: Float = 0f
    ) : BackgroundStyle
}

/** Текущий фон; XrayBackground читает его, чтобы пропустить картинку под звёздный слой. */
val LocalBackgroundStyle = staticCompositionLocalOf<BackgroundStyle> { BackgroundStyle.Default }

/** Собирает [BackgroundStyle] из сохранённых настроек DataStore. */
fun backgroundStyleOf(
    mode: String, uri: String, dim: Float, blur: Boolean,
    imageOpacity: Float = 1f, imageScale: Float = 1f, imageOffsetX: Float = 0f,
    imageOffsetY: Float = 0f, imageRotation: Float = 0f
): BackgroundStyle =
    when (mode) {
        "accent" -> BackgroundStyle.Accent
        "custom" -> if (uri.isNotBlank()) {
            BackgroundStyle.Custom(
                uri = uri, dim = dim.coerceIn(0f, 1f), blur = blur,
                opacity = imageOpacity.coerceIn(0f, 1f),
                scale = imageScale.coerceIn(1f, 3f),
                offsetX = imageOffsetX.coerceIn(-1f, 1f),
                offsetY = imageOffsetY.coerceIn(-1f, 1f),
                rotation = imageRotation.coerceIn(-180f, 180f)
            )
        } else {
            BackgroundStyle.Default
        }
        else -> BackgroundStyle.Default
    }

val LocalDefaultTextColor = staticCompositionLocalOf<Color> { Color.Unspecified }

private fun XrayTheme.toColorScheme(dark: Boolean): ColorScheme {
    return if (dark) {
        if (isDark) {
            darkColorScheme(
                primary = primary,
                onPrimary = onPrimary,
                primaryContainer = primaryContainer,
                onPrimaryContainer = onPrimaryContainer,
                secondary = secondary,
                onSecondary = onSecondary,
                tertiary = tertiary,
                background = background,
                onBackground = onBackground,
                surface = surface,
                onSurface = onSurface,
                surfaceVariant = surfaceVariant,
                onSurfaceVariant = onSurfaceVariant,
                outline = outline,
                error = error
            )
        } else {
            // Светлая тема при включённом тёмном режиме: тёмные поверхности M3,
            // акценты — из выбранной темы.
            darkColorScheme(
                primary = primary,
                secondary = secondary,
                tertiary = tertiary,
                error = error
            )
        }
    } else {
        lightColorScheme(
            primary = primary,
            onPrimary = onPrimary,
            primaryContainer = primaryContainer,
            onPrimaryContainer = onPrimaryContainer,
            secondary = secondary,
            onSecondary = onSecondary,
            tertiary = tertiary,
            background = background,
            onBackground = onBackground,
            surface = surface,
            onSurface = onSurface,
            surfaceVariant = surfaceVariant,
            onSurfaceVariant = onSurfaceVariant,
            outline = outline,
            error = error
        )
    }
}

@Composable
fun XrayClientTheme(
    themeName: String = ThemeManager.getAllThemes().first().name,
    darkTheme: Boolean = isSystemInDarkTheme(),
    background: BackgroundStyle = BackgroundStyle.Default,
    textColor: Color? = null,
    content: @Composable () -> Unit
) {
    val theme = ThemeManager.getThemeByName(themeName) ?: ThemeManager.getAllThemes().first()
    val dark = darkTheme || theme.isDark
    val scheme = theme.toColorScheme(dark).let { base ->
        // Пользовательский цвет шрифта: основной текст и подписи, фон не трогаем.
        if (textColor == null) {
            base
        } else {
            base.copy(
                onBackground = textColor,
                onSurface = textColor,
                onSurfaceVariant = textColor.copy(alpha = 0.78f)
            )
        }
    }
    CompositionLocalProvider(LocalBackgroundStyle provides background) {
        CompositionLocalProvider(LocalDefaultTextColor provides theme.toColorScheme(dark).onBackground) {
    MaterialTheme(
            colorScheme = scheme,
            typography = Typography()
        ) {
            val custom = background as? BackgroundStyle.Custom
            // Структура дерева постоянна: слой фона + content на фиксированных позициях,
            // иначе смена режима фона пересоздаёт навигацию и состояние экранов.
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.background)
            ) {
                Box(modifier = Modifier.fillMaxSize()) {
                    if (custom != null && custom.uri.isNotBlank()) {
                        // Картинка — под прозрачными Scaffold и звёздным полем.
                        BackgroundImage(
                            uri = custom.uri,
                            blur = custom.blur,
                            opacity = custom.opacity,
                            scale = custom.scale,
                            offsetX = custom.offsetX,
                            offsetY = custom.offsetY,
                            rotation = custom.rotation,
                            modifier = Modifier.fillMaxSize()
                        )
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(Color.Black.copy(alpha = custom.dim.coerceIn(0f, 1f)))
                        )
                    }
                }
                content()
            }
        }
    }
    }
}

/** Картинка фона из сохранённого content:// URI с необязательным размытием (API 31+). */
@Composable
internal fun BackgroundImage(
    uri: String,
    modifier: Modifier = Modifier,
    blur: Boolean = false,
    opacity: Float = 1f,
    scale: Float = 1f,
    offsetX: Float = 0f,
    offsetY: Float = 0f,
    rotation: Float = 0f,
    maxSize: Int = 1920
) {
    val context = LocalContext.current
    val image by produceState<ImageBitmap?>(initialValue = null, uri, maxSize) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                decodeSampledBitmap(context, Uri.parse(uri), maxSize)?.asImageBitmap()
            }.getOrNull()
        }
    }
    val bitmap = image ?: return
    val blurModifier = if (blur && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        Modifier.blur(18.dp)
    } else {
        Modifier
    }
    Image(
        bitmap = bitmap,
        contentDescription = null,
        modifier = modifier.graphicsLayer {
            scaleX = scale; scaleY = scale
            rotationZ = rotation
            translationX = offsetX * this.size.width * 0.5f
            translationY = offsetY * this.size.height * 0.5f
            alpha = opacity.coerceIn(0f, 1f)
        }.then(blurModifier),
        contentScale = ContentScale.Crop
    )
}

private fun decodeSampledBitmap(context: Context, uri: Uri, maxSize: Int): Bitmap? {
    val resolver = context.contentResolver
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
    val width = bounds.outWidth
    val height = bounds.outHeight
    if (width <= 0 || height <= 0) return null
    var sample = 1
    while (width / (sample * 2) >= maxSize || height / (sample * 2) >= maxSize) {
        sample *= 2
    }
    val options = BitmapFactory.Options().apply { inSampleSize = sample }
    return resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
}
