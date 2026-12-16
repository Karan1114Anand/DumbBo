package com.dumbbo.ui.home

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.PointMode
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.unit.dp
import com.dumbbo.ui.theme.LocalPalette
import com.dumbbo.ui.theme.Tokens
import com.dumbbo.ui.theme.Type

/** Dotted hairline across the available width. */
@Composable
internal fun DottedRule(modifier: Modifier = Modifier, weightless: Boolean = false) {
    val ink = LocalPalette.current.ink
    Canvas((if (weightless) modifier else modifier.fillMaxWidth()).height(Tokens.Hairline)) {
        val w = Tokens.Hairline.toPx()
        drawLine(
            ink.copy(alpha = 0.6f), Offset(0f, w / 2), Offset(size.width, w / 2), strokeWidth = w,
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(w * 2, w * 3)),
        )
    }
}

/** Tiny CAPS section label followed by a dotted rule to the right margin. */
@Composable
internal fun SectionHeader(label: String, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Start) {
        Text(label, style = Type.label, color = LocalPalette.current.ink)
        Spacer(Modifier.width(8.dp))
        DottedRule(Modifier.weight(1f), weightless = true)
    }
}

/** Very faint dot grid behind the page: one point list built once per size, drawn in one call. */
internal fun Modifier.dotGrid(color: androidx.compose.ui.graphics.Color): Modifier = drawWithCache {
    val step = Tokens.GridStep.toPx()
    val pts = ArrayList<Offset>()
    var y = step / 2
    while (y < size.height) {
        var x = step / 2
        while (x < size.width) { pts.add(Offset(x, y)); x += step }
        y += step
    }
    val c = color.copy(alpha = Tokens.GridAlpha)
    val stroke = 1.5.dp.toPx()
    onDrawBehind { drawPoints(pts, PointMode.Points, c, stroke, StrokeCap.Round) }
}
