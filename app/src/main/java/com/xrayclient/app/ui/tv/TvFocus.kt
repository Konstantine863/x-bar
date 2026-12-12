package com.xrayclient.app.ui.tv

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** Отступ от края экрана ТВ (overscan): часть матриц обрезает 2-5% картинки. */
val TvOverscan: Dp = 24.dp

/**
 * Видимая рамка и лёгкое увеличение при фокусе с пульта.
 * На смартфоне (LocalTvMode = false) не добавляет ничего.
 */
fun Modifier.tvFocus(
    enabled: Boolean? = null,
    shape: Shape = RoundedCornerShape(12.dp),
    scale: Float = 1.03f
): Modifier = composed {
    if (!(enabled ?: LocalTvMode.current)) return@composed this
    var focused by remember { mutableStateOf(false) }
    val currentScale by animateFloatAsState(if (focused) scale else 1f, label = "tvFocusScale")
    this
        .graphicsLayer {
            scaleX = currentScale
            scaleY = currentScale
        }
        .onFocusChanged { focused = it.isFocused }
        .then(
            if (focused) {
                Modifier.border(2.dp, MaterialTheme.colorScheme.primary, shape)
            } else {
                Modifier
            }
        )
}

/** Группа фокуса: стрелки влево/вправо ходят внутри строки, а не прыгают по всему экрану. */
fun Modifier.tvFocusGroup(enabled: Boolean? = null): Modifier = composed {
    if (enabled ?: LocalTvMode.current) focusGroup() else this
}

/** Паддинги контента с учётом overscan на ТВ; на смартфоне base без изменений. */
@Composable
fun tvContentPadding(base: PaddingValues): PaddingValues {
    if (!LocalTvMode.current) return base
    val direction = LocalLayoutDirection.current
    return PaddingValues(
        start = base.calculateStartPadding(direction) + TvOverscan,
        top = base.calculateTopPadding() + TvOverscan,
        end = base.calculateEndPadding(direction) + TvOverscan,
        bottom = base.calculateBottomPadding() + TvOverscan
    )
}
