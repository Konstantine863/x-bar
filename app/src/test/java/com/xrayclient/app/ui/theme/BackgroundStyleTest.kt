package com.xrayclient.app.ui.theme

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BackgroundStyleTest {
    @Test fun legacyModesSelectThemeGradientsAndUnknownFallsBackToStars() {
        assertTrue(backgroundStyleOf("default", "", 0.45f, false) === BackgroundStyle.Default)
        assertTrue(backgroundStyleOf("accent", "", 0.45f, false) === BackgroundStyle.Accent)
        assertTrue(backgroundStyleOf("black", "", 0.45f, false) === BackgroundStyle.Default)
        assertTrue(backgroundStyleOf("animation:snow", "", 0.45f, false) === BackgroundStyle.Default)
        assertTrue(backgroundStyleOf("", "", 0.45f, false) === BackgroundStyle.Default)
    }

    @Test fun customBackdropRequiresChosenImageAndKeepsItsTransform() {
        assertTrue(backgroundStyleOf("custom", "", 0.45f, false) === BackgroundStyle.Default)
        val style = backgroundStyleOf("custom", "content://photo/42", 0.45f, true, 0.5f, 2f, 0.3f, -0.4f, 45f) as BackgroundStyle.Custom
        assertEquals("content://photo/42", style.uri)
        assertEquals(0.45f, style.dim)
        assertTrue(style.blur)
        assertEquals(0.5f, style.opacity)
        assertEquals(2f, style.scale)
        assertEquals(0.3f, style.offsetX)
        assertEquals(-0.4f, style.offsetY)
        assertEquals(45f, style.rotation)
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
