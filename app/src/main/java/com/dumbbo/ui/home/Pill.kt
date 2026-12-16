package com.dumbbo.ui.home

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.dumbbo.ui.theme.LocalPalette
import com.dumbbo.ui.theme.Tokens
import com.dumbbo.ui.theme.Type

private val PILL_VISUAL = 32.dp

/**
 * Thin outlined two-segment pill, e.g. `SIMPLE / NORMAL`; the active side is filled with ink.
 * The drawn pill is 32dp high; each side's tap area is 48dp high.
 */
@Composable
fun TwoWayPill(
    left: String,
    right: String,
    leftActive: Boolean,
    onLeft: () -> Unit,
    onRight: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val p = LocalPalette.current
    Row(
        modifier.drawBehind {
            val h = PILL_VISUAL.toPx()
            val line = Tokens.Hairline.toPx()
            val top = (size.height - h) / 2
            drawRoundRect(
                p.ink, Offset(line / 2, top + line / 2), Size(size.width - line, h - line),
                CornerRadius(h / 2), style = Stroke(line),
            )
        },
    ) {
        PillSide(left, active = leftActive, onClick = onLeft)
        PillSide(right, active = !leftActive, onClick = onRight)
    }
}

@Composable
private fun PillSide(text: String, active: Boolean, onClick: () -> Unit) {
    val p = LocalPalette.current
    Box(
        Modifier
            .heightIn(min = 48.dp)
            .widthIn(min = 76.dp)
            .clickable(enabled = !active, role = Role.Button, onClick = onClick)
            .drawBehind {
                if (active) {
                    val h = PILL_VISUAL.toPx()
                    drawRoundRect(p.ink, Offset(0f, (size.height - h) / 2), Size(size.width, h), CornerRadius(h / 2))
                }
            }
            .padding(horizontal = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, style = Type.label, color = if (active) p.background else p.ink, maxLines = 1)
    }
}
