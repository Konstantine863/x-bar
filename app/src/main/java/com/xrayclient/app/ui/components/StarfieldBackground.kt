package com.xrayclient.app.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.xrayclient.app.ui.theme.BackgroundStyle
import com.xrayclient.app.ui.theme.LocalBackgroundStyle
import com.xrayclient.app.ui.theme.LocalXrayTheme
import com.xrayclient.app.ui.theme.ThemeBackgroundArt
import com.xrayclient.app.ui.theme.ThemeDecoration
import com.xrayclient.app.ui.theme.decoration
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

/**
 * Одна звезда звёздного поля. Все величины предвычислены, чтобы draw() не аллоцировал.
 * dirX/dirY — направление от центра, z — глубина (сдвиг фазы полёта), size — базовый радиус в dp.
 */
private class Star(
    val dirX: Float,
    val dirY: Float,
    val z: Float,
    val phase: Float,
    val twinkle: Float,
    val size: Float,
)

/**
 * Анимированный звёздный фон: звёзды летят от центра к краям экрана.
 *
 * @param bgBrush градиент фона (рисуется первым слоем)
 * @param starColor цвет звёзд
 * @param muted приглушённый вариант для светлой темы (ниже прозрачность)
 * @param starCount количество звёзд (100..150)
 */
@Composable
fun StarfieldBackground(
    bgBrush: Brush,
    starColor: Color,
    muted: Boolean = false,
    starCount: Int = 130,
    modifier: Modifier = Modifier,
) {
    val stars = remember(starCount) {
        val random = Random(42)
        val twoPi = (PI * 2).toFloat()
        List(starCount) {
            val angle = random.nextFloat() * twoPi
            Star(
                dirX = cos(angle),
                dirY = sin(angle),
                z = random.nextFloat(),
                phase = random.nextFloat() * twoPi,
                twinkle = 1.5f + random.nextFloat() * 2.5f,
                size = 0.6f + random.nextFloat() * 1.8f,
            )
        }
    }

    val transition = rememberInfiniteTransition(label = "starfield")
    val progress = transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(animation = tween(durationMillis = 8000, easing = LinearEasing)),
        label = "starProgress",
    ).value

    Canvas(modifier = modifier) {
        drawRect(brush = bgBrush)

        val centerX = size.width / 2f
        val centerY = size.height / 2f
        val maxRadius = maxOf(size.width, size.height) * 0.55f
        val densityScale = density
        val mutedFactor = if (muted) 0.45f else 1f

        for (star in stars) {
            val travel = (star.z + progress) % 1f
            val eased = travel * travel
            val x = centerX + star.dirX * eased * maxRadius
            val y = centerY + star.dirY * eased * maxRadius
            val twinkleFactor =
                0.55f + 0.45f * sin(star.phase + progress * 6.2831855f * star.twinkle)
            val alpha = (0.12f + 0.88f * eased) * mutedFactor * twinkleFactor
            if (alpha <= 0.02f) continue
            val radius = star.size * densityScale * (0.35f + eased * 1.4f)
            drawCircle(
                color = starColor.copy(alpha = alpha.coerceIn(0f, 0.95f)),
                radius = radius,
                center = Offset(x, y),
            )
        }
    }
}

/**
 * Полноэкранный фон темы: градиент + звёздное поле + тёмная вуаль для читаемости.
 * Для [BackgroundStyle.Custom] картинка уже нарисована под этим слоем, градиент делается
 * полупрозрачным, а [BackgroundStyle.Accent] усиливает цвета темы.
 * Контент кладётся поверх.
 */
@Composable
fun XrayBackground(
    modifier: Modifier = Modifier,
    showHeaderArt: Boolean = false,
    content: @Composable () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val isDark = scheme.surface.luminance() < 0.5f
    val style = LocalBackgroundStyle.current
    val themeDecoration = LocalXrayTheme.current.decoration
    val gradient = when (style) {
        is BackgroundStyle.Custom -> Brush.verticalGradient(
            listOf(
                scheme.background.copy(alpha = 0.15f),
                scheme.surface.copy(alpha = 0.05f),
                scheme.background.copy(alpha = 0.35f),
            ),
        )
        BackgroundStyle.Accent -> Brush.verticalGradient(
            listOf(
                scheme.primary.copy(alpha = if (isDark) 0.55f else 0.25f),
                scheme.background.copy(alpha = 0.70f),
                scheme.tertiary.copy(alpha = if (isDark) 0.40f else 0.20f),
            ),
        )
        BackgroundStyle.Black, BackgroundStyle.White, is BackgroundStyle.Animated -> Brush.verticalGradient(listOf(Color.Transparent, Color.Transparent))
        BackgroundStyle.Default -> Brush.verticalGradient(
            if (isDark) {
                listOf(
                    scheme.background,
                    scheme.primary.copy(alpha = 0.12f),
                    scheme.background,
                )
            } else {
                listOf(
                    scheme.surface,
                    scheme.primary.copy(alpha = 0.18f),
                    scheme.surface,
                )
            },
        )
    }

    val solid = when (style) {
        BackgroundStyle.Black -> Color.Black
        BackgroundStyle.White -> Color.White
        else -> Color.Transparent
    }
    Box(modifier = modifier.fillMaxSize().background(solid)) {
        if (style is BackgroundStyle.Animated) {
            AnimatedBackground(style, Modifier.fillMaxSize())
        } else if (style == BackgroundStyle.Default && themeDecoration != ThemeDecoration.NONE) {
            // Новогодние темы: собственная рисованная сцена вместо звёздного градиента.
            ThemeBackgroundArt(themeDecoration, Modifier.fillMaxSize(), showHeaderArt)
        } else if (style !is BackgroundStyle.Black && style !is BackgroundStyle.White) {
            // Прежние темы и картинка: градиент темы и классический звёздный полёт.
            StarfieldBackground(
                bgBrush = gradient,
                starColor = if (isDark) Color.White else scheme.primary,
                muted = !isDark,
                modifier = Modifier.fillMaxSize(),
            )
            if (isDark && style !is BackgroundStyle.Custom) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = 0.12f)),
                )
            }
        }
        content()
    }
}

/** Контраст двух цветов по WCAG (1..21). */
private fun contrastRatio(a: Color, b: Color): Float {
    val la = a.luminance()
    val lb = b.luminance()
    val hi = maxOf(la, lb)
    val lo = minOf(la, lb)
    return (hi + 0.05f) / (lo + 0.05f)
}

/**
 * Подмешивает цвет текста, пока он не станет различим на фоне (порог 3.0).
 * Нужно для пастельных тем, где primary/tertiary светлее самого фона.
 */
private fun readableOn(color: Color, background: Color, onBackground: Color): Color {
    if (contrastRatio(color, background) >= 3f) return color
    var step = 0.2f
    var result = color
    while (step <= 0.9f) {
        result = lerp(color, onBackground, step)
        if (contrastRatio(result, background) >= 3f) return result
        step += 0.15f
    }
    return result
}

/** Заголовок TopAppBar с градиентом primary → tertiary. */
@Composable
fun GradientTitle(text: String, modifier: Modifier = Modifier, style: TextStyle = MaterialTheme.typography.titleLarge) {
    val scheme = MaterialTheme.colorScheme
    // На светлых темах primary/tertiary слишком бледные — подмешиваем цвет текста,
    // чтобы заголовок не сливался с фоном.
    val brush = Brush.linearGradient(
        listOf(
            readableOn(scheme.primary, scheme.background, scheme.onBackground),
            readableOn(scheme.tertiary, scheme.background, scheme.onBackground),
        ),
    )
    Text(
        text = text,
        modifier = modifier,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        style = style.copy(brush = brush),
    )
}

/** Главная CTA-кнопка с градиентом primary → tertiary, скруглением 28dp и тенью. */
@Composable
fun GradientButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    loading: Boolean = false,
    icon: ImageVector? = null,
) {
    val scheme = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(28.dp)
    val brush = Brush.linearGradient(listOf(scheme.primary, scheme.tertiary))
    Box(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .shadow(
                elevation = 10.dp,
                shape = shape,
                ambientColor = scheme.primary,
                spotColor = scheme.primary,
            )
            .alpha(if (enabled) 1f else 0.55f)
            .clip(shape)
            .background(brush)
            .clickable(enabled = enabled && !loading, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (loading) {
                CircularProgressIndicator(
                    modifier = Modifier.size(20.dp),
                    strokeWidth = 2.dp,
                    color = scheme.onPrimary,
                )
                Spacer(Modifier.width(12.dp))
            } else if (icon != null) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = scheme.onPrimary,
                    modifier = Modifier.size(20.dp),
                )
                Spacer(Modifier.width(10.dp))
            }
            Text(
                text = text,
                color = scheme.onPrimary,
                style = MaterialTheme.typography.titleMedium,
            )
        }
    }
}

/** FAB с градиентом primary → tertiary. */
@Composable
fun GradientFab(
    onClick: () -> Unit,
    icon: ImageVector,
    contentDescription: String?,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val brush = Brush.linearGradient(listOf(scheme.primary, scheme.tertiary))
    Box(
        modifier = modifier
            .size(56.dp)
            .shadow(
                elevation = 8.dp,
                shape = CircleShape,
                ambientColor = scheme.primary,
                spotColor = scheme.primary,
            )
            .clip(CircleShape)
            .background(brush)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(imageVector = icon, contentDescription = contentDescription, tint = scheme.onPrimary)
    }
}

/** Пульсирующая точка статуса (пульсация включается при CONNECTED). */
@Composable
fun PulseDot(color: Color, pulsing: Boolean, modifier: Modifier = Modifier) {
    val alpha = if (pulsing) {
        val transition = rememberInfiniteTransition(label = "statusPulse")
        transition.animateFloat(
            initialValue = 0.35f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 900),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "statusPulseAlpha",
        ).value
    } else {
        1f
    }
    Box(
        modifier = modifier
            .size(10.dp)
            .clip(CircleShape)
            .background(color.copy(alpha = alpha)),
    )
}
