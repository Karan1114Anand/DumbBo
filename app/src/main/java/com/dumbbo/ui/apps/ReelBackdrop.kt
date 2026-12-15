package com.dumbbo.ui.apps

import androidx.compose.foundation.layout.Spacer
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.dumbbo.ui.theme.LocalPalette
import com.dumbbo.ui.walkman.reel

/**
 * Decorative cassette reel behind the app rows, thin dashed ink: the reel (rim, hub, three spokes, Cassette.kt's
 * `reel()`) centred off-screen left with its rightmost point at [rimEnd] on the vertical centre line, so the
 * rows ride its rim, plus a hint of the cassette shell (its outline and two screws). Everything is clipped to
 * the left margin (x <= [rimEnd]): nothing is drawn where the row labels sit. The whole reel turns by
 * [angleDeg], read only while drawing, so scrolling redraws without recomposing.
 */
@Composable
internal fun ReelBackdrop(rimEnd: Dp, wheelRadiusPx: Float, angleDeg: () -> Float, modifier: Modifier = Modifier) {
    val ink = LocalPalette.current.ink
    Spacer(
        modifier.clearAndSetSemantics { }.drawWithCache {
            // Cached per size/density: no PathEffect allocations per scroll frame.
            val sw = 1.dp.toPx()
            val reelDash = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 5.dp.toPx()))
            val shellStroke = Stroke(sw, pathEffect = PathEffect.dashPathEffect(floatArrayOf(2.dp.toPx(), 6.dp.toPx())))
            val screwR = 3.dp.toPx()
            val marginRight = rimEnd.toPx()
            val r = ReelLayout.backdropRadius(wheelRadiusPx)
            val centre = Offset(marginRight - r, size.height / 2f)
            val frame = ReelLayout.cassetteFrame(centre.x, centre.y, r)
            val screwX = marginRight * 0.5f
            val screwInset = frame.height * 0.07f
            onDrawBehind {
                if (!(r > 0f) || marginRight <= 0f) return@onDrawBehind
                clipRect(right = marginRight) {
                    drawRoundRect(
                        ink, Offset(frame.left, frame.top), Size(frame.width, frame.height),
                        CornerRadius(frame.height * 0.06f), style = shellStroke,
                    )
                    drawCircle(ink, screwR, Offset(screwX, frame.top + screwInset), style = shellStroke)
                    drawCircle(ink, screwR, Offset(screwX, frame.top + frame.height - screwInset), style = shellStroke)
                    // Rim and hub turn with the spokes, so the dashes show the motion on the visible arc.
                    rotate(angleDeg(), centre) { reel(centre, r, 0f, ink, reelDash) }
                }
            }
        },
    )
}
