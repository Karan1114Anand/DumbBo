package com.dumbbo.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.dumbbo.ui.theme.LocalPalette

/** Thin outlined two-segment pill, e.g. `SIMPLE / NORMAL`; the active side is filled with ink. */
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
    val shape = RoundedCornerShape(50)
    Row(modifier.clip(shape).border(1.dp, p.ink, shape)) {
        PillSide(left, active = leftActive, onClick = onLeft)
        PillSide(right, active = !leftActive, onClick = onRight)
    }
}

@Composable
private fun PillSide(text: String, active: Boolean, onClick: () -> Unit) {
    val p = LocalPalette.current
    Box(
        Modifier
            .clip(RoundedCornerShape(50))
            .background(if (active) p.ink else p.background)
            .clickable(enabled = !active, role = Role.Button, onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 4.dp),
    ) {
        Text(text, style = MaterialTheme.typography.labelMedium, color = if (active) p.background else p.ink)
    }
}
