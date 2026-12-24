package com.xrayclient.app.ui.components

import androidx.compose.ui.graphics.Color
import com.xrayclient.app.ui.theme.BackgroundAnimationKind
import org.junit.Assert.assertEquals
import org.junit.Test

class BackgroundAnimationsPaletteTest {
    @Test fun chosenColorReplacesOnlyPrimaryAndAutoKeepsBuiltInPalette() {
        val pink = 0xFFF472B6.toInt()
        for (kind in BackgroundAnimationKind.entries) {
            val builtIn = animationPalette(kind, null)
            val tinted = animationPalette(kind, pink)
            assertEquals("primary for $kind", Color(pink), tinted.primary)
            assertEquals("secondary for $kind", builtIn.secondary, tinted.secondary)
            assertEquals("accent for $kind", builtIn.accent, tinted.accent)
            assertEquals("auto for $kind", builtIn, animationPalette(kind, null))
        }
    }

    @Test fun overrideColorAlwaysOpaque() {
        val transparentRed = 0x00FF0000
        assertEquals(Color(0xFFFF0000.toInt()), animationPalette(BackgroundAnimationKind.STARS, transparentRed).primary)
    }
}
