package com.dumbbo.ui.theme

import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontListFontFamily
import androidx.compose.ui.text.font.ResourceFont
import com.dumbbo.R
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TypeTest {
    @Test fun monoFont_isBundledJetBrainsMono_notTheSystemAlias() {
        assertNotEquals(FontFamily.Monospace, MonoFont)
        val fonts = (MonoFont as FontListFontFamily).fonts.filterIsInstance<ResourceFont>().map { it.resId }
        assertTrue(R.font.jetbrains_mono_regular in fonts)
    }

    @Test fun everyTypographyStyle_usesMonoFont() {
        val t = DumbBoTypography
        listOf(
            t.displayLarge, t.displayMedium, t.displaySmall, t.headlineLarge, t.headlineMedium, t.headlineSmall,
            t.titleLarge, t.titleMedium, t.titleSmall, t.bodyLarge, t.bodyMedium, t.bodySmall,
            t.labelLarge, t.labelMedium, t.labelSmall,
        ).forEach { assertTrue(it.fontFamily == MonoFont) }
    }
}
