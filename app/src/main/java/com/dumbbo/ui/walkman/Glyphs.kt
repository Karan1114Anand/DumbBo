package com.dumbbo.ui.walkman

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.dumbbo.ui.theme.LocalPalette

internal enum class GlyphKind { REWIND, FAST_FORWARD, PREVIOUS, NEXT, PLAY, PAUSE, REPEAT }

/**
 * Transport glyph drawn in ink (decorative; the slot around it carries the semantics). Enabled glyphs are solid;
 * disabled ones are a dashed outline. Paths and the dash effect are cached per size.
 */
@Composable
internal fun Glyph(kind: GlyphKind, enabled: Boolean, modifier: Modifier = Modifier) {
    val ink = LocalPalette.current.ink
    Spacer(
        modifier.size(18.dp, 12.dp).drawWithCache {
            val w = size.width
            val h = size.height
            val dash = PathEffect.dashPathEffect(floatArrayOf(2.dp.toPx(), 1.5.dp.toPx()))
            val solidShapes = kind != GlyphKind.REPEAT
            val style = when {
                !enabled -> Stroke(1.dp.toPx(), pathEffect = dash)
                solidShapes -> Fill
                else -> Stroke(1.5.dp.toPx(), cap = StrokeCap.Round)
            }
            val path = Path()
            fun tri(base: Float, tip: Float) {
                path.moveTo(base, 0f); path.lineTo(tip, h / 2f); path.lineTo(base, h); path.close()
            }
            fun bar(x0: Float, x1: Float) {
                path.moveTo(x0, 0f); path.lineTo(x1, 0f); path.lineTo(x1, h); path.lineTo(x0, h); path.close()
            }
            when (kind) {
                GlyphKind.PLAY -> tri(w * 0.28f, w * 0.78f)
                GlyphKind.PAUSE -> { bar(w * 0.28f, w * 0.43f); bar(w * 0.57f, w * 0.72f) }
                GlyphKind.FAST_FORWARD -> { tri(0f, w / 2f); tri(w / 2f, w) }
                GlyphKind.REWIND -> { tri(w / 2f, 0f); tri(w, w / 2f) }
                GlyphKind.NEXT -> { tri(0f, w * 0.43f); tri(w * 0.43f, w * 0.86f); bar(w * 0.88f, w) }
                GlyphKind.PREVIOUS -> { bar(0f, w * 0.12f); tri(w * 0.57f, w * 0.14f); tri(w, w * 0.57f) }
                GlyphKind.REPEAT -> {
                    // Two arrows chasing each other around a loop.
                    path.moveTo(w * 0.12f, h * 0.62f); path.lineTo(w * 0.12f, h * 0.2f); path.lineTo(w * 0.82f, h * 0.2f)
                    path.moveTo(w * 0.68f, 0f); path.lineTo(w * 0.84f, h * 0.2f); path.lineTo(w * 0.68f, h * 0.4f)
                    path.moveTo(w * 0.88f, h * 0.38f); path.lineTo(w * 0.88f, h * 0.8f); path.lineTo(w * 0.18f, h * 0.8f)
                    path.moveTo(w * 0.32f, h * 0.6f); path.lineTo(w * 0.16f, h * 0.8f); path.lineTo(w * 0.32f, h)
                }
            }
            onDrawBehind { drawPath(path, ink, style = style) }
        },
    )
}

/** Square album-art frame: 1.dp ink outline, the art (the only colour on screen) inside, or empty. */
@Composable
internal fun AlbumArt(art: Bitmap?, size: Dp, description: String?, modifier: Modifier = Modifier) {
    val ink = LocalPalette.current.ink
    val shape = RoundedCornerShape(10.dp)
    Box(modifier.size(size).border(1.dp, ink, shape).padding(1.dp).clip(shape)) {
        if (art != null) {
            Image(
                remember(art) { art.asImageBitmap() },
                contentDescription = description,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}
