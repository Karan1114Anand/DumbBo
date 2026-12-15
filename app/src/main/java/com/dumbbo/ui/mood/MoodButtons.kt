package com.dumbbo.ui.mood

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.dumbbo.ui.theme.LocalPalette

/** Outlined (dashed when disabled) pill button, at least 48dp tall; [filled] draws it solid ink. */
@Composable
internal fun OutlinePill(
    label: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    filled: Boolean = false,
    onClick: () -> Unit,
) {
    val p = LocalPalette.current
    val shape = RoundedCornerShape(50)
    val solid = filled && enabled
    Box(
        modifier.heightIn(min = 48.dp).widthIn(min = 64.dp)
            .clip(shape)
            .then(if (enabled) Modifier.border(1.dp, p.ink, shape) else Modifier.dashed(p.ink))
            .background(if (solid) p.ink else Color.Transparent)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 16.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label,
            style = MaterialTheme.typography.labelLarge,
            color = when {
                solid -> p.background
                enabled -> p.ink
                else -> p.ink.copy(alpha = 0.4f)
            },
        )
    }
}

/** Multi-select word pill, at least 48dp tall; filled with ink when selected. */
@Composable
internal fun TogglePill(label: String, selected: Boolean, modifier: Modifier = Modifier, onToggle: () -> Unit) {
    val p = LocalPalette.current
    val shape = RoundedCornerShape(50)
    Box(
        modifier.heightIn(min = 48.dp).widthIn(min = 48.dp)
            .clip(shape)
            .border(1.dp, p.ink, shape)
            .background(if (selected) p.ink else Color.Transparent)
            .toggleable(value = selected, role = Role.Checkbox, onValueChange = { onToggle() })
            .padding(horizontal = 16.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, style = MaterialTheme.typography.labelLarge, color = if (selected) p.background else p.ink)
    }
}

private fun Modifier.dashed(ink: Color): Modifier = drawBehind {
    val w = 1.dp.toPx()
    drawRoundRect(
        color = ink,
        topLeft = Offset(w / 2, w / 2),
        size = androidx.compose.ui.geometry.Size(size.width - w, size.height - w),
        cornerRadius = androidx.compose.ui.geometry.CornerRadius(size.height / 2),
        style = Stroke(w, pathEffect = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 4.dp.toPx()))),
    )
}
