package com.dumbbo.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.dumbbo.R

/**
 * JetBrains Mono (SIL OFL 1.1, licence in assets/licenses/JetBrainsMono-OFL.txt), bundled because
 * OEM skins such as OxygenOS/ColorOS remap the system "monospace" alias to a proportional font.
 */
val MonoFont: FontFamily = FontFamily(
    Font(R.font.jetbrains_mono_regular, FontWeight.Normal),
    Font(R.font.jetbrains_mono_medium, FontWeight.Medium),
)

private fun mono(size: Int) = TextStyle(fontFamily = MonoFont, fontSize = size.sp)

val DumbBoTypography = Typography(
    displayLarge = mono(57), displayMedium = mono(45), displaySmall = mono(36),
    headlineLarge = mono(32), headlineMedium = mono(28), headlineSmall = mono(24),
    titleLarge = mono(22), titleMedium = mono(16), titleSmall = mono(14),
    bodyLarge = mono(16), bodyMedium = mono(14), bodySmall = mono(12),
    labelLarge = mono(14), labelMedium = mono(12), labelSmall = mono(11),
)
