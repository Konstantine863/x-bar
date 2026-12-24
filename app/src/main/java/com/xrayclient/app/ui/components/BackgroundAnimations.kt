package com.xrayclient.app.ui.components

import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.dp
import com.xrayclient.app.ui.theme.BackgroundAnimationKind
import com.xrayclient.app.ui.theme.BackgroundStyle
import com.xrayclient.app.ui.theme.MAX_ANIMATION_SPEED
import com.xrayclient.app.ui.theme.MIN_ANIMATION_SPEED
import kotlinx.coroutines.isActive
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/* Встроенные палитры; пользователь может заменить только основной цвет. */
internal data class Palette(val primary: Color, val secondary: Color, val accent: Color)
private val Palettes = mapOf(
    BackgroundAnimationKind.STARS to Palette(Color(0xFF67E8F9), Color(0xFFA78BFA), Color.White),
    BackgroundAnimationKind.AURORA to Palette(Color(0xFF34D399), Color(0xFFA78BFA), Color(0xFF22D3EE)),
    BackgroundAnimationKind.METEORS to Palette(Color(0xFFBAE6FD), Color(0xFFA78BFA), Color(0xFFF0ABFC)),
    BackgroundAnimationKind.ORBITS to Palette(Color(0xFFFBBF24), Color(0xFF38BDF8), Color(0xFFA78BFA)),
    BackgroundAnimationKind.PARTICLES to Palette(Color(0xFF38BDF8), Color(0xFFA78BFA), Color(0xFFBAE6FD)),
    BackgroundAnimationKind.NEBULA to Palette(Color(0xFFF472B6), Color(0xFF3B82F6), Color(0xFF8B5CF6)),
    BackgroundAnimationKind.NETWORK to Palette(Color(0xFF22D3EE), Color(0xFFA78BFA), Color(0xFFF0ABFC)),
    BackgroundAnimationKind.CIRCUIT to Palette(Color(0xFF22D3EE), Color(0xFFA78BFA), Color(0xFFF472B6)),
    BackgroundAnimationKind.DATA_FLOW to Palette(Color(0xFF22D3EE), Color(0xFFA78BFA), Color(0xFF34D399)),
    BackgroundAnimationKind.DIGITAL_RAIN to Palette(Color(0xFF34D399), Color(0xFF6EE7B7), Color(0xFFBAE6FD)),
    BackgroundAnimationKind.PIXEL_WAVE to Palette(Color(0xFF38BDF8), Color(0xFFA78BFA), Color(0xFF22D3EE)),
    BackgroundAnimationKind.POLLEN to Palette(Color(0xFFFBBF24), Color(0xFF34D399), Color(0xFFBAE6FD)),
    BackgroundAnimationKind.LIQUID to Palette(Color(0xFFF472B6), Color(0xFF3B82F6), Color(0xFFFBBF24)),
    BackgroundAnimationKind.WAVES to Palette(Color(0xFF22D3EE), Color(0xFF3B82F6), Color(0xFFA78BFA)),
    BackgroundAnimationKind.TOPOGRAPHY to Palette(Color(0xFF2DD4BF), Color(0xFF0EA5E9), Color(0xFF99F6E4)),
    BackgroundAnimationKind.RIPPLES to Palette(Color(0xFF38BDF8), Color(0xFF22D3EE), Color(0xFFA78BFA)),
    BackgroundAnimationKind.SNOW to Palette(Color(0xFFBAE6FD), Color(0xFFA78BFA), Color(0xFF38BDF8)),
)

private const val ANIM_START = 2.4f
private const val TAU = 6.2831855f
private fun mix(a: Color, b: Color, k: Float): Color {
    val t = k.coerceIn(0f, 1f)
    return Color(a.red + (b.red - a.red) * t, a.green + (b.green - a.green) * t, a.blue + (b.blue - a.blue) * t, 1f)
}
private fun fract(v: Float): Float = v - kotlin.math.floor(v)
private fun phase(t: Float, speed: Float, offset: Float) = fract(t * speed + offset)
private fun glow(center: Offset, radius: Float, color: Color, alpha: Float) = Brush.radialGradient(
    listOf(color.copy(alpha = alpha), color.copy(alpha = alpha * 0.35f), color.copy(alpha = 0f)), center, radius.coerceAtLeast(1f))

internal fun animationPalette(kind: BackgroundAnimationKind, customColorArgb: Int?): Palette {
    val base = Palettes.getValue(kind)
    return if (customColorArgb == null) base else base.copy(
        primary = Color(customColorArgb or 0xFF000000.toInt())
    )
}

/** Один кадровый цикл на экран; скорость и цвет читаются без перезапуска времени. */
@Composable
internal fun AnimatedBackground(style: BackgroundStyle.Animated, modifier: Modifier = Modifier) {
    val palette = animationPalette(style.kind, style.colorArgb)
    val currentSpeed by rememberUpdatedState(style.speed.coerceIn(MIN_ANIMATION_SPEED, MAX_ANIMATION_SPEED))
    var time by remember(style.kind) { mutableFloatStateOf(ANIM_START) }
    LaunchedEffect(style.kind, style.enabled) {
        time = ANIM_START
        if (!style.enabled) return@LaunchedEffect
        var previous = 0L
        while (isActive) {
            withFrameNanos { now ->
                if (previous != 0L) {
                    val dt = ((now - previous) / 1_000_000_000f).coerceIn(0f, 0.05f)
                    time = (time + dt * currentSpeed).coerceAtMost(1_000_000f)
                }
                previous = now
            }
        }
    }
    val rainPaint = remember { Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.MONOSPACE; textAlign = Paint.Align.CENTER } }
    Canvas(modifier.fillMaxSize()) {
        if (size.width <= 0f || size.height <= 0f) return@Canvas
        drawBuiltinAnimation(style.kind, palette, time, rainPaint)
    }
}

private fun DrawScope.drawBuiltinAnimation(kind: BackgroundAnimationKind, p: Palette, t: Float, textPaint: Paint) {
    when (kind) {
        BackgroundAnimationKind.STARS -> drawStarFlight(p, t)
        BackgroundAnimationKind.AURORA -> drawAurora(p, t)
        BackgroundAnimationKind.METEORS -> drawMeteors(p, t)
        BackgroundAnimationKind.ORBITS -> drawOrbits(p, t)
        BackgroundAnimationKind.PARTICLES -> drawParticles(p, t)
        BackgroundAnimationKind.NEBULA -> drawNebula(p, t)
        BackgroundAnimationKind.NETWORK -> drawNetwork(p, t)
        BackgroundAnimationKind.CIRCUIT -> drawCircuit(p, t)
        BackgroundAnimationKind.DATA_FLOW -> drawDataFlow(p, t)
        BackgroundAnimationKind.DIGITAL_RAIN -> drawDigitalRain(p, t, textPaint)
        BackgroundAnimationKind.PIXEL_WAVE -> drawPixelWave(p, t)
        BackgroundAnimationKind.POLLEN -> drawPollen(p, t)
        BackgroundAnimationKind.LIQUID -> drawLiquid(p, t)
        BackgroundAnimationKind.WAVES -> drawWaves(p, t)
        BackgroundAnimationKind.TOPOGRAPHY -> drawTopography(p, t)
        BackgroundAnimationKind.RIPPLES -> drawRipples(p, t)
        BackgroundAnimationKind.SNOW -> drawSnow(p, t)
    }
}

private fun DrawScope.backdrop(p: Palette, strength: Float = 0.12f) {
    val top = mix(Color(0xFF05070E), p.primary, strength)
    val bottom = mix(Color(0xFF03050A), p.secondary, strength * 0.75f)
    drawRect(Brush.verticalGradient(colors = listOf(top, mix(top, bottom, 0.48f), bottom), startY = 0f, endY = size.height))
}

private class StarDot(val dx: Float, val dy: Float, val z: Float, val phase: Float, val twinkle: Float, val radius: Float)
private val starDots: List<StarDot> by lazy {
    val r = Random(42); val twoPi = TAU
    List(130) {
        val angle = r.nextFloat() * twoPi.toFloat()
        val dx = cos(angle); val dy = sin(angle); val z = r.nextFloat()
        val phase = r.nextFloat() * twoPi; val twinkle = 1.5f + r.nextFloat() * 2.5f
        val radius = 0.6f + r.nextFloat() * 1.8f
        StarDot(dx, dy, z, phase, twinkle, radius)
    }
}
private fun DrawScope.drawStarFlight(p: Palette, t: Float) {
    val progress = (t / 8f) % 1f
    val top = mix(Color(0xFF060A18), p.primary, 0.10f); val bottom = mix(Color(0xFF050711), p.secondary, 0.12f)
    drawRect(Brush.verticalGradient(colors = listOf(top, mix(Color(0xFF080C1B), p.secondary, 0.08f), bottom), startY = 0f, endY = size.height))
    val cx = size.width / 2f; val cy = size.height / 2f; val maxR = maxOf(size.width, size.height) * 0.55f
    starDots.forEachIndexed { i, star ->
        val travel = fract(star.z + progress); val eased = travel * travel
        val fadeIn = (travel / 0.12f).coerceIn(0f, 1f); val fadeOut = ((1f - travel) / 0.15f).coerceIn(0f, 1f)
        val twinkle = 0.83f + 0.17f * fsin(star.phase + progress * TAU * star.twinkle)
        val alpha = (eased * eased * 0.95f + 0.06f) * fadeIn * fadeOut * twinkle
        if (alpha <= 0.015f) return@forEachIndexed
        val x = cx + star.dx * eased * maxR; val y = cy + star.dy * eased * maxR
        val radius = star.radius * density * (0.35f + eased * 1.4f)
        val col = if (i % 4 == 0) p.secondary else p.primary
        drawCircle(glow(Offset(x, y), radius * 3.6f, col, alpha * 0.45f), radius * 3.6f, Offset(x, y))
        drawCircle(p.accent.copy(alpha = alpha.coerceIn(0f, 0.95f)), radius, Offset(x, y))
    }
}
private fun fsin(v: Float): Float = sin(v.toDouble()).toFloat()
private fun fcos(v: Float): Float = cos(v.toDouble()).toFloat()

private fun DrawScope.drawAurora(p: Palette, t: Float) {
    backdrop(p, 0.08f)
    val r = Random(17)
    repeat(44) {
        val x = r.nextFloat() * size.width; val y = r.nextFloat() * size.height * 0.82f
        val a = (0.16f + r.nextFloat() * 0.36f) * (0.82f + 0.18f * fsin(t * 0.7f + it))
        drawCircle(Color.White.copy(alpha = a), density * (0.7f + r.nextFloat() * 1.1f), Offset(x, y))
    }
    for (i in 0 until 5) {
        val baseY = size.height * (0.18f + i * 0.105f)
        val wave = size.height * 0.035f
        val path = Path().apply {
            moveTo(-size.width * 0.08f, baseY + fsin(t * 0.22f + i) * wave)
            cubicTo(size.width * 0.20f, baseY - wave * (1.4f + fsin(t * 0.31f + i * 1.3f)),
                size.width * 0.36f, baseY + wave * (2.1f + fsin(t * 0.27f + i)),
                size.width * 0.55f, baseY + fsin(t * 0.19f + i * 0.8f) * wave)
            cubicTo(size.width * 0.73f, baseY - wave * (1.5f + fsin(t * 0.25f + i * 1.7f)),
                size.width * 0.86f, baseY + wave * 1.8f, size.width * 1.08f, baseY - fsin(t * 0.21f + i * 0.6f) * wave)
            lineTo(size.width * 1.08f, baseY + size.height * (0.13f + 0.018f * i))
            cubicTo(size.width * 0.80f, baseY + size.height * (0.20f + 0.025f * i) + fsin(t * 0.26f + i) * wave,
                size.width * 0.24f, baseY + size.height * (0.13f + 0.014f * i), -size.width * 0.08f, baseY + size.height * 0.11f)
            close()
        }
        val c = when (i % 3) { 0 -> p.primary; 1 -> p.secondary; else -> p.accent }
        val shade = mix(Color(0xFF07111F), c, 0.75f)
        drawPath(path, Brush.verticalGradient(colors = listOf(
            shade.copy(alpha = 0f), c.copy(alpha = 0.05f), c.copy(alpha = 0.24f), p.accent.copy(alpha = 0.11f), shade.copy(alpha = 0f)
        ), startY = baseY - size.height * 0.09f, endY = baseY + size.height * 0.30f))
    }
}

private fun DrawScope.drawMeteors(p: Palette, t: Float) {
    backdrop(p, 0.09f)
    val r = Random(29)
    repeat(76) {
        val x = r.nextFloat() * size.width; val y = r.nextFloat() * size.height
        val rr = density * (0.55f + r.nextFloat() * 1.2f)
        drawCircle(Color.White.copy(alpha = 0.12f + r.nextFloat() * 0.38f), rr, Offset(x, y))
    }
    for (i in 0 until 6) {
        val q = fract(t * (0.095f + i * 0.012f) + i * 0.173f).coerceIn(0f, 1f)
        val length = size.width * (0.09f + i * 0.012f)
        val hx = size.width * (1.08f - i * 0.045f) - q * size.width * 1.25f
        val hy = size.height * (0.05f + i * 0.075f) + q * size.height * 0.47f
        val dx = 0.78f; val dy = -0.63f
        for (k in 0..12) {
            val f = k / 12f; val a = (1f - f) * (0.58f - 0.045f * f)
            val start = Offset(hx + dx * length * f, hy + dy * length * f)
            val end = Offset(hx + dx * length * (f + 0.085f), hy + dy * length * (f + 0.085f))
            drawLine(mix(p.primary, p.secondary, f).copy(alpha = a.coerceAtMost(0.8f)), start, end, strokeWidth = density * (1.2f + 2.1f * (1f - f)), cap = StrokeCap.Round)
        }
        drawCircle(glow(Offset(hx, hy), length * 0.18f, p.accent, 0.6f), length * 0.18f, Offset(hx, hy))
        drawCircle(Color.White, density * (1.8f + i * 0.12f), Offset(hx, hy))
    }
}

private fun DrawScope.drawOrbits(p: Palette, t: Float) {
    backdrop(p, 0.10f)
    val r = Random(31)
    repeat(52) {
        drawCircle(Color.White.copy(alpha = 0.10f + r.nextFloat() * 0.3f), density * (0.5f + r.nextFloat()), Offset(r.nextFloat() * size.width, r.nextFloat() * size.height))
    }
    val center = Offset(size.width * 0.48f, size.height * 0.43f)
    val tilt = -17f; val tiltRad = tilt * PI.toFloat() / 180f; val ct = fcos(tiltRad); val st = fsin(tiltRad)
    drawCircle(glow(center, size.width * 0.22f, p.primary, 0.34f), size.width * 0.22f, center)
    drawCircle(p.primary.copy(alpha = 0.95f), size.width * 0.029f, center)
    val planetColors = listOf(p.primary, p.secondary, p.accent, Color(0xFFF0ABFC), p.primary)
    for (i in 0 until 5) {
        val rx = size.width * (0.125f + i * 0.082f); val ry = rx * (0.39f + i * 0.026f)
        rotate(tilt, center) { drawOval(p.accent.copy(alpha = 0.15f + i * 0.035f), center - Offset(rx, ry), Size(rx * 2f, ry * 2f), style = Stroke(width = density * 1.05f)) }
        val a = t * (0.52f / (1f + i * 0.42f)) + i * 1.9f
        val lx = rx * fcos(a); val ly = ry * fsin(a)
        val pos = Offset(center.x + lx * ct - ly * st, center.y + lx * st + ly * ct)
        val radius = density * (2.4f + i * 0.55f); val col = planetColors[i]
        drawCircle(glow(pos, radius * 4.8f, col, 0.40f), radius * 4.8f, pos)
        drawCircle(col, radius, pos)
    }
}

private fun DrawScope.drawParticles(p: Palette, t: Float) {
    backdrop(p, 0.11f)
    val center = Offset(size.width * 0.5f, size.height * 0.42f); val radius = min(size.width, size.height) * 0.255f
    drawCircle(glow(center, radius * 1.9f, p.secondary, 0.15f), radius * 1.9f, center)
    val rotateAngle = t * 0.32f; val ca = fcos(rotateAngle); val sa = fsin(rotateAngle)
    val count = 180
    val baseTilt = -0.24f; val cb = fcos(baseTilt); val sb = fsin(baseTilt)
    for (i in 0 until count) {
        val y0 = 1f - 2f * (i + 0.5f) / count; val ring = sqrt((1f - y0 * y0).coerceAtLeast(0f))
        val theta = i * 2.399963f
        val x0 = ring * fcos(theta); val z0 = ring * fsin(theta)
        val xr = x0 * ca + z0 * sa; val zr = -x0 * sa + z0 * ca
        val xb = xr * cb - y0 * sb; val yb = xr * sb + y0 * cb
        val depth = (zr + 1f) * 0.5f
        val pos = Offset(center.x + xb * radius, center.y + yb * radius)
        val dotR = density * (0.9f + depth * 1.75f); val alpha = 0.22f + depth * 0.68f
        val col = mix(p.primary, p.secondary, (i % 11) / 10f)
        if (i % 5 == 0) drawCircle(glow(pos, dotR * 4.4f, col, alpha * 0.35f), dotR * 4.4f, pos)
        drawCircle(col.copy(alpha = alpha), dotR, pos)
    }
}

private fun DrawScope.drawNebula(p: Palette, t: Float) {
    drawRect(Color(0xFF080514)); drawRect(Brush.verticalGradient(colors = listOf(Color(0xFF0D0724), Color(0xFF070510), Color(0xFF04040C)), startY = 0f, endY = size.height))
    val m = min(size.width, size.height)
    val colors = listOf(p.primary, p.secondary, p.accent, Color(0xFF2DD4BF), Color(0xFFF0ABFC))
    for (i in 0 until 5) {
        val ph = i * 1.31f
        val cx = size.width * (0.5f + 0.28f * fsin(t * (0.11f + i * 0.013f) + ph))
        val cy = size.height * (0.36f + 0.16f * fcos(t * (0.09f + i * 0.011f) + ph * 1.7f)) + i * size.height * 0.055f
        val rad = m * (0.37f + 0.05f * i + 0.025f * fsin(t * 0.22f + ph))
        drawCircle(glow(Offset(cx, cy), rad, colors[i], 0.26f), rad, Offset(cx, cy))
    }
    val r = Random(91)
    repeat(58) {
        val x = r.nextFloat() * size.width; val y = r.nextFloat() * size.height
        val tw = 0.62f + 0.38f * fsin(t * (0.5f + r.nextFloat()) + r.nextFloat() * TAU)
        drawCircle(Color.White.copy(alpha = (0.15f + r.nextFloat() * 0.52f) * tw), density * (0.55f + r.nextFloat() * 1.1f), Offset(x, y))
    }
}

private class NetNode(val nx: Float, val ny: Float, val phase: Float)
private val netNodes: List<NetNode> by lazy { val r = Random(113); List(28) { NetNode(0.05f + r.nextFloat() * 0.9f, 0.07f + r.nextFloat() * 0.86f, r.nextFloat() * TAU) } }
private fun DrawScope.drawNetwork(p: Palette, t: Float) {
    backdrop(p, 0.10f)
    val pts = netNodes.map { Offset(size.width * (it.nx + 0.018f * fsin(t * 0.17f + it.phase)), size.height * (it.ny + 0.022f * fcos(t * 0.15f + it.phase * 1.4f))) }
    for (i in pts.indices) for (j in i + 1 until pts.size) {
        val d = (pts[i] - pts[j]).getDistance(); if (d > min(size.width, size.height) * 0.285f) continue
        val closeness = 1f - d / (min(size.width, size.height) * 0.285f); val shimmer = 0.78f + 0.22f * fsin(t * 0.8f + i + j * 0.7f)
        drawLine(p.primary.copy(alpha = (0.07f + closeness * 0.25f) * shimmer), pts[i], pts[j], strokeWidth = density * (0.65f + closeness * 0.7f))
        if ((i * 7 + j) % 4 == 0) {
            val q = phase(t, 0.11f + ((i + j) % 5) * 0.014f, (i * 0.173f + j * 0.29f) % 1f)
            val pos = Offset(pts[i].x + (pts[j].x - pts[i].x) * q, pts[i].y + (pts[j].y - pts[i].y) * q)
            val c = if ((i + j) % 3 == 0) p.accent else p.secondary
            drawCircle(glow(pos, density * 14f, c, 0.36f), density * 14f, pos); drawCircle(c, density * 1.7f, pos)
        }
    }
    pts.forEachIndexed { i, pt ->
        val c = if (i % 5 == 0) p.secondary else p.primary; val rr = density * (2.1f + (i % 3) * 0.65f)
        drawCircle(glow(pt, rr * 4f, c, 0.30f), rr * 4f, pt); drawCircle(c.copy(alpha = 0.94f), rr, pt); drawCircle(Color.White.copy(alpha = 0.8f), rr * 0.38f, pt)
    }
}

private val circuitRoutes: List<List<Offset>> = listOf(
    listOf(Offset(0.00f,0.13f),Offset(0.18f,0.13f),Offset(0.24f,0.19f),Offset(0.55f,0.19f),Offset(0.63f,0.10f),Offset(1.00f,0.10f)),
    listOf(Offset(0.00f,0.32f),Offset(0.12f,0.32f),Offset(0.20f,0.24f),Offset(0.41f,0.24f),Offset(0.48f,0.32f),Offset(1.00f,0.32f)),
    listOf(Offset(0.00f,0.47f),Offset(0.30f,0.47f),Offset(0.39f,0.39f),Offset(0.68f,0.39f),Offset(0.75f,0.47f),Offset(1.00f,0.47f)),
    listOf(Offset(0.00f,0.64f),Offset(0.16f,0.64f),Offset(0.27f,0.53f),Offset(0.52f,0.53f),Offset(0.61f,0.65f),Offset(0.82f,0.65f),Offset(0.91f,0.58f),Offset(1.00f,0.58f)),
    listOf(Offset(0.00f,0.78f),Offset(0.36f,0.78f),Offset(0.43f,0.70f),Offset(0.64f,0.70f),Offset(0.72f,0.80f),Offset(1.00f,0.80f)),
    listOf(Offset(0.00f,0.91f),Offset(0.22f,0.91f),Offset(0.30f,0.86f),Offset(0.50f,0.86f),Offset(0.57f,0.92f),Offset(0.80f,0.92f),Offset(0.88f,0.84f),Offset(1.00f,0.84f))
)
private fun DrawScope.drawCircuit(p: Palette, t: Float) {
    backdrop(p, 0.09f)
    circuitRoutes.forEachIndexed { idx, route ->
        val pts = route.map { Offset(it.x * size.width, it.y * size.height) }
        val path = Path().apply { moveTo(pts.first().x, pts.first().y); for (k in 1 until pts.size) lineTo(pts[k].x, pts[k].y) }
        drawPath(path, p.primary.copy(alpha = 0.19f), style = Stroke(width = density * 1.15f))
        pts.forEach { pt -> drawCircle(p.primary.copy(alpha = 0.32f), density * 2.0f, pt, style = Stroke(width = density)) }
        val lengths = FloatArray(pts.size); var total = 0f
        for (k in 1 until pts.size) { lengths[k] = total; total += (pts[k] - pts[k - 1]).getDistance() }
        val pulses = if (idx % 2 == 0) 2 else 1
        for (n in 0 until pulses) {
            val q = fract(t * (0.105f + idx * 0.013f) + idx * 0.19f + n * 0.47f); val target = q * total
            var seg = 1; while (seg < pts.size - 1 && lengths[seg] < target) seg++
            val d = lengths[seg] - lengths[seg - 1]; val f = if (d > 0f) ((target - lengths[seg - 1]) / d).coerceIn(0f, 1f) else 0f
            val pos = Offset(pts[seg - 1].x + (pts[seg].x - pts[seg - 1].x) * f, pts[seg - 1].y + (pts[seg].y - pts[seg - 1].y) * f)
            val c = when ((idx + n) % 3) { 0 -> p.accent; 1 -> p.primary; else -> p.secondary }
            for (k in 1..5) {
                val behind = (target - k * density * 4f).coerceAtLeast(0f); var s = 1; while (s < pts.size - 1 && lengths[s] < behind) s++
                val dd = lengths[s] - lengths[s - 1]; val ff = if (dd > 0f) ((behind - lengths[s - 1]) / dd).coerceIn(0f, 1f) else 0f
                val tp = Offset(pts[s - 1].x + (pts[s].x - pts[s - 1].x) * ff, pts[s - 1].y + (pts[s].y - pts[s - 1].y) * ff)
                drawLine(c.copy(alpha = 0.36f * (1f - k / 6f)), tp, pos, strokeWidth = density * 1.3f, cap = StrokeCap.Round)
            }
            drawCircle(glow(pos, density * 15f, c, 0.48f), density * 15f, pos); drawCircle(c, density * 2.1f, pos); drawCircle(Color.White.copy(alpha = 0.82f), density * 0.8f, pos)
        }
    }
}

private class FlowParticle(val lane: Float, val offset: Float, val speed: Float, val amp: Float, val phase: Float, val tail: Float, val paletteIndex: Int)
private val flowParticles: List<FlowParticle> by lazy { val r = Random(71); List(66) { FlowParticle(r.nextFloat(), r.nextFloat(), 0.065f + r.nextFloat() * 0.125f, 0.5f + r.nextFloat(), r.nextFloat() * TAU, 0.028f + r.nextFloat() * 0.055f, (r.nextFloat() * 3f).toInt().coerceAtMost(2)) } }
private fun DrawScope.drawDataFlow(p: Palette, t: Float) {
    backdrop(p, 0.09f)
    for (particle in flowParticles) {
        val x = fract(particle.offset + t * particle.speed) * size.width * 1.16f - size.width * 0.08f
        fun fy(px: Float) = size.height * (0.08f + particle.lane * 0.84f) + size.height * 0.03f * particle.amp * fsin(px / size.width * 7.5f + t * 0.48f + particle.phase)
        val head = Offset(x, fy(x)); val tailX = x - particle.tail * size.width; val tail = Offset(tailX, fy(tailX))
        val col = when (particle.paletteIndex) { 0 -> p.primary; 1 -> p.secondary; else -> p.accent }
        val atmosphere = 0.62f + 0.38f * fsin(particle.phase + t * 0.35f); val alpha = (0.34f + particle.amp * 0.26f) * atmosphere
        drawLine(Brush.linearGradient(listOf(col.copy(alpha = 0f), col.copy(alpha = alpha.coerceAtMost(0.9f))), tail, head), tail, head, strokeWidth = density * (1.1f + particle.amp * 0.8f), cap = StrokeCap.Round)
        drawCircle(col.copy(alpha = (alpha + 0.15f).coerceAtMost(1f)), density * (1.1f + particle.amp * 0.75f), head)
    }
}

private fun DrawScope.drawDigitalRain(p: Palette, t: Float, textPaint: Paint) {
    drawRect(Brush.verticalGradient(colors = listOf(Color(0xFF020B0A), mix(Color(0xFF041310), p.primary, 0.07f), Color(0xFF020807)), startY = 0f, endY = size.height))
    val columns = 24; val glyphs = "0123456789ABCDEF"; val step = size.width / columns; val lineHeight = 23f * density
    textPaint.textSize = 15.5f * density; val r = Random(37)
    for (i in 0 until columns) {
        val offset = r.nextFloat(); val speed = 0.11f + r.nextFloat() * 0.15f; val brightness = 0.6f + r.nextFloat() * 0.4f
        val q = fract(t * speed + offset); val headY = -size.height * 0.08f + q * (size.height + lineHeight * 9f)
        for (trail in 0 until 10) {
            val y = headY - trail * lineHeight; if (y < 0f || y > size.height + lineHeight) continue
            val fade = (1f - trail / 10f); val flicker = 0.94f + 0.06f * fsin(t * 1.2f + i + trail)
            val color = when { trail == 0 -> Color.White; trail < 3 -> mix(p.primary, p.secondary, trail * 0.2f); else -> p.primary }
            textPaint.color = color.copy(alpha = (if (trail == 0) 0.88f else (0.12f + fade * 0.66f) * brightness) * flicker).toArgb()
            val glyph = glyphs[(i * 7 + trail * 5 + (t * 1.9f).toInt()).mod(glyphs.length)]
            drawContext.canvas.nativeCanvas.drawText(glyph.toString(), (i + 0.5f) * step, y, textPaint)
        }
    }
}

private fun DrawScope.drawPixelWave(p: Palette, t: Float) {
    drawRect(Brush.verticalGradient(colors = listOf(Color(0xFF060916), Color(0xFF0B0D25), Color(0xFF040610)), startY = 0f, endY = size.height))
    val cols = 30; val rows = 20; val cell = min(size.width / 36f, size.height / 31f); val gap = cell * 1.22f
    val startX = (size.width - cols * gap) / 2f; val startY = (size.height - rows * gap) / 2f - size.height * 0.03f
    for (y in 0 until rows) for (x in 0 until cols) {
        val wave = fsin(x * 0.50f + y * 0.37f + t * 1.45f) * 0.5f + 0.5f
        val breath = fsin(x * 0.22f - y * 0.41f + t * 0.33f) * 0.18f + 0.82f
        val energy = (wave * breath).coerceIn(0f, 1f); val alpha = 0.10f + energy * 0.72f
        val col = mix(p.secondary, p.primary, ((x * 0.37f + y * 0.46f + t * 0.21f) % 1f + 1f) % 1f)
        val px = startX + x * gap; val py = startY + y * gap; val d = cell * (0.29f + energy * 0.24f)
        drawCircle(col.copy(alpha = alpha), d, Offset(px + cell * 0.5f, py + cell * 0.5f))
    }
}

private fun DrawScope.drawPollen(p: Palette, t: Float) {
    backdrop(p, 0.07f)
    val r = Random(123)
    repeat(38) { i ->
        val baseX = r.nextFloat(); val baseY = r.nextFloat(); val speed = 0.012f + r.nextFloat() * 0.033f
        val sway = 0.015f + r.nextFloat() * 0.045f; val phase = r.nextFloat() * TAU; val sizeSeed = r.nextFloat(); val colorSeed = r.nextInt(3)
        val q = fract(baseY - t * speed); val y = size.height * (1.08f - q * 1.16f)
        val x = size.width * (baseX + sway * fsin(t * (0.24f + sizeSeed * 0.2f) + phase)) + size.width * 0.012f * fsin(t * 0.11f + phase)
        val col = when (colorSeed) { 0 -> p.primary; 1 -> p.secondary; else -> p.accent }
        val pulse = 0.80f + 0.20f * fsin(t * (0.55f + sizeSeed * 0.4f) + phase); val radius = density * (1.15f + sizeSeed * 3.1f) * pulse
        drawCircle(glow(Offset(x, y), radius * 6.8f, col, 0.18f + sizeSeed * 0.14f), radius * 6.8f, Offset(x, y))
        drawCircle(mix(col, Color.White, 0.28f).copy(alpha = 0.72f + 0.20f * pulse), radius, Offset(x, y))
    }
}

private fun DrawScope.drawLiquid(p: Palette, t: Float) {
    drawRect(Color(0xFF050711)); val m = min(size.width, size.height)
    val colors = listOf(p.primary, p.secondary, p.accent, Color(0xFFA78BFA))
    for (i in 0 until 4) {
        val ph = i * 1.75f; val cx = size.width * (0.5f + 0.31f * fsin(t * (0.113f + i * 0.011f) + ph))
        val cy = size.height * (0.42f + 0.255f * fcos(t * (0.091f + i * 0.014f) + ph * 1.6f)) + (i - 1.5f) * size.height * 0.09f
        val rad = m * (0.40f + 0.07f * fsin(t * 0.18f + ph) + i * 0.035f)
        drawCircle(glow(Offset(cx, cy), rad, colors[i], 0.33f), rad, Offset(cx, cy))
    }
}

private fun DrawScope.drawWaves(p: Palette, t: Float) {
    backdrop(p, 0.08f)
    val palette = listOf(p.secondary, p.accent, p.primary, mix(p.secondary, p.primary, 0.55f), Color(0xFF0E7490))
    for (layer in 0 until 5) {
        val baseY = size.height * (0.49f + layer * 0.095f); val amp = size.height * (0.040f - layer * 0.004f)
        val path = Path().apply {
            moveTo(-8f, size.height + 8f); lineTo(-8f, baseY + amp * fsin(t * (0.52f + layer * 0.10f) + layer))
            val samples = 56
            for (k in 0..samples) { val x = size.width * k / samples; val y = baseY + amp * fsin(k * 0.205f + t * (0.62f + layer * 0.11f) + layer * 0.9f) + amp * 0.38f * fsin(k * 0.43f - t * 0.43f + layer * 1.8f); lineTo(x, y) }
            lineTo(size.width + 8f, size.height + 8f); close()
        }
        val c = palette[layer]; val alpha = 0.44f - layer * 0.038f
        drawPath(path, Brush.verticalGradient(colors = listOf(mix(c, Color.White, 0.12f).copy(alpha = alpha + 0.10f), c.copy(alpha = alpha), mix(c, Color.Black, 0.5f).copy(alpha = alpha + 0.14f)), startY = baseY - amp, endY = size.height))
    }
}

private fun DrawScope.contour(center: Offset, maxRadius: Float, rings: Int, colors: Pair<Color, Color>, t: Float, phase: Float) {
    for (ring in 0 until rings) {
        val radius = maxRadius * (ring + 1) / rings; val path = Path(); val samples = 72
        for (k in 0..samples) {
            val a = TAU * k / samples; val wobble = 1f + 0.105f * fsin(3f * a + t * 0.21f + phase + ring * 0.08f) + 0.062f * fsin(5f * a - t * 0.17f + phase) + 0.045f * fcos(2f * a + t * 0.12f + phase)
            val x = center.x + fcos(a) * radius * wobble; val y = center.y + fsin(a) * radius * wobble * 0.88f
            if (k == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        path.close(); val c = mix(colors.first, colors.second, ring.toFloat() / (rings - 1).coerceAtLeast(1))
        val alpha = (0.19f + 0.28f * (1f - ring.toFloat() / rings)) * (0.80f + 0.20f * fsin(t * 0.38f + phase + ring * 0.34f))
        drawPath(path, c.copy(alpha = alpha.coerceAtMost(0.75f)), style = Stroke(width = density * (1.25f + 0.17f * (rings - ring))))
    }
}
private fun DrawScope.drawTopography(p: Palette, t: Float) {
    drawRect(Brush.verticalGradient(listOf(Color(0xFF031312), mix(Color(0xFF052220), p.primary, 0.10f), Color(0xFF03100F)), startY = 0f, endY = size.height))
    val m = min(size.width, size.height)
    contour(Offset(size.width * 0.47f, size.height * 0.43f), m * 0.36f, 9, p.primary to p.secondary, t, 0f)
    contour(Offset(size.width * 0.77f, size.height * 0.20f), m * 0.155f, 6, p.accent to p.primary, t, 1.3f)
    contour(Offset(size.width * 0.19f, size.height * 0.82f), m * 0.12f, 4, p.secondary to p.accent, t, 2.2f)
}

private fun DrawScope.drawRipples(p: Palette, t: Float) {
    drawRect(Brush.verticalGradient(colors = listOf(Color(0xFF050C16), mix(Color(0xFF071827), p.primary, 0.07f), Color(0xFF030811)), startY = 0f, endY = size.height))
    val maxRadius = size.width * 0.43f; val r = Random(59)
    repeat(12) { i ->
        val bx = 0.06f + r.nextFloat() * 0.88f; val by = 0.08f + r.nextFloat() * 0.84f; val phase = r.nextFloat(); val speed = 0.055f + r.nextFloat() * 0.055f; val sizeSeed = r.nextFloat()
        val center = Offset(size.width * bx, size.height * by); val col = when (i % 3) { 0 -> p.primary; 1 -> p.secondary; else -> p.accent }
        for (ring in 0 until 2) {
            val q = fract(t * speed + phase - ring * 0.15f); val radius = q * maxRadius * (0.65f + sizeSeed * 0.45f)
            if (radius < density * 2f) continue
            val alpha = (1f - q) * (1f - q) * (0.54f - ring * 0.10f)
            drawCircle(col.copy(alpha = alpha.coerceIn(0f, 0.7f)), radius, center, style = Stroke(width = density * (1.0f + 1.4f * (1f - q) - ring * 0.25f)))
        }
        drawCircle(mix(col, Color.White, 0.4f).copy(alpha = 0.55f), density * (1.3f + sizeSeed * 1.2f), center)
    }
}

private fun DrawScope.drawSnow(p: Palette, t: Float) {
    drawRect(Brush.verticalGradient(colors = listOf(Color(0xFF07101D), mix(Color(0xFF0A1528), p.secondary, 0.10f), Color(0xFF050A14)), startY = 0f, endY = size.height))
    val r = Random(71)
    repeat(36) { i ->
        val baseX = r.nextFloat(); val baseY = r.nextFloat(); val fallSpeed = 0.035f + r.nextFloat() * 0.070f; val swayAmount = 0.45f + r.nextFloat(); val phase = r.nextFloat() * TAU; val sizeSeed = r.nextFloat(); val colorSeed = r.nextInt(3)
        val q = fract(baseY + t * fallSpeed); val y = -size.height * 0.08f + q * size.height * 1.16f
        val x = size.width * (baseX + 0.038f * swayAmount * fsin(t * (0.42f + sizeSeed * 0.22f) + phase)) + size.width * 0.018f * fsin(t * 0.23f + phase)
        val col = when (colorSeed) { 0 -> p.primary; 1 -> p.secondary; else -> p.accent }
        val radius = density * (1.4f + sizeSeed * 3.5f); val alpha = 0.50f + sizeSeed * 0.36f; val pos = Offset(x, y)
        if (i % 4 == 0) drawCircle(glow(pos, radius * 4.2f, col, 0.18f), radius * 4.2f, pos)
        if (sizeSeed < 0.22f) { drawCircle(col.copy(alpha = alpha), radius * 0.68f, pos); return@repeat }
        val rotation = t * (0.18f + sizeSeed * 0.50f) * (if (i % 2 == 0) 1f else -1f) + phase
        for (arm in 0 until 6) {
            val angle = rotation + arm * (PI.toFloat() / 3f); val dir = Offset(fcos(angle), fsin(angle))
            val end = pos + dir * radius; val branchBase = pos + dir * (radius * 0.58f)
            drawLine(col.copy(alpha = alpha), pos, end, strokeWidth = density * (0.85f + sizeSeed * 0.65f), cap = StrokeCap.Round)
            if (sizeSeed > 0.38f) {
                for (sign in listOf(-1f, 1f)) { val ba = angle + sign * 0.95f; drawLine(col.copy(alpha = alpha * 0.82f), branchBase, branchBase + Offset(fcos(ba), fsin(ba)) * (radius * 0.34f), strokeWidth = density * 0.8f, cap = StrokeCap.Round) }
            }
        }
        drawCircle(Color.White.copy(alpha = alpha * 0.9f), density * (0.9f + sizeSeed * 0.8f), pos)
    }
}
