package com.dumbbo.ui.theme

import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Test

class PaletteTest {
    @Test
    fun light_isNearBlackOnWhite() {
        assertEquals(Palette(Color.White, Color(0xFF111111)), paletteFor(AppTheme.PAPER))
    }

    @Test
    fun amoled_isPureBlackAndWhite() {
        assertEquals(Palette(Color.Black, Color.White), paletteFor(AppTheme.AMOLED))
    }

    @Test
    fun unloadedTheme_usesPaperBackground() {
        assertEquals(Color.White, backgroundFor(null))
    }

    @Test
    fun amoled_usesBlack() {
        assertEquals(Color.Black, backgroundFor(AppTheme.AMOLED))
    }

    @Test
    fun settingsLabels_areLightAndDark() {
        assertEquals(listOf("LIGHT", "DARK"), AppTheme.entries.map { it.label })
    }
}
