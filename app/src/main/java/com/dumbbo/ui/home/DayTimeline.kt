package com.dumbbo.ui.home

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dumbbo.domain.SegmentKind
import com.dumbbo.domain.Timeline
import com.dumbbo.ui.theme.LocalPalette
import com.dumbbo.ui.theme.MonoFont

private val DOT_RADIUS = 2.5.dp
private val DOT_BAND = 6.dp
private val BAR_TOP = 3.dp + DOT_BAND
private val BAR_HEIGHT = 14.dp
private val PILL_WIDTH = 36.dp
private val PILL_HEIGHT = 16.dp
private val PILL_TOP = BAR_TOP + BAR_HEIGHT + 4.dp
private val TOTAL_HEIGHT = PILL_TOP + PILL_HEIGHT

/** Left edge of the NOW pill: centred under the tick, kept inside [0, width - pill]. */
internal fun pillLeft(now: Float, width: Dp, pill: Dp): Dp =
    (width * now.coerceIn(0f, 1f) - pill / 2).coerceIn(0.dp, (width - pill).coerceAtLeast(0.dp))

@Composable
fun DayTimeline(timeline: Timeline, reminderDots: List<Float> = emptyList(), modifier: Modifier = Modifier) {
    val p = LocalPalette.current
    BoxWithConstraints(
        modifier.fillMaxWidth().height(TOTAL_HEIGHT).semantics { contentDescription = "Day timeline" },
    ) {
        Canvas(Modifier.fillMaxWidth().height(TOTAL_HEIGHT)) {
            val w = size.width
            val top = BAR_TOP.toPx()
            val h = BAR_HEIGHT.toPx()
            val line = 1.dp.toPx()
            for (s in timeline.segments) {
                val x0 = w * s.start
                val x1 = w * s.end
                when (s.kind) {
                    SegmentKind.ELAPSED -> drawRect(p.ink, Offset(x0, top), Size(x1 - x0, h))
                    SegmentKind.REMAINING -> Unit
                    SegmentKind.SLEEP -> clipRect(x0, top, x1, top + h) {
                        val step = 4.dp.toPx()
                        var x = x0 - h
                        while (x < x1) {
                            drawLine(p.ink, Offset(x, top + h), Offset(x + h, top), strokeWidth = line)
                            x += step
                        }
                    }
                }
            }
            // 1.dp outline, inset by half a stroke so it stays inside the canvas.
            drawRect(p.ink, Offset(line / 2, top + line / 2), Size(w - line, h - line), style = Stroke(line))
            // Reminder dots sit in the band above the bar (clear of the NOW pill below it).
            val r = DOT_RADIUS.toPx()
            val cy = r + 1.dp.toPx()
            var last = -1f
            for (f in reminderDots) {
                val cx = (w * f.coerceIn(0f, 1f)).coerceIn(r, w - r)
                if (cx - last < r) continue // near-identical position: one dot
                drawCircle(p.ink, r, Offset(cx, cy))
                last = cx
            }
            // NOW tick spans the bar and the gap down to the pill.
            val tx = (w * timeline.now.coerceIn(0f, 1f)).coerceIn(1.dp.toPx(), w - 1.dp.toPx())
            val tw = 2.dp.toPx()
            drawLine(p.ink, Offset(tx, top - 3.dp.toPx()), Offset(tx, top), strokeWidth = tw)
            drawLine(p.background, Offset(tx, top), Offset(tx, top + h), strokeWidth = tw)
            drawLine(p.ink, Offset(tx, top + h), Offset(tx, PILL_TOP.toPx()), strokeWidth = tw)
        }
        Box(
            Modifier
                .offset(x = pillLeft(timeline.now, maxWidth, PILL_WIDTH), y = PILL_TOP)
                .size(PILL_WIDTH, PILL_HEIGHT)
                .border(1.dp, p.ink, RoundedCornerShape(50)),
            contentAlignment = Alignment.Center,
        ) {
            Text("NOW", style = TextStyle(fontFamily = MonoFont, fontSize = 9.sp), color = p.ink, maxLines = 1)
        }
    }
}
