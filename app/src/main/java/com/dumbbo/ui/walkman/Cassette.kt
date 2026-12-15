package com.dumbbo.ui.walkman

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.runtime.remember
import kotlin.math.roundToInt
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dumbbo.domain.NowPlaying
import com.dumbbo.domain.WalkmanState
import com.dumbbo.ui.theme.LocalPalette
import com.dumbbo.ui.theme.MonoFont
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/** Width / height of the big cassette drawing. */
internal const val CASSETTE_RATIO = 1.7f

internal const val SEEK_MS = 15_000L

/**
 * Line-art cassette: shell, label frame, reel window with two spoked reels, tape-head trapezoid and screws. The album
 * [art] (the only colour) is masked inside the label frame, and [label] is handwritten on a sticker strip under the
 * reel window. Drawn as large as fits [modifier]'s size at [CASSETTE_RATIO], centred. The reel angle is read only while drawing.
 */
@Composable
fun Cassette(reelAngleDeg: () -> Float, modifier: Modifier = Modifier, art: Bitmap? = null, label: CassetteLabel? = null) {
    val p = LocalPalette.current
    val ink = p.ink
    val image = remember(art) { art?.asImageBitmap() }
    val desc = label?.let { "Now playing. " + it.title + if (it.artist.isNotEmpty()) ", " + it.artist else "" }
    Canvas(modifier.clearAndSetSemantics { if (desc != null) contentDescription = desc }) {
        val cw = min(size.width, size.height * CASSETTE_RATIO)
        val ch = cw / CASSETTE_RATIO
        val ox = (size.width - cw) / 2f
        val oy = (size.height - ch) / 2f
        val sw = 1.dp.toPx()
        val half = sw / 2f
        val thin = Stroke(sw)
        fun at(fx: Float, fy: Float) = Offset(ox + cw * fx, oy + ch * fy)
        // Shell and label frame.
        drawRoundRect(ink, Offset(ox + half, oy + half), Size(cw - sw, ch - sw), CornerRadius(ch * 0.06f), thin)
        val labelTL = at(0.06f, 0.08f)
        val labelSize = Size(cw * 0.88f, ch * 0.70f)
        val labelCorner = CornerRadius(ch * 0.04f)
        if (image != null) {
            val clip = Path().apply { addRoundRect(RoundRect(Rect(labelTL, labelSize), labelCorner)) }
            clipPath(clip) { drawCropped(image, labelTL, labelSize) }
        }
        drawRoundRect(ink, labelTL, labelSize, labelCorner, thin)
        // Reel window (opaque so it reads on top of the art).
        val winTL = at(0.17f, 0.19f)
        val winSize = Size(cw * 0.66f, ch * 0.34f)
        drawRoundRect(p.background, winTL, winSize, CornerRadius(winSize.height / 2f))
        reelWindow(winTL, winSize, reelAngleDeg(), ink)
        if (label != null) {
            labelSticker(at(0.10f, 0.56f), Size(cw * 0.80f, ch * 0.20f), label, ink, p.background)
        } else {
            drawLine(ink, at(0.45f, 0.70f), at(0.48f, 0.65f), sw)
            drawLine(ink, at(0.48f, 0.65f), at(0.57f, 0.65f), sw)
            drawLine(ink, at(0.57f, 0.65f), at(0.545f, 0.615f), sw)
        }
        // Tape-head trapezoid along the bottom edge, screws in the bottom corners.
        drawLine(ink, at(0.25f, 1f), at(0.29f, 0.84f), sw)
        drawLine(ink, at(0.29f, 0.84f), at(0.71f, 0.84f), sw)
        drawLine(ink, at(0.71f, 0.84f), at(0.75f, 1f), sw)
        val sr = 1.5.dp.toPx()
        drawCircle(ink, sr, at(0.04f, 0.9f), style = thin)
        drawCircle(ink, sr, at(0.96f, 0.9f), style = thin)
    }
}

/** Centre-crops [image] into the rectangle at [topLeft] of [size]. */
private fun DrawScope.drawCropped(image: ImageBitmap, topLeft: Offset, size: Size) {
    val dr = size.width / size.height
    val sr = image.width.toFloat() / image.height
    val (sx, sy, sw, sh) = if (sr > dr) {
        val w = (image.height * dr).toInt().coerceAtLeast(1)
        listOf((image.width - w) / 2, 0, w, image.height)
    } else {
        val h = (image.width / dr).toInt().coerceAtLeast(1)
        listOf(0, (image.height - h) / 2, image.width, h)
    }
    drawImage(
        image, IntOffset(sx, sy), IntSize(sw, sh), IntOffset(topLeft.x.roundToInt(), topLeft.y.roundToInt()),
        IntSize(size.width.roundToInt().coerceAtLeast(1), size.height.roundToInt().coerceAtLeast(1)),
    )
}

private val HAND: android.graphics.Typeface by lazy { android.graphics.Typeface.create("cursive", android.graphics.Typeface.ITALIC) }

/**
 * The cassette sticker: paper rectangle with a ruled title line (handwritten title on it), the artist smaller below and
 * the side mark. Text that does not fit is cut with an ellipsis; a sticker too small for writing stays blank.
 */
internal fun DrawScope.labelSticker(topLeft: Offset, size: Size, label: CassetteLabel, ink: Color, paper: Color) {
    val sw = 1.dp.toPx()
    drawRoundRect(paper, topLeft, size, CornerRadius(size.height * 0.12f))
    drawRoundRect(ink, topLeft, size, CornerRadius(size.height * 0.12f), Stroke(sw))
    val l = Sticker.layout(size.width, size.height)
    if (!l.showText) return
    drawLine(ink, Offset(topLeft.x + l.textX, topLeft.y + l.ruleY), Offset(topLeft.x + l.textX + l.textMaxW, topLeft.y + l.ruleY), sw)
    val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { color = ink.toArgb(); typeface = HAND }
    fun write(text: String, sizePx: Float, baseline: Float) {
        paint.textSize = sizePx
        var t = text
        if (paint.measureText(t) > l.textMaxW) {
            var n = t.length
            while (n > 1 && paint.measureText(t.substring(0, n) + "…") > l.textMaxW) n--
            t = t.substring(0, n) + "…"
        }
        drawContext.canvas.nativeCanvas.drawText(t, topLeft.x + l.textX, topLeft.y + baseline, paint)
    }
    write(label.title, l.titleSize, l.titleBase)
    if (l.artistSize != null && label.artist.isNotEmpty()) write(label.artist, l.artistSize, l.artistBase)
    if (l.showMark) {
        val c = Offset(topLeft.x + l.markCx, topLeft.y + l.markCy)
        drawCircle(ink, l.markR, c, style = Stroke(sw))
        paint.textSize = l.markR * 1.3f
        paint.textAlign = android.graphics.Paint.Align.CENTER
        drawContext.canvas.nativeCanvas.drawText(label.side, c.x, c.y + paint.textSize * 0.33f, paint)
    }
}

/** Pill-shaped tape window: two spoked reels at the ends and the tape gap between them. */
private fun DrawScope.reelWindow(topLeft: Offset, size: Size, angleDeg: Float, ink: Color) {
    val sw = 1.dp.toPx()
    val thin = Stroke(sw)
    val h = size.height
    drawRoundRect(ink, topLeft, size, CornerRadius(h / 2f), thin)
    val cy = topLeft.y + h / 2f
    val r = h * 0.36f
    val lcx = topLeft.x + h / 2f
    val rcx = topLeft.x + size.width - h / 2f
    val mx0 = lcx + r + h * 0.18f
    val mx1 = rcx - r - h * 0.18f
    if (mx1 - mx0 > 4 * sw) {
        val top = topLeft.y + h * 0.24f
        val bottom = topLeft.y + h * 0.76f
        drawRect(ink, Offset(mx0, top), Size(mx1 - mx0, bottom - top), style = thin)
        // Tape seen through the gap.
        val third = (mx1 - mx0) / 3f
        drawLine(ink, Offset(mx0 + third, top), Offset(mx0 + third * 0.8f, bottom), sw)
        drawLine(ink, Offset(mx1 - third, top), Offset(mx1 - third * 0.8f, bottom), sw)
    }
    reel(Offset(lcx, cy), r, angleDeg, ink)
    reel(Offset(rcx, cy), r, angleDeg, ink)
}

/** One spoked reel: rim, hub and three spokes turned by [angleDeg]; 1dp lines, optionally dashed. */
internal fun DrawScope.reel(center: Offset, radius: Float, angleDeg: Float, ink: Color, pathEffect: PathEffect? = null) {
    val sw = 1.dp.toPx()
    drawCircle(ink, radius, center, style = Stroke(sw, pathEffect = pathEffect))
    drawCircle(ink, radius * 0.25f, center, style = Stroke(sw, pathEffect = pathEffect))
    rotate(angleDeg, center) {
        for (i in 0 until 3) {
            val a = Math.toRadians(i * 120.0 - 90.0)
            val dx = cos(a).toFloat()
            val dy = sin(a).toFloat()
            drawLine(
                ink, center + Offset(dx, dy) * (radius * 0.25f), center + Offset(dx, dy) * (radius * 0.9f), sw,
                pathEffect = pathEffect,
            )
        }
    }
}

/** Standalone reel window (the mini cassette's), sized by [modifier]. */
@Composable
private fun ReelWindow(reelAngleDeg: () -> Float, modifier: Modifier) {
    val ink = LocalPalette.current.ink
    Canvas(modifier) {
        val half = 0.5.dp.toPx()
        reelWindow(Offset(half, half), Size(size.width - 2 * half, size.height - 2 * half), reelAngleDeg(), ink)
    }
}

/** `TITLE - ARTIST`, uppercase and trimmed; a blank artist leaves the title alone, a blank title is `UNKNOWN`. */
internal fun titleArtistLine(title: String, artist: String): String {
    val t = title.trim().ifEmpty { "UNKNOWN" }.uppercase()
    val a = artist.trim().uppercase()
    return if (a.isEmpty()) t else "$t - $a"
}

/** Text inside the mini cassette: `TITLE - ARTIST` while a track is loaded, otherwise WALKMAN plus a hint. */
internal fun miniCassetteLines(state: WalkmanState): List<String> = when (state) {
    WalkmanState.NoAccess -> listOf("WALKMAN", "TAP TO SET UP")
    WalkmanState.Idle -> listOf("WALKMAN", "NOTHING PLAYING")
    is WalkmanState.Active -> listOf(titleArtistLine(state.nowPlaying.title, state.nowPlaying.artist))
}

/** One-line text of the compact variant. */
internal fun miniCassetteCompactText(lines: List<String>): String = lines.joinToString(" · ")

/** What a mini-cassette transport button does; the strip has no separate seek buttons, so these fall back to seeking. */
internal enum class MiniAction { PREVIOUS, BACK_15, NEXT, FORWARD_15, NONE }

/** Rewind: previous track, or back 15 seconds when there is no previous track. */
internal fun miniRewindAction(np: NowPlaying?): MiniAction = when {
    np == null -> MiniAction.NONE
    np.canPrevious -> MiniAction.PREVIOUS
    np.canSeek -> MiniAction.BACK_15
    else -> MiniAction.NONE
}

/** Fast-forward: next track, or forward 15 seconds when there is no next track. */
internal fun miniForwardAction(np: NowPlaying?): MiniAction = when {
    np == null -> MiniAction.NONE
    np.canNext -> MiniAction.NEXT
    np.canSeek -> MiniAction.FORWARD_15
    else -> MiniAction.NONE
}

/** The player command a [MiniAction] stands for. */
internal sealed interface PlayerCall {
    data object Previous : PlayerCall
    data object Next : PlayerCall
    data class SeekBy(val ms: Long) : PlayerCall
}

/** Maps a strip action to its player command; NONE does nothing. */
internal fun playerCallFor(a: MiniAction): PlayerCall? = when (a) {
    MiniAction.PREVIOUS -> PlayerCall.Previous
    MiniAction.BACK_15 -> PlayerCall.SeekBy(-SEEK_MS)
    MiniAction.NEXT -> PlayerCall.Next
    MiniAction.FORWARD_15 -> PlayerCall.SeekBy(SEEK_MS)
    MiniAction.NONE -> null
}

/** Height of the tape-head strip at the bottom of the mini cassette; it holds the 48.dp button targets. */
private val STRIP_HEIGHT = 52.dp
private val LABEL_INSET = 6.dp
private val STRIP_SLANT = 10.dp
private val STRIP_MIN_WIDTH = 212.dp // 4 x 48.dp slots + 2 x STRIP_SLANT

/**
 * Page-1 mini cassette: one outlined cassette with the album art, `TITLE - ARTIST` and the reel window inside its
 * label, and a tape-head strip of transport glyphs (rewind, play/pause, fast-forward, repeat) along the bottom.
 * Tapping the body outside the buttons opens the Walkman page. [compact] keeps the outline, the text line and the
 * strip but drops the art and reel window, for short pages. Never hidden.
 */
@Composable
fun MiniCassette(
    walkman: WalkmanState,
    art: Bitmap?,
    reelAngleDeg: () -> Float,
    onOpen: () -> Unit,
    onPlayPause: () -> Unit,
    onNext: () -> Unit,
    onPrevious: () -> Unit,
    onSeekBy: (Long) -> Unit,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
) {
    val ink = LocalPalette.current.ink
    val paper = LocalPalette.current.background
    val lines = miniCassetteLines(walkman)
    val np = (walkman as? WalkmanState.Active)?.nowPlaying
    val description = "Open Walkman. " + lines.joinToString(". ")
    val style = TextStyle(fontFamily = MonoFont, fontSize = 11.sp, fontWeight = FontWeight.Medium)
    Box(modifier) {
        // Body layer: outline, label frame and screws; the tap target for "open the Walkman page".
        Spacer(
            Modifier.matchParentSize()
                .clickable(role = Role.Button, onClick = onOpen)
                .clearAndSetSemantics {
                    contentDescription = description
                    role = Role.Button
                    onClick { onOpen(); true }
                }
                .drawWithCache {
                    val sw = 1.dp.toPx()
                    val thin = Stroke(sw)
                    val half = sw / 2f
                    val inset = LABEL_INSET.toPx()
                    val labelBottom = size.height - STRIP_HEIGHT.toPx()
                    val corner = CornerRadius(8.dp.toPx())
                    val screwR = 2.dp.toPx()
                    val screwAt = 9.dp.toPx()
                    onDrawBehind {
                        drawRoundRect(ink, Offset(half, half), Size(size.width - sw, size.height - sw), corner, thin)
                        drawRoundRect(
                            ink, Offset(inset, inset), Size(size.width - 2 * inset, labelBottom - inset),
                            CornerRadius(5.dp.toPx()), thin,
                        )
                        drawCircle(ink, screwR, Offset(screwAt, size.height - screwAt), style = thin)
                        drawCircle(ink, screwR, Offset(size.width - screwAt, size.height - screwAt), style = thin)
                    }
                },
        )
        Column(Modifier.fillMaxWidth()) {
            // Label contents; decorative for accessibility (the body's description reads the same text).
            Box(Modifier.fillMaxWidth().padding(start = 14.dp, end = 14.dp, top = 12.dp, bottom = 8.dp).clearAndSetSemantics { }) {
                if (compact) {
                    Text(miniCassetteCompactText(lines), style = style, color = ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                } else {
                    Row(verticalAlignment = Alignment.Top) {
                        AlbumArt(art, 40.dp, description = null)
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Spacer(
                                Modifier.fillMaxWidth().height(28.dp).drawBehind {
                                    labelSticker(Offset.Zero, size, cassetteLabel(walkman), ink, paper)
                                },
                            )
                            Spacer(Modifier.height(4.dp))
                            ReelWindow(
                                reelAngleDeg,
                                Modifier.align(Alignment.CenterHorizontally).widthIn(max = 160.dp).fillMaxWidth(0.8f).height(18.dp),
                            )
                        }
                    }
                }
            }
            ControlStrip(
                np, onPlayPause, onNext, onPrevious, onSeekBy,
                // 212.dp minimum = 4 x 48.dp slots + the slants; still clears the 9.dp corner screws on a 240.dp-wide page.
                Modifier.align(Alignment.CenterHorizontally).widthIn(min = STRIP_MIN_WIDTH).fillMaxWidth(0.84f).height(STRIP_HEIGHT),
            )
        }
    }
}

/** Trapezoid tape-head strip with four glyph buttons (>= 48.dp targets). Inert buttons let taps through to the body. */
@Composable
private fun ControlStrip(
    np: NowPlaying?,
    onPlayPause: () -> Unit,
    onNext: () -> Unit,
    onPrevious: () -> Unit,
    onSeekBy: (Long) -> Unit,
    modifier: Modifier,
) {
    val ink = LocalPalette.current.ink
    val rewind = miniRewindAction(np)
    val forward = miniForwardAction(np)
    fun run(a: MiniAction) = when (val c = playerCallFor(a)) {
        PlayerCall.Previous -> onPrevious()
        PlayerCall.Next -> onNext()
        is PlayerCall.SeekBy -> onSeekBy(c.ms)
        null -> Unit
    }
    Row(
        modifier
            .drawWithCache {
                val sw = 1.dp.toPx()
                val s = STRIP_SLANT.toPx()
                val path = Path().apply {
                    moveTo(sw / 2f, size.height); lineTo(s, 0f)
                    moveTo(size.width - s, 0f); lineTo(size.width - sw / 2f, size.height)
                }
                onDrawBehind { drawPath(path, ink, style = Stroke(sw)) }
            }
            .padding(horizontal = STRIP_SLANT),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        StripSlot(GlyphKind.REWIND, actionDescription(rewind, "Rewind"), rewind != MiniAction.NONE) { run(rewind) }
        val playing = np?.isPlaying == true
        StripSlot(if (playing) GlyphKind.PAUSE else GlyphKind.PLAY, if (playing) "Pause" else "Play", np != null, onPlayPause)
        StripSlot(GlyphKind.FAST_FORWARD, actionDescription(forward, "Fast forward"), forward != MiniAction.NONE) { run(forward) }
        StripSlot(GlyphKind.REPEAT, "Repeat", enabled = false) {}
    }
}

private fun actionDescription(a: MiniAction, name: String): String = when (a) {
    MiniAction.PREVIOUS -> "Previous track"
    MiniAction.BACK_15 -> "Back 15 seconds"
    MiniAction.NEXT -> "Next track"
    MiniAction.FORWARD_15 -> "Forward 15 seconds"
    MiniAction.NONE -> name
}

@Composable
private fun RowScope.StripSlot(kind: GlyphKind, description: String, enabled: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.weight(1f).fillMaxHeight().heightIn(min = 48.dp)
            .let { if (enabled) it.clickable(role = Role.Button, onClick = onClick) else it }
            .clearAndSetSemantics {
                contentDescription = description
                role = Role.Button
                if (enabled) onClick { onClick(); true } else disabled()
            },
        contentAlignment = Alignment.Center,
    ) {
        Glyph(kind, enabled)
    }
}
