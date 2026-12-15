package com.dumbbo.ui.moments

import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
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
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dumbbo.ui.theme.LocalPalette
import com.dumbbo.ui.theme.MonoFont
import kotlin.math.sqrt

/** Room above the body outline for the top-edge buttons, and right of it for the dial (same as the Walkman). */
internal val CAM_TOP_DECO = 6.dp
internal val CAM_DIAL = 6.dp
internal val CAM_PAD = 10.dp

/**
 * The instant-camera body (decorative), drawn behind the content: 1.dp rounded outline inset by [CAM_TOP_DECO] and
 * [CAM_DIAL], three small buttons on the top edge (the last one solid, the shutter) and a ribbed dial on the right.
 */
@Composable
internal fun Modifier.cameraBody(): Modifier {
    val ink = LocalPalette.current.ink
    return drawWithCache {
        val sw = 1.dp.toPx()
        val half = sw / 2f
        val thin = Stroke(sw)
        val top = CAM_TOP_DECO.toPx()
        val bodyW = size.width - CAM_DIAL.toPx()
        val bodyH = size.height - top
        val corner = CornerRadius(12.dp.toPx())
        val bCorner = CornerRadius(1.5.dp.toPx())
        val dialW = CAM_DIAL.toPx() - half
        val dialH = 44.dp.toPx().coerceAtMost(bodyH * 0.3f)
        val dialTop = top + 56.dp.toPx().coerceAtMost(bodyH * 0.2f)
        val cy = dialTop + dialH / 2f
        val ribGap = 3.dp.toPx()
        val ribs = buildList {
            var y = dialTop + ribGap
            while (y < dialTop + dialH - ribGap / 2f) {
                val t = (y - cy) / (dialH / 2f)
                add(y to bodyW + dialW * sqrt((1f - t * t).coerceAtLeast(0f)))
                y += ribGap
            }
        }
        onDrawBehind {
            drawRoundRect(ink, Offset(half, top + half), Size(bodyW - sw, bodyH - sw), corner, thin)
            drawRoundRect(ink, Offset(bodyW * 0.08f, half), Size(bodyW * 0.08f, top), bCorner, thin)
            drawRoundRect(ink, Offset(bodyW * 0.20f, half), Size(bodyW * 0.08f, top), bCorner, thin)
            drawRoundRect(ink, Offset(bodyW * 0.32f, half), Size(bodyW * 0.12f, top), bCorner)
            drawArc(ink, -90f, 180f, false, Offset(bodyW - dialW, dialTop), Size(2 * dialW, dialH), style = thin)
            ribs.forEach { (y, x) -> drawLine(ink, Offset(bodyW - half, y), Offset(x, y), sw) }
        }
    }
}

/** Tiny `INSTANT` label, level bars and the lens (two concentric circles) along the top of the body. */
@Composable
internal fun CameraPanelTop() {
    val ink = LocalPalette.current.ink
    Row(Modifier.fillMaxWidth().clearAndSetSemantics { }, verticalAlignment = Alignment.CenterVertically) {
        Text("INSTANT", style = TextStyle(fontFamily = MonoFont, fontSize = 8.sp, letterSpacing = 0.5.sp), color = ink, maxLines = 1)
        Spacer(Modifier.size(8.dp))
        Spacer(
            Modifier.size(18.dp, 7.dp).drawBehind {
                val bars = 5
                val bw = 1.5.dp.toPx()
                val gap = (size.width - bars * bw) / (bars - 1)
                for (i in 0 until bars) {
                    val bh = size.height * (i + 1) / bars
                    drawRect(ink, Offset(i * (bw + gap), size.height - bh), Size(bw, bh))
                }
            },
        )
        Spacer(Modifier.weight(1f))
        Spacer(
            Modifier.size(30.dp).drawBehind {
                val c = Offset(size.width / 2f, size.height / 2f)
                drawCircle(ink, size.width / 2f - 0.5.dp.toPx(), c, style = Stroke(1.dp.toPx()))
                drawCircle(ink, size.width / 4f, c, style = Stroke(1.dp.toPx()))
            },
        )
    }
}

/** The horizontal photo slit the polaroid comes out of. */
@Composable
internal fun PhotoSlot(modifier: Modifier = Modifier) {
    Spacer(modifier.fillMaxWidth().height(8.dp).border(1.dp, LocalPalette.current.ink, RoundedCornerShape(4.dp)).clearAndSetSemantics { })
}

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

/** Outlined rounded pill (>= 48.dp slot, 40.dp drawn); disabled = dashed and inert. */
@Composable
internal fun CamPill(description: String, label: String, enabled: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val ink = LocalPalette.current.ink
    val dash = with(LocalDensity.current) { remember(density) { PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 3.dp.toPx())) } }
    Box(
        modifier.heightIn(min = 48.dp).widthIn(min = 48.dp)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .clearAndSetSemantics {
                contentDescription = description
                role = Role.Button
                if (enabled) onClick { onClick(); true } else disabled()
            }
            .padding(horizontal = 2.dp, vertical = 4.dp),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier.heightIn(min = 40.dp).widthIn(min = 44.dp)
                .let {
                    if (enabled) it.border(1.dp, ink, RoundedCornerShape(8.dp))
                    else it.drawBehind {
                        drawRoundRect(
                            ink, Offset(0.5f, 0.5f), Size(size.width - 1f, size.height - 1f), CornerRadius(8.dp.toPx()),
                            style = Stroke(1.dp.toPx(), pathEffect = dash),
                        )
                    }
                }.padding(horizontal = 8.dp),
            contentAlignment = Alignment.Center,
        ) { CappedText(label) }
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
