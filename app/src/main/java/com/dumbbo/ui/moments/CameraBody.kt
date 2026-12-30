package com.dumbbo.ui.moments

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dumbbo.ui.theme.LocalPalette
import com.dumbbo.ui.theme.MonoFont

@Composable
private fun CappedText(text: String, size: Int = 14, bold: Boolean = true) {
    val density = LocalDensity.current
    CompositionLocalProvider(LocalDensity provides Density(density.density, minOf(density.fontScale, 1.3f))) {
        Text(
            text, fontFamily = MonoFont, fontSize = size.sp, fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal,
            color = LocalPalette.current.ink, textAlign = TextAlign.Center, maxLines = 1, softWrap = false,
        )
    }
}

/** Big round shutter: outer circle plus an inner ring; dashed when disabled. */
@Composable
internal fun ShutterButton(label: String, description: String, enabled: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier, diameter: androidx.compose.ui.unit.Dp = 72.dp) {
    val ink = LocalPalette.current.ink
    val dash = with(LocalDensity.current) { remember(density) { PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 4.dp.toPx())) } }
    Box(
        modifier.size(diameter)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .clearAndSetSemantics {
                contentDescription = description
                role = Role.Button
                if (enabled) onClick { onClick(); true } else disabled()
            }
            .drawBehind {
                val sw = 1.dp.toPx()
                val style = if (enabled) Stroke(sw) else Stroke(sw, pathEffect = dash)
                val c = Offset(size.width / 2f, size.height / 2f)
                drawCircle(ink, size.width / 2f - sw, c, style = style)
                drawCircle(ink, size.width / 2f - 6.dp.toPx(), c, style = style)
            },
        contentAlignment = Alignment.Center,
    ) { CappedText(label, 12) }
}
