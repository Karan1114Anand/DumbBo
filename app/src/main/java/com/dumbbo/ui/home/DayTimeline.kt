package com.dumbbo.ui.home

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.dumbbo.domain.FillStyle
import com.dumbbo.domain.Timeline
import com.dumbbo.ui.theme.LocalPalette
import com.dumbbo.ui.theme.Type

private val DOT_RADIUS = 2.5.dp
private val DOT_BAND = 8.dp
private val BAR_HEIGHT = 10.dp
private val KNOB_RADIUS = 7.dp
private val TOTAL_HEIGHT = DOT_BAND + KNOB_RADIUS * 2

/** Centre of the NOW knob, kept a radius inside both ends of the bar. All in px. */
internal fun knobCentre(now: Float, width: Float, radius: Float): Float =
    (width * now.coerceIn(0f, 1f)).coerceIn(radius, (width - radius).coerceAtLeast(radius))

/** Rounded day bar filled up to now, a round knob at now, reminder dots above and `00` / `24` below. */
@Composable
fun DayTimeline(timeline: Timeline, reminderDots: List<Float> = emptyList(), fill: FillStyle = FillStyle.SOLID, modifier: Modifier = Modifier) {
    val p = LocalPalette.current
    Column(modifier.fillMaxWidth().semantics(mergeDescendants = true) { contentDescription = "Day timeline" }) {
        Canvas(Modifier.fillMaxWidth().height(TOTAL_HEIGHT)) {
            val w = size.width
            val knob = KNOB_RADIUS.toPx()
            val h = BAR_HEIGHT.toPx()
            val top = DOT_BAND.toPx() + knob - h / 2
            val line = 1.5.dp.toPx()
            val x = knobCentre(timeline.now, w, knob)
            val corner = CornerRadius(h / 2)
            val bar = Path().apply { addRoundRect(RoundRect(0f, top, w, top + h, corner)) }
            clipPath(bar) {
                when (fill) {
                    FillStyle.SOLID -> drawRect(p.ink, Offset(0f, top), Size(x, h))
                    FillStyle.DASHED -> {
                        val step = 4.dp.toPx()
                        var at = -h
                        while (at < x) {
                            drawLine(p.ink, Offset(at, top + h), Offset(minOf(at + h, x), top), strokeWidth = 1.dp.toPx())
                            at += step
                        }
                    }
                }
            }
            drawRoundRect(p.ink, Offset(line / 2, top + line / 2), Size(w - line, h - line), corner, style = Stroke(line))
            drawCircle(p.background, knob, Offset(x, top + h / 2))
            drawCircle(p.ink, knob - line, Offset(x, top + h / 2), style = Stroke(line * 1.5f))
            val r = DOT_RADIUS.toPx()
            var last = -1f
            for (f in reminderDots) {
                val cx = (w * f.coerceIn(0f, 1f)).coerceIn(r, w - r)
                if (cx - last < r) continue // near-identical position: one dot
                drawCircle(p.ink, r, Offset(cx, r + 1.dp.toPx()))
                last = cx
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("00", style = Type.label, color = p.ink)
            Text("24", style = Type.label, color = p.ink)
        }
    }
}
