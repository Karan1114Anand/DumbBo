package com.dumbbo.ui.theme

import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Test

class PaletteTest {
    @Test
    fun paper_isCreamOnBlack() {
        assertEquals(Palette(Color(0xFFDFCFA6), Color(0xFF2A2016)), paletteFor(AppTheme.PAPER))
    }

    @Test
    fun amoled_isPureBlackAndWhite() {
        assertEquals(Palette(Color.Black, Color.White), paletteFor(AppTheme.AMOLED))
    }

    @Test
    fun unloadedTheme_usesPaperBackground() {
        assertEquals(Color(0xFFDFCFA6), backgroundFor(null))
    }

    @Test
    fun amoled_usesBlack() {
        assertEquals(Color.Black, backgroundFor(AppTheme.AMOLED))
    }
}
