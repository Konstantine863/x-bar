package com.xrayclient.app.ui.theme

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class BackgroundStyleTest {
    @Test fun legacyModesSelectThemeGradientsOrSolidColors() {
        assertSame(BackgroundStyle.Default, backgroundStyleOf("default", "", 0.45f, false))
        assertSame(BackgroundStyle.Accent, backgroundStyleOf("accent", "", 0.45f, false))
        assertSame(BackgroundStyle.Black, backgroundStyleOf("black", "", 0.45f, false))
        assertSame(BackgroundStyle.White, backgroundStyleOf("white", "", 0.45f, false))
        assertSame(BackgroundStyle.Default, backgroundStyleOf("", "", 0.45f, false))
        assertSame(BackgroundStyle.Default, backgroundStyleOf("animation:unknown", "", 0.45f, false))
    }

    @Test fun everyAnimationModeRoundTripsAndHasItsOwnTitle() {
        assertEquals(17, BackgroundAnimationKind.entries.size)
        assertEquals(17, BackgroundAnimationKind.entries.map { it.titleRes }.toSet().size)
        assertEquals(17, BackgroundAnimationKind.entries.map { it.storedValue }.toSet().size)
        for (kind in BackgroundAnimationKind.entries) {
            val style = backgroundStyleOf(kind.mode, "", 0.45f, false, animationEnabled = false, animationSpeed = 2.25f) as BackgroundStyle.Animated
            assertEquals(kind, style.kind); assertFalse(style.enabled); assertEquals(2.25f, style.speed)
            assertEquals(kind, BackgroundAnimationKind.fromMode(kind.mode))
        }
    }

    @Test fun animationDefaultsAndSpeedLimits() {
        val defaults = backgroundStyleOf("animation:aurora", "", 0.45f, false) as BackgroundStyle.Animated
        assertEquals(BackgroundAnimationKind.AURORA, defaults.kind); assertTrue(defaults.enabled); assertEquals(1f, defaults.speed)
        assertEquals(MIN_ANIMATION_SPEED, (backgroundStyleOf("animation:snow", "", 0.45f, false, animationSpeed = 0f) as BackgroundStyle.Animated).speed)
        assertEquals(MAX_ANIMATION_SPEED, (backgroundStyleOf("animation:snow", "", 0.45f, false, animationSpeed = 99f) as BackgroundStyle.Animated).speed)
    }

    @Test fun singleAnimationColorIsOptionalAndOpaque() {
        val auto = backgroundStyleOf("animation:nebula", "", 0.45f, false) as BackgroundStyle.Animated
        assertNull(auto.colorArgb)
        val chosen = backgroundStyleOf(
            "animation:nebula", "", 0.45f, false,
            animationEnabled = false, animationSpeed = 2.25f, animationColorArgb = 0x80F472B6.toInt()
        ) as BackgroundStyle.Animated
        assertEquals(0xFFF472B6.toInt(), chosen.colorArgb)
        assertEquals(BackgroundAnimationKind.NEBULA, chosen.kind)
        assertFalse(chosen.enabled)
        assertEquals(2.25f, chosen.speed)
    }

    @Test fun customBackdropRequiresChosenImageAndKeepsItsTransform() {
        assertSame(BackgroundStyle.Default, backgroundStyleOf("custom", "", 0.45f, false))
        val style = backgroundStyleOf("custom", "content://photo/42", 0.45f, true, 0.5f, 2f, 0.3f, -0.4f, 45f) as BackgroundStyle.Custom
        assertEquals("content://photo/42", style.uri); assertEquals(0.45f, style.dim); assertTrue(style.blur)
        assertEquals(0.5f, style.opacity); assertEquals(2f, style.scale); assertEquals(0.3f, style.offsetX)
        assertEquals(-0.4f, style.offsetY); assertEquals(45f, style.rotation)
    }

    @Test fun customImageRangesAreClamped() {
        val low = backgroundStyleOf("custom", "content://photo/1", -1f, false, -2f, 0f, -3f, -4f, -500f) as BackgroundStyle.Custom
        assertEquals(0f, low.dim); assertEquals(0f, low.opacity); assertEquals(1f, low.scale)
        assertEquals(-1f, low.offsetX); assertEquals(-1f, low.offsetY); assertEquals(-180f, low.rotation)
        val high = backgroundStyleOf("custom", "content://photo/1", 4f, false, 5f, 9f, 3f, 4f, 500f) as BackgroundStyle.Custom
        assertEquals(1f, high.dim); assertEquals(1f, high.opacity); assertEquals(3f, high.scale)
        assertEquals(1f, high.offsetX); assertEquals(1f, high.offsetY); assertEquals(180f, high.rotation)
    }
}
