package com.xrayclient.app.ui.theme

import android.graphics.Paint as NativePaint
import android.graphics.Typeface
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** Сезонное оформление поверх палитры. Старые 24 темы остаются без декора. */
enum class ThemeDecoration { NONE, MOROZ, GINGER, RETRO, AURORA, BAUBLE, MORNING }

val XrayTheme.decoration: ThemeDecoration
    get() = when (name) {
        XrayNewYearMoroz.name -> ThemeDecoration.MOROZ
        XrayNewYearGinger.name -> ThemeDecoration.GINGER
        XrayNewYearRetro.name -> ThemeDecoration.RETRO
        XrayNewYearAurora.name -> ThemeDecoration.AURORA
        XrayNewYearBauble.name -> ThemeDecoration.BAUBLE
        XrayNewYearMorning.name -> ThemeDecoration.MORNING
        else -> ThemeDecoration.NONE
    }

private data class TinselPalette(
    val dark: Color, val main: Color, val mid: Color, val light: Color,
    val accents: List<Color>, val gradient: List<Color>? = null, val glow: Color? = null
)

private fun tinselPalette(decoration: ThemeDecoration): TinselPalette? = when (decoration) {
    ThemeDecoration.MOROZ -> TinselPalette(
        Color(0xFF527B91), Color(0xFFB6E0EF), Color(0xFFE7F7FF), Color(0xFFFFFFFF),
        listOf(Color(0xFFB1ACFF), Color(0xFFEAD999)), glow = Color(0xFFA6E8FF)
    )
    ThemeDecoration.GINGER -> TinselPalette(
        Color(0xFF74391F), Color(0xFFE7B566), Color(0xFFFFE8C2), Color(0xFFFFF9E9),
        listOf(Color(0xFFF47E7A), Color(0xFFA8D985), Color(0xFFF6D88A))
    )
    ThemeDecoration.RETRO -> TinselPalette(
        Color(0xFF5B421F), Color(0xFFD2A75B), Color(0xFFFFE7AD), Color(0xFFFFF3C7),
        listOf(Color(0xFFD75F65), Color(0xFFB23F4A))
    )
    ThemeDecoration.AURORA -> TinselPalette(
        Color(0xFF0B4D5B), Color(0xFF63E6D1), Color(0xFFD1FFF5), Color(0xFFFFFFFF),
        listOf(Color(0xFFFF9EDB), Color(0xFFB394FF), Color(0xFF63E6D1)),
        gradient = listOf(Color(0xFF63E6D1), Color(0xFF68B8F2), Color(0xFFB394FF), Color(0xFFFF9EDB)),
        glow = Color(0xFF65E8DC)
    )
    ThemeDecoration.BAUBLE -> TinselPalette(
        Color(0xFF6D511D), Color(0xFFE8C57A), Color(0xFFFFF0BD), Color(0xFFFFF9DD),
        listOf(Color(0xFFD75D70), Color(0xFFA9D9D2))
    )
    ThemeDecoration.MORNING -> TinselPalette(
        Color(0xFF6FA5BC), Color(0xFFCDEBF7), Color(0xFFF6FDFF), Color(0xFFFFFFFF),
        listOf(Color(0xFFD9A441), Color(0xFF64B9E6)), glow = Color(0xFFF5FCFF)
    )
    ThemeDecoration.NONE -> null
}

/** Мишура по всему внешнему контуру блока провайдера: шапка, подсказки и серверы. */
fun DrawScope.drawProviderTinsel(decoration: ThemeDecoration) {
    val t = tinselPalette(decoration) ?: return
    val inset = 2.dp.toPx()
    val topLeft = Offset(inset, inset)
    val rectSize = Size(size.width - inset * 2f, size.height - inset * 2f)
    val corner = CornerRadius(21.dp.toPx())
    fun ring(color: Color, width: Float, dash: FloatArray? = null, cap: StrokeCap = StrokeCap.Round) {
        drawRoundRect(
            color = color,
            topLeft = topLeft,
            size = rectSize,
            cornerRadius = corner,
            style = Stroke(
                width = width.dp.toPx(),
                cap = cap,
                join = StrokeJoin.Round,
                pathEffect = dash?.let { PathEffect.dashPathEffect(it.map { v -> v.dp.toPx() }.toFloatArray()) }
            )
        )
    }
    t.glow?.let { ring(it.copy(alpha = 0.16f), 17f) }
    ring(t.dark.copy(alpha = 0.86f), 11.2f)
    val body: Brush = t.gradient?.let {
        Brush.linearGradient(it, start = Offset.Zero, end = Offset(size.width, size.height))
    } ?: Brush.linearGradient(listOf(t.main, t.main), start = Offset.Zero, end = Offset(size.width, size.height))
    drawRoundRect(body, topLeft = topLeft, size = rectSize, cornerRadius = corner, style = Stroke(8.6.dp.toPx(), cap = StrokeCap.Round))
    // Круглые «пушистые» стежки: короткий штрих с круглыми концами превращается в бусины.
    ring(t.mid, 10.2f, floatArrayOf(0.1f, 4.75f))
    ring(t.light.copy(alpha = 0.72f), 5.4f, floatArrayOf(2.6f, 7.1f))
    ring(Color.White.copy(alpha = 0.9f), 1.15f, floatArrayOf(1.0f, 9.0f))
    val accents = t.accents.ifEmpty { listOf(t.main) }
    accents.forEachIndexed { i, accent ->
        ring(accent.copy(alpha = 0.96f), 3.1f, floatArrayOf(0.1f, 19.4f + i * 2.1f))
    }
}

// ——— Ниже: сезонные фоны для режима «Градиент темы». Контент рисуется поверх. ———
@Composable
fun ThemeBackgroundArt(decoration: ThemeDecoration, modifier: Modifier = Modifier, showHeaderArt: Boolean = true) {
    Canvas(modifier) {
        when (decoration) {
            ThemeDecoration.MOROZ -> drawMoroz()
            ThemeDecoration.GINGER -> drawGinger()
            ThemeDecoration.RETRO -> drawRetro()
            ThemeDecoration.AURORA -> drawAurora()
            ThemeDecoration.BAUBLE -> drawBauble()
            ThemeDecoration.MORNING -> drawMorning()
            ThemeDecoration.NONE -> return@Canvas
        }
        if (!showHeaderArt) {
            // На внутренних экранах верхние игрушки и ленты не должны спорить с заголовком.
            val top = when (decoration) {
                ThemeDecoration.MOROZ -> Color(0xFF061426)
                ThemeDecoration.GINGER -> Color(0xFF2B140D)
                ThemeDecoration.RETRO -> Color(0xFF061F19)
                ThemeDecoration.AURORA -> Color(0xFF061522)
                ThemeDecoration.BAUBLE -> Color(0xFF071F18)
                ThemeDecoration.MORNING -> Color(0xFFF0F9FD)
                ThemeDecoration.NONE -> Color.Transparent
            }
            drawRect(
                Brush.verticalGradient(
                    0f to top,
                    0.5f to top.copy(alpha = 0.96f),
                    1f to top.copy(alpha = 0f),
                    startY = 0f,
                    endY = p(124f)
                )
            )
        }
    }
}

private fun DrawScope.p(v: Float): Float = v.dp.toPx()
private fun DrawScope.dot(x: Float, y: Float, r: Float, color: Color, alpha: Float = 1f) {
    drawCircle(color.copy(alpha = color.alpha * alpha), p(r), Offset(p(x), p(y)))
}

private fun DrawScope.line(x1: Float, y1: Float, x2: Float, y2: Float, color: Color, width: Float, alpha: Float = 1f) {
    drawLine(color.copy(alpha = color.alpha * alpha), Offset(p(x1), p(y1)), Offset(p(x2), p(y2)), p(width), StrokeCap.Round)
}

private fun DrawScope.poly(points: List<Pair<Float, Float>>, color: Color, alpha: Float = 1f) {
    val path = Path()
    points.forEachIndexed { i, (x, y) -> if (i == 0) path.moveTo(p(x), p(y)) else path.lineTo(p(x), p(y)) }
    path.close()
    drawPath(path, color.copy(alpha = color.alpha * alpha))
}

private fun DrawScope.pine(x: Float, baseY: Float, height: Float, color: Color, alpha: Float = 1f) {
    val w = height * 0.46f
    val top = baseY - height
    poly(listOf(x to top, x + w * 0.46f to top + height * 0.49f, x - w * 0.46f to top + height * 0.49f), color, alpha)
    poly(listOf(x to top + height * 0.28f, x + w * 0.5f to top + height * 0.74f, x - w * 0.5f to top + height * 0.74f), color, alpha)
    poly(listOf(x to top + height * 0.5f, x + w * 0.56f to baseY, x - w * 0.56f to baseY), color, alpha)
    drawRect(color.copy(alpha = color.alpha * alpha), Offset(p(x - w * 0.08f), p(baseY - height * 0.06f)), Size(p(w * 0.16f), p(height * 0.12f)))
}

private fun DrawScope.snowflake(x: Float, y: Float, r: Float, color: Color, alpha: Float = 1f) {
    repeat(3) { i ->
        val a = i * PI / 3.0
        val dx = cos(a).toFloat() * r
        val dy = sin(a).toFloat() * r
        line(x - dx, y - dy, x + dx, y + dy, color, 1.1f, alpha)
    }
}

private fun DrawScope.ornament(x: Float, hangEndY: Float, r: Float, color: Color, band: Color, capColor: Color = Color(0xFFE3BC72)) {
    line(x, 0f, x, hangEndY - r, capColor, 1.3f, 0.8f)
    drawRoundRect(capColor, Offset(p(x - r * 0.27f), p(hangEndY - r * 1.12f)), Size(p(r * 0.54f), p(r * 0.32f)), CornerRadius(p(1.5f)))
    val center = Offset(p(x), p(hangEndY))
    drawCircle(color, p(r), center)
    drawCircle(Brush.radialGradient(listOf(Color.White.copy(alpha = 0.5f), Color.Transparent), center = Offset(p(x - r * 0.3f), p(hangEndY - r * 0.38f)), radius = p(r * 0.82f)), p(r), center)
    drawLine(band.copy(alpha = 0.7f), Offset(p(x - r * 0.9f), p(hangEndY + r * 0.1f)), Offset(p(x + r * 0.9f), p(hangEndY + r * 0.1f)), p(1.6f))
    dot(x - r * 0.32f, hangEndY - r * 0.42f, r * 0.17f, Color.White, 0.48f)
}

private fun DrawScope.drawMoroz() {
    val w = size.width / density
    val h = size.height / density
    drawRect(Brush.verticalGradient(listOf(Color(0xFF061426), Color(0xFF08172B), Color(0xFF0D2235))))
    val moonX = w - 48f
    val moonY = 66f
    drawCircle(Brush.radialGradient(listOf(Color(0x4438A6C9), Color.Transparent), center = Offset(p(moonX), p(moonY)), radius = p(110f)), p(110f), Offset(p(moonX), p(moonY)))
    dot(moonX, moonY, 17f, Color(0xFFE8F3F5), 0.94f)
    dot(moonX - 4f, moonY - 4f, 5f, Color(0xFFC2DEE8), 0.6f)
    dot(moonX + 5f, moonY + 3f, 3f, Color(0xFFB4D4DF), 0.55f)
    val stars = listOf(
        Triple(0.07f, 0.055f, 1.3f), Triple(0.20f, 0.04f, 0.9f), Triple(0.36f, 0.082f, 1.45f),
        Triple(0.52f, 0.055f, 0.9f), Triple(0.68f, 0.105f, 0.8f), Triple(0.93f, 0.14f, 1.1f),
        Triple(0.12f, 0.17f, 0.8f), Triple(0.76f, 0.21f, 0.9f), Triple(0.91f, 0.31f, 0.95f),
        Triple(0.045f, 0.36f, 0.7f), Triple(0.57f, 0.41f, 0.75f), Triple(0.82f, 0.51f, 1.1f),
        Triple(0.15f, 0.59f, 0.8f), Triple(0.94f, 0.62f, 1.25f), Triple(0.38f, 0.7f, 0.75f),
        Triple(0.72f, 0.78f, 0.9f), Triple(0.06f, 0.81f, 0.9f), Triple(0.84f, 0.88f, 0.75f)
    )
    stars.forEachIndexed { i, (x, y, r) ->
        dot(w * x, h * y, r, Color(0xFFC7E8F4), if (i % 3 == 0) 0.72f else 0.4f)
    }
    snowflake(23f, 61f, 8f, Color(0xFF86E0EF), 0.8f)
    snowflake(w - 23f, 104f, 4.8f, Color(0xFF86E0EF), 0.72f)
    snowflake(40f, h * 0.74f, 3.3f, Color(0xFFB8E3F0), 0.56f)
    val back = Path().apply {
        moveTo(0f, p(h - 88f)); cubicTo(p(w * 0.23f), p(h - 108f), p(w * 0.43f), p(h - 76f), p(w * 0.68f), p(h - 89f)); cubicTo(p(w * 0.83f), p(h - 97f), p(w * 0.94f), p(h - 91f), p(w), p(h - 102f)); lineTo(size.width, size.height); lineTo(0f, size.height); close()
    }
    drawPath(back, Color(0xFF0E2337))
    val ridge = Path().apply {
        moveTo(0f, p(h - 89f)); cubicTo(p(w * 0.23f), p(h - 109f), p(w * 0.43f), p(h - 77f), p(w * 0.68f), p(h - 90f)); cubicTo(p(w * 0.83f), p(h - 98f), p(w * 0.94f), p(h - 92f), p(w), p(h - 103f))
    }
    drawPath(ridge, Color(0x6695CDE0), style = Stroke(p(1.1f), cap = StrokeCap.Round))
    val trees = listOf(42f to 0.78f, 72f to 0.88f, 105f to 0.72f, w - 66f to 0.64f, w - 34f to 0.77f)
    trees.forEachIndexed { i, (x, k) -> pine(x, h - 48f + i * 2f, 120f * (1f - k) + 24f, Color(0xFF04101C), 0.9f) }
    val front = Path().apply {
        moveTo(0f, p(h - 38f)); cubicTo(p(w * 0.13f), p(h - 52f), p(w * 0.25f), p(h - 34f), p(w * 0.42f), p(h - 45f)); cubicTo(p(w * 0.58f), p(h - 53f), p(w * 0.73f), p(h - 38f), p(w * 0.88f), p(h - 44f)); cubicTo(p(w * 0.94f), p(h - 46f), p(w * 0.98f), p(h - 50f), p(w), p(h - 47f)); lineTo(size.width, size.height); lineTo(0f, size.height); close()
    }
    drawPath(front, Color(0xFF18374E))
    drawPath(front, Color(0x6699C5D8), style = Stroke(p(1f)))
    val snow = Path().apply {
        moveTo(0f, p(h - 25f)); cubicTo(p(w * 0.16f), p(h - 33f), p(w * 0.27f), p(h - 22f), p(w * 0.42f), p(h - 28f)); cubicTo(p(w * 0.6f), p(h - 37f), p(w * 0.73f), p(h - 22f), p(w * 0.88f), p(h - 29f)); cubicTo(p(w * 0.95f), p(h - 32f), p(w * 0.98f), p(h - 30f), p(w), p(h - 27f)); lineTo(size.width, size.height); lineTo(0f, size.height); close()
    }
    drawPath(snow, Color(0xFFBBD7E3), 0.52f)
    dot(w * 0.14f, h - 35f, 1.2f, Color.White, 0.7f)
    dot(w * 0.78f, h - 36f, 1.4f, Color.White, 0.65f)
    dot(w * 0.35f, h - 30f, 1f, Color.White, 0.55f)
}

private fun DrawScope.drawGinger() {
    val w = size.width / density
    val h = size.height / density
    drawRect(Brush.verticalGradient(listOf(Color(0xFF2B140D), Color(0xFF1B0B08), Color(0xFF120705))))
    drawRect(Brush.horizontalGradient(listOf(Color(0xFFD58B53), Color(0xFFBA6A3C), Color(0xFF8E4529))), Offset.Zero, Size(size.width, p(67f)))
    drawRect(Brush.verticalGradient(listOf(Color(0x33FFF1D6), Color(0x00000000))), Offset.Zero, Size(size.width, p(18f)))
    // Сладкие посыпки на пряничном козырьке.
    listOf(38f to 18f, 69f to 13f, 102f to 24f, 136f to 16f, 174f to 25f, 212f to 15f, 248f to 23f, w - 66f to 20f).forEachIndexed { i, (x, y) ->
        val c = listOf(Color(0xFFFFF1D6), Color(0xFFF7C878), Color(0xFFF4A0A0), Color(0xFFD4E8AE))[i % 4]
        line(x - 2.3f, y + 1f, x + 2.3f, y - 1f, c, 1.6f, 0.72f)
    }
    val drift = Path().apply {
        moveTo(0f, p(h - 42f)); cubicTo(p(w * 0.18f), p(h - 56f), p(w * 0.32f), p(h - 46f), p(w * 0.5f), p(h - 49f)); cubicTo(p(w * 0.7f), p(h - 54f), p(w * 0.84f), p(h - 40f), p(w), p(h - 47f)); lineTo(size.width, size.height); lineTo(0f, size.height); close()
    }
    drawPath(drift, Color(0xFFE9D0C1))
    val lower = Path().apply {
        moveTo(0f, p(h - 28f)); cubicTo(p(w * 0.24f), p(h - 34f), p(w * 0.42f), p(h - 22f), p(w * 0.63f), p(h - 29f)); cubicTo(p(w * 0.81f), p(h - 34f), p(w * 0.9f), p(h - 25f), p(w), p(h - 29f)); lineTo(size.width, size.height); lineTo(0f, size.height); close()
    }
    drawPath(lower, Color(0xFFC7A99A), 0.55f)
    drawSnowman(45f, h - 38f, 0.71f, Color(0xFFD95761), Color(0xFFD95761))
    drawGingerbread(w * 0.49f, h - 37f, 0.92f)
    drawCandyCane(w - 80f, h - 37f, 0.9f)
}

private fun DrawScope.drawRetro() {
    val w = size.width / density
    val h = size.height / density
    drawRect(Brush.verticalGradient(listOf(Color(0xFF061F19), Color(0xFF0B3429), Color(0xFF0D3C2F), Color(0xFF08251E))))
    drawCircle(Brush.radialGradient(listOf(Color(0x224AE0B4), Color.Transparent), center = Offset(size.width * 0.5f, p(h * 0.34f)), radius = size.width * 0.7f), size.width * 0.7f, Offset(size.width * 0.5f, p(h * 0.34f)))
    val palette = listOf(Color(0xFFC7565E), Color(0xFFD9A441), Color(0xFF4FAE9D), Color(0xFFA9C5D2), Color(0xFFE6D4AC), Color(0xFFD98262), Color(0xFF70B9A5))
    // Справа оставляем место иконкам быстрых действий — игрушки не должны их перекрывать.
    val xs = listOf(29f, 78f, 127f, 176f, 224f, 271f)
    val lens = listOf(29f, 45f, 33f, 50f, 34f, 43f)
    val radii = listOf(9f, 12f, 11f, 13f, 10f, 12f)
    xs.forEachIndexed { i, x -> ornament(x, lens[i] + radii[i], radii[i], palette[i % palette.size], Color(0xFFF3DFC0)) }
    snowflake(w * 0.22f, h * 0.75f, 4f, Color(0xFFD2A75B), 0.35f)
    snowflake(w * 0.82f, h * 0.8f, 5f, Color(0xFFD2A75B), 0.32f)
    // Золотой растительный росчерк и приветствие внизу.
    val branch = Path().apply {
        moveTo(p(w * 0.26f), p(h - 43f)); cubicTo(p(w * 0.34f), p(h - 51f), p(w * 0.4f), p(h - 49f), p(w * 0.46f), p(h - 45f)); cubicTo(p(w * 0.53f), p(h - 50f), p(w * 0.61f), p(h - 51f), p(w * 0.69f), p(h - 43f))
    }
    drawPath(branch, Color(0x66D2A75B), style = Stroke(p(1.1f), cap = StrokeCap.Round))
    listOf(0.31f to -50f, 0.39f to -50f, 0.54f to -50f, 0.63f to -50f).forEach { (x, dy) -> dot(w * x, h + dy, 1.4f, Color(0xFFE8C57A), 0.7f) }
    val paint = NativePaint().apply {
        color = android.graphics.Color.argb(225, 226, 191, 117)
        textAlign = NativePaint.Align.CENTER
        textSize = 15.dp.toPx()
        typeface = Typeface.create(Typeface.SERIF, Typeface.ITALIC)
        isAntiAlias = true
    }
    drawContext.canvas.nativeCanvas.drawText("✦  С Новым годом!  ✦", size.width / 2f, p(h - 55f), paint)
}

private fun DrawScope.drawAurora() {
    val w = size.width / density
    val h = size.height / density
    drawRect(Brush.verticalGradient(listOf(Color(0xFF061522), Color(0xFF092536), Color(0xFF071C2A))))
    drawCircle(Brush.radialGradient(listOf(Color(0x3335C9C5), Color.Transparent), center = Offset(size.width * 0.5f, p(h * 0.24f)), radius = size.width), size.width, Offset(size.width * 0.5f, p(h * 0.24f)))
    fun ribbon(startY: Float, lift: Float, dip: Float, endLift: Float, width: Float, colors: List<Color>, alpha: Float) {
        val path = Path().apply {
            moveTo(-30.dp.toPx(), p(startY))
            cubicTo(p(w * 0.12f), p(startY - lift), p(w * 0.22f), p(startY - lift * 0.25f), p(w * 0.38f), p(startY + dip))
            cubicTo(p(w * 0.54f), p(startY + dip * 2.4f), p(w * 0.68f), p(startY - lift * 0.8f), p(w * 0.83f), p(startY - endLift))
            cubicTo(p(w * 0.9f), p(startY - endLift * 1.2f), p(w * 0.97f), p(startY - endLift * 0.8f), p(w + 30f), p(startY - endLift * 0.3f))
        }
        val brush = Brush.horizontalGradient(colors.map { it.copy(alpha = alpha) }, startX = 0f, endX = size.width)
        drawPath(path, brush, style = Stroke(p(width), cap = StrokeCap.Round))
    }
    val mint = Color(0xFF63E6D1); val sky = Color(0xFF57B8E8); val violet = Color(0xFFB394FF); val pink = Color(0xFFFF9EDB)
    ribbon(26f, 20f, 42f, 20f, 42f, listOf(mint, mint, sky, violet, violet), 0.16f)
    ribbon(30f, 18f, 38f, 23f, 24f, listOf(mint, sky, violet, pink), 0.22f)
    ribbon(28f, 16f, 34f, 24f, 9f, listOf(Color(0xFFB1FFF0), sky, violet, pink), 0.26f)
    ribbon(58f, 12f, 25f, 15f, 22f, listOf(mint, sky, violet, violet), 0.11f)
    // Звёздная пыль в авроре.
    listOf(0.1f to 0.045f, 0.22f to 0.083f, 0.33f to 0.04f, 0.48f to 0.072f, 0.64f to 0.04f, 0.8f to 0.078f, 0.9f to 0.038f, 0.77f to 0.185f, 0.14f to 0.17f).forEach { (x, y) -> dot(w * x, h * y, 1.05f, Color(0xFFD5FFF7), 0.7f) }
    val hills = Path().apply {
        moveTo(0f, p(h - 76f)); cubicTo(p(w * 0.2f), p(h - 90f), p(w * 0.36f), p(h - 77f), p(w * 0.55f), p(h - 83f)); cubicTo(p(w * 0.73f), p(h - 89f), p(w * 0.86f), p(h - 74f), p(w), p(h - 81f)); lineTo(size.width, size.height); lineTo(0f, size.height); close()
    }
    drawPath(hills, Color(0xFF0A3038))
    val hills2 = Path().apply {
        moveTo(0f, p(h - 52f)); cubicTo(p(w * 0.22f), p(h - 64f), p(w * 0.42f), p(h - 45f), p(w * 0.61f), p(h - 54f)); cubicTo(p(w * 0.78f), p(h - 62f), p(w * 0.89f), p(h - 50f), p(w), p(h - 56f)); lineTo(size.width, size.height); lineTo(0f, size.height); close()
    }
    drawPath(hills2, Color(0xFF061F27))
    listOf(32f to 0.75f, 65f to 0.82f, 101f to 0.7f, 126f to 0.78f, w - 69f to 0.73f, w - 31f to 0.8f).forEach { (x, k) ->
        pine(x, h - 35f, 78f * k, Color(0xFF04171D), 0.96f)
    }
    drawLine(Color(0x446BE8CE), Offset(p(w * 0.08f), p(h - 46f)), Offset(p(w * 0.45f), p(h - 39f)), p(1f))
}

private fun DrawScope.drawBauble() {
    val w = size.width / density
    val h = size.height / density
    drawRect(Brush.verticalGradient(listOf(Color(0xFF071F18), Color(0xFF0B3226), Color(0xFF0A2B21), Color(0xFF061611))))
    drawCircle(Brush.radialGradient(listOf(Color(0x225AC5A0), Color.Transparent), center = Offset(size.width * 0.5f, p(h * 0.38f)), radius = size.width * 0.75f), size.width * 0.75f, Offset(size.width * 0.5f, p(h * 0.38f)))
    val xs = listOf(27f, 73f, 121f, 169f, 217f, 265f)
    val lengths = listOf(27f, 40f, 32f, 46f, 29f, 39f)
    val radii = listOf(8.5f, 10.5f, 9f, 12.5f, 10f, 11f)
    val colors = listOf(Color(0xFFC75A66), Color(0xFFE4C181), Color(0xFFA7DAD4), Color(0xFFD96577), Color(0xFFE9C77E), Color(0xFF9CD7D2))
    xs.forEachIndexed { i, x -> ornament(x, lengths[i] + radii[i], radii[i], colors[i], Color(0xFFF5E9D0), Color(0xFFE8C57A)) }
    // Подарок слева и маленькие шары вдоль нижней кромки.
    val giftX = 52f; val giftBottom = h - 22f; val gw = 43f; val gh = 32f
    drawRoundRect(Color(0xFFD75D70), Offset(p(giftX - gw / 2f), p(giftBottom - gh)), Size(p(gw), p(gh)), CornerRadius(p(4f)))
    drawRoundRect(Color(0xFFE8C57A), Offset(p(giftX - gw / 2f), p(giftBottom - gh)), Size(p(gw), p(gh)), CornerRadius(p(4f)), style = Stroke(p(2.2f)))
    drawRect(Color(0xFFF3D38C), Offset(p(giftX - 5f), p(giftBottom - gh)), Size(p(10f), p(gh)))
    drawRect(Color(0xFFF3D38C), Offset(p(giftX - gw / 2f), p(giftBottom - gh * 0.55f)), Size(p(gw), p(5f)))
    val bow = Path().apply { moveTo(p(giftX), p(giftBottom - gh)); cubicTo(p(giftX - 19f), p(giftBottom - gh - 21f), p(giftX - 20f), p(giftBottom - gh + 2f), p(giftX), p(giftBottom - gh)); cubicTo(p(giftX + 20f), p(giftBottom - gh - 21f), p(giftX + 19f), p(giftBottom - gh + 2f), p(giftX), p(giftBottom - gh)) }
    drawPath(bow, Color(0xFFF3D38C), style = Stroke(p(3f), cap = StrokeCap.Round, join = StrokeJoin.Round))
    dot(w * 0.32f, h - 24f, 7.5f, Color(0xFF67C7C1)); dot(w * 0.42f, h - 23f, 8f, Color(0xFFE8C57A)); dot(w * 0.52f, h - 24f, 6.5f, Color(0xFFD75D70)); dot(w * 0.73f, h - 24f, 5f, Color(0xFF9AD7D1)); dot(w * 0.81f, h - 24f, 4.2f, Color(0xFFE8E4D6))
    listOf(0.32f,0.42f,0.52f,0.73f,0.81f).forEach { dot(w * it.toFloat() - 1.5f, h - 27f, 1.3f, Color.White, 0.55f) }
    snowflake(w * 0.17f, h * 0.69f, 4f, Color(0xFF8EE0C5), 0.4f)
    snowflake(w * 0.86f, h * 0.75f, 4.5f, Color(0xFFE8C57A), 0.3f)
}

private fun DrawScope.drawMorning() {
    val w = size.width / density
    val h = size.height / density
    drawRect(Brush.verticalGradient(listOf(Color(0xFFF0F9FD), Color(0xFFDFF0F9), Color(0xFFC4E2F0), Color(0xFFE3F2F8))))
    drawCircle(Brush.radialGradient(listOf(Color(0x44FFF2CC), Color.Transparent), center = Offset(size.width * 0.72f, p(h * 0.30f)), radius = size.width * 0.62f), size.width * 0.62f, Offset(size.width * 0.72f, p(h * 0.30f)))
    // Шапка Деда Мороза: бордовый вельвет и меховая опушка у верхней кромки.
    drawRect(Brush.horizontalGradient(listOf(Color(0xFFAD2D43), Color(0xFFD24A60), Color(0xFFB8364D))), Offset.Zero, Size(size.width, p(25f)))
    drawRect(Brush.verticalGradient(listOf(Color(0x33FFFFFF), Color(0x00000000))), Offset.Zero, Size(size.width, p(9f)))
    var x = -4f
    while (x < w + 17f) {
        dot(x, 22.5f, 5.2f, Color(0xFFFFFAF0), 0.98f)
        dot(x - 1.3f, 21f, 2.2f, Color.White, 0.85f)
        x += 11f
    }
    dot(w - 24f, 22f, 8.2f, Color(0xFFFFFBF2), 1f)
    dot(w - 26.3f, 19.5f, 2.7f, Color.White, 0.9f)
    // Бумажные снежинки и морозные искры.
    listOf(0.08f to 0.115f, 0.19f to 0.062f, 0.42f to 0.092f, 0.62f to 0.27f, 0.88f to 0.39f, 0.09f to 0.54f, 0.91f to 0.58f, 0.16f to 0.79f, 0.79f to 0.69f, 0.57f to 0.81f).forEachIndexed { i, (a, b) ->
        if (i % 3 == 0) snowflake(w * a, h * b, 3.7f, Color(0xFF6EAFCB), 0.52f) else dot(w * a, h * b, if (i % 2 == 0) 1.4f else 1f, Color(0xFF74B6D1), 0.46f)
    }
    val driftBack = Path().apply {
        moveTo(0f, p(h - 72f)); cubicTo(p(w * 0.2f), p(h - 92f), p(w * 0.36f), p(h - 64f), p(w * 0.55f), p(h - 74f)); cubicTo(p(w * 0.74f), p(h - 86f), p(w * 0.87f), p(h - 69f), p(w), p(h - 80f)); lineTo(size.width, size.height); lineTo(0f, size.height); close()
    }
    drawPath(driftBack, Color(0xFFD6EAF3))
    drawDrawSnowBank(h, w)
}

private fun DrawScope.drawDrawSnowBank(h: Float, w: Float) {
    val drift = Path().apply {
        moveTo(0f, p(h - 46f)); cubicTo(p(w * 0.15f), p(h - 64f), p(w * 0.33f), p(h - 37f), p(w * 0.53f), p(h - 48f)); cubicTo(p(w * 0.7f), p(h - 58f), p(w * 0.87f), p(h - 39f), p(w), p(h - 47f)); lineTo(size.width, size.height); lineTo(0f, size.height); close()
    }
    drawPath(drift, Color(0xFFF3F9FB))
    val front = Path().apply {
        moveTo(0f, p(h - 27f)); cubicTo(p(w * 0.22f), p(h - 34f), p(w * 0.39f), p(h - 21f), p(w * 0.58f), p(h - 29f)); cubicTo(p(w * 0.75f), p(h - 36f), p(w * 0.88f), p(h - 25f), p(w), p(h - 29f)); lineTo(size.width, size.height); lineTo(0f, size.height); close()
    }
    drawPath(front, Color(0xFFFFFFFF))
    drawSnowman(54f, h - 32f, 0.7f, Color(0xFFD75B66), Color(0xFFD75B66))
    // Маленькая ёлка в снегу.
    val tx = w * 0.62f; val baseY = h - 34f
    poly(listOf(tx to baseY - 56f, tx + 19f to baseY - 31f, tx - 19f to baseY - 31f), Color(0xFF1E9A93))
    poly(listOf(tx to baseY - 43f, tx + 24f to baseY - 16f, tx - 24f to baseY - 16f), Color(0xFF157B7B))
    poly(listOf(tx to baseY - 29f, tx + 29f to baseY, tx - 29f to baseY), Color(0xFF0F6669))
    drawRect(Color(0xFF8A633F), Offset(p(tx - 2.5f), p(baseY - 1f)), Size(p(5f), p(9f)))
    dot(tx, baseY - 58f, 3.2f, Color(0xFFE2B44D)); dot(tx - 10f, baseY - 25f, 1.8f, Color(0xFFD75B66)); dot(tx + 9f, baseY - 18f, 1.7f, Color(0xFFE2B44D)); dot(tx + 3f, baseY - 8f, 1.5f, Color(0xFFD75B66))
    // Сугробы и искры на снегу.
    line(w * 0.09f, h - 18f, w * 0.22f, h - 21f, Color(0xFFB6D6E6), 1f, 0.75f)
    line(w * 0.74f, h - 19f, w * 0.91f, h - 24f, Color(0xFFB6D6E6), 1f, 0.75f)
}

private fun DrawScope.drawSnowman(cx: Float, bottom: Float, scale: Float, hatColor: Color, scarfColor: Color) {
    fun x(v: Float) = cx + (v - 30f) * scale
    fun y(v: Float) = bottom + (v - 125f) * scale
    drawOval(Color(0x55031018), Offset(p(x(8f)), p(y(121f))), Size(p(44f * scale), p(6f * scale)))
    line(x(15f), y(77f), x(4f), y(68f), Color(0xFF70462A), 2.1f * scale)
    line(x(4f), y(68f), x(1.5f), y(63f), Color(0xFF70462A), 1.7f * scale)
    line(x(45f), y(77f), x(56f), y(66f), Color(0xFF70462A), 2.1f * scale)
    line(x(56f), y(66f), x(58.5f), y(61f), Color(0xFF70462A), 1.7f * scale)
    dot(x(30f), y(99f), 24f * scale, Color(0xFFE5F2F3)); dot(x(30f), y(99f), 23.1f * scale, Color(0xFFF7FCFC))
    dot(x(23f), y(91f), 9f * scale, Color.White, 0.5f)
    dot(x(30f), y(72f), 18f * scale, Color(0xFFE5F2F3)); dot(x(30f), y(72f), 17.2f * scale, Color(0xFFF7FCFC))
    dot(x(24f), y(66f), 6.5f * scale, Color.White, 0.5f)
    line(x(13f), y(59f), x(47f), y(58f), scarfColor, 6.3f * scale)
    line(x(15f), y(57.5f), x(45f), y(56.8f), Color(0xFFFFD166), 1.1f * scale, 0.8f)
    line(x(41f), y(61f), x(43f), y(79f), scarfColor.copy(alpha = 0.95f), 5f * scale)
    dot(x(30f), y(67f), 1.8f * scale, Color(0xFF25454C)); dot(x(30f), y(77f), 2f * scale, Color(0xFF25454C)); dot(x(30f), y(88f), 2.1f * scale, Color(0xFF25454C))
    dot(x(30f), y(41f), 15f * scale, Color(0xFFE7F4F5)); dot(x(30f), y(41f), 14.2f * scale, Color(0xFFFAFEFE))
    dot(x(24f), y(35f), 5f * scale, Color.White, 0.55f)
    dot(x(24.3f), y(39f), 1.5f * scale, Color(0xFF173239)); dot(x(35.5f), y(39f), 1.5f * scale, Color(0xFF173239))
    poly(listOf(x(30f) to y(42.5f), x(43f) to y(45.8f), x(30f) to y(48f)), Color(0xFFFFA14B))
    line(x(23f), y(49f), x(37f), y(49f), Color(0xFF548591), 0.9f * scale, 0.75f)
    val hat = Path().apply {
        moveTo(p(x(15f)), p(y(29f))); quadraticBezierTo(p(x(15f)), p(y(13f)), p(x(29f)), p(y(11f))); quadraticBezierTo(p(x(39f)), p(y(11f)), p(x(43f)), p(y(19f))); quadraticBezierTo(p(x(45.5f)), p(y(25.5f)), p(x(45f)), p(y(30f))); close()
    }
    drawPath(hat, hatColor)
    drawRoundRect(Color(0xFFFFF7EA), Offset(p(x(13f)), p(y(27f))), Size(p(34f * scale), p(8f * scale)), CornerRadius(p(4f * scale)))
    dot(x(43f), y(15.5f), 4.5f * scale, Color(0xFFFFF7EA))
}

private fun DrawScope.drawGingerbread(cx: Float, bottom: Float, scale: Float) {
    fun dx(v: Float) = cx + v * scale
    fun dy(v: Float) = bottom + v * scale
    val dough = Color(0xFFC47A44); val dark = Color(0xFF9A5630); val icing = Color(0xFFFFF3DA); val red = Color(0xFFD85B63); val green = Color(0xFF7FC286)
    drawOval(Color(0x44000000), Offset(p(dx(-24f)), p(bottom - 3f * scale)), Size(p(48f * scale), p(6f * scale)))
    // Руки и ноги печенья.
    line(dx(-7f), dy(-45f), dx(-24f), dy(-35f), dark, 8.5f * scale); line(dx(-24f), dy(-35f), dx(-30f), dy(-28f), dark, 8.5f * scale)
    line(dx(7f), dy(-45f), dx(24f), dy(-35f), dark, 8.5f * scale); line(dx(24f), dy(-35f), dx(30f), dy(-28f), dark, 8.5f * scale)
    line(dx(-7f), dy(-26f), dx(-15f), dy(-8f), dark, 9f * scale); line(dx(7f), dy(-26f), dx(15f), dy(-8f), dark, 9f * scale)
    line(dx(-7f), dy(-45f), dx(-24f), dy(-35f), dough, 7f * scale); line(dx(-24f), dy(-35f), dx(-30f), dy(-28f), dough, 7f * scale)
    line(dx(7f), dy(-45f), dx(24f), dy(-35f), dough, 7f * scale); line(dx(24f), dy(-35f), dx(30f), dy(-28f), dough, 7f * scale)
    line(dx(-7f), dy(-26f), dx(-15f), dy(-8f), dough, 7.5f * scale); line(dx(7f), dy(-26f), dx(15f), dy(-8f), dough, 7.5f * scale)
    drawOval(dough, Offset(p(dx(-13f)), p(dy(-52f))), Size(p(26f * scale), p(34f * scale)))
    drawOval(dark, Offset(p(dx(-13f)), p(dy(-52f))), Size(p(26f * scale), p(34f * scale)), style = Stroke(p(1.1f * scale)))
    drawCircle(dough, p(10f * scale), Offset(p(dx(0f)), p(dy(-59f))))
    drawCircle(dark, p(10f * scale), Offset(p(dx(0f)), p(dy(-59f))), style = Stroke(p(1.1f * scale)))
    line(dx(-17f), dy(-44f), dx(-10f), dy(-47f), icing, 1.15f * scale, 0.9f)
    line(dx(10f), dy(-47f), dx(17f), dy(-44f), icing, 1.15f * scale, 0.9f)
    line(dx(-24f), dy(-9f), dx(-29f), dy(-6f), icing, 1.15f * scale, 0.9f)
    line(dx(24f), dy(-9f), dx(29f), dy(-6f), icing, 1.15f * scale, 0.9f)
    line(dx(-10f), dy(-24f), dx(-17f), dy(-11f), icing, 1f * scale, 0.65f)
    line(dx(10f), dy(-24f), dx(17f), dy(-11f), icing, 1f * scale, 0.65f)
    dot(dx(-3.5f), dy(-61f), 1.35f * scale, Color(0xFF432015)); dot(dx(3.5f), dy(-61f), 1.35f * scale, Color(0xFF432015))
    line(dx(-3f), dy(-55.5f), dx(3f), dy(-55.5f), Color(0xFF7B3425), 0.8f * scale)
    dot(dx(0f), dy(-43f), 2f * scale, red); dot(dx(0f), dy(-35f), 2.1f * scale, green); dot(dx(0f), dy(-27f), 2.2f * scale, red)
}

private fun DrawScope.drawCandyCane(cx: Float, bottom: Float, scale: Float) {
    val path = Path().apply {
        moveTo(p(cx), p(bottom)); lineTo(p(cx), p(bottom - 24f * scale)); cubicTo(p(cx), p(bottom - 39f * scale), p(cx + 17f * scale), p(bottom - 39f * scale), p(cx + 17f * scale), p(bottom - 24f * scale)); lineTo(p(cx + 17f * scale), p(bottom - 20f * scale))
    }
    drawPath(path, Color(0x44000000), style = Stroke(p(10f * scale), cap = StrokeCap.Round))
    drawPath(path, Color(0xFFF9F1E5), style = Stroke(p(7.4f * scale), cap = StrokeCap.Round))
    drawPath(path, Color(0xFFD7535D), style = Stroke(p(7.4f * scale), cap = StrokeCap.Round, pathEffect = PathEffect.dashPathEffect(floatArrayOf(p(4.3f * scale), p(4.8f * scale)))))
    dot(cx + 1.6f * scale, bottom - 14f * scale, 0.8f * scale, Color.White, 0.5f)
}
