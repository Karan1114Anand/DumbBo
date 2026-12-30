package com.dumbbo.ui.theme

import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.IndicationNodeFactory
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.ColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.node.DelegatableNode
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.Modifier

/** The names are persisted; [label] is what Settings shows. */
enum class AppTheme(val label: String) { PAPER("LIGHT"), AMOLED("DARK") }

data class Palette(val background: Color, val ink: Color)

fun paletteFor(theme: AppTheme): Palette = when (theme) {
    AppTheme.PAPER -> Palette(Color.White, Color(0xFF111111))
    AppTheme.AMOLED -> Palette(Color.Black, Color.White)
}

/** Background for a theme that may not be loaded yet: light until known, so light users never see black. */
fun backgroundFor(theme: AppTheme?): Color = paletteFor(theme ?: AppTheme.PAPER).background

val LocalPalette = staticCompositionLocalOf { paletteFor(AppTheme.PAPER) }

/** Indication that draws nothing: no ripples, no pressed overlays. */
private object NoIndication : IndicationNodeFactory {
    private class Node : Modifier.Node(), DrawModifierNode {
        override fun ContentDrawScope.draw() = drawContent()
    }

    override fun create(interactionSource: InteractionSource): DelegatableNode = Node()

    override fun hashCode(): Int = -1

    override fun equals(other: Any?) = other === this
}

private fun Palette.toColorScheme(): ColorScheme = darkColorScheme(
    primary = ink,
    onPrimary = background,
    secondary = ink,
    onSecondary = background,
    tertiary = ink,
    onTertiary = background,
    background = background,
    onBackground = ink,
    surface = background,
    onSurface = ink,
    surfaceVariant = background,
    onSurfaceVariant = ink,
    surfaceTint = background,
    outline = ink,
    outlineVariant = ink,
    error = ink,
    onError = background,
    primaryContainer = background,
    onPrimaryContainer = ink,
    secondaryContainer = background,
    onSecondaryContainer = ink,
    tertiaryContainer = background,
    onTertiaryContainer = ink,
    errorContainer = background,
    onErrorContainer = ink,
    inverseSurface = ink,
    inverseOnSurface = background,
    inversePrimary = background,
    scrim = ink,
    surfaceBright = background,
    surfaceDim = background,
    surfaceContainer = background,
    surfaceContainerHigh = background,
    surfaceContainerHighest = background,
    surfaceContainerLow = background,
    surfaceContainerLowest = background,
)

@Composable
fun DumbBoTheme(theme: AppTheme, content: @Composable () -> Unit) {
    val palette = paletteFor(theme)
    CompositionLocalProvider(LocalPalette provides palette) {
        MaterialTheme(
            colorScheme = palette.toColorScheme(),
            typography = DumbBoTypography,
        ) {
            // MaterialTheme installs its own ripple as LocalIndication, so the
            // override must be provided inside it.
            CompositionLocalProvider(LocalIndication provides NoIndication, content = content)
        }
    }
}
