package com.dumbbo.ui.walkman

import com.dumbbo.ui.home.CLOCK_TOP_OFFSET
import android.graphics.Bitmap
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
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
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layoutId
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dumbbo.domain.NowPlaying
import com.dumbbo.domain.WalkmanState
import com.dumbbo.ui.home.HomeUiState
import com.dumbbo.ui.home.StepsRow
import com.dumbbo.ui.theme.LocalPalette
import com.dumbbo.ui.theme.MonoFont
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sqrt

internal fun walkmanHeadline(state: WalkmanState): String = when (state) {
    WalkmanState.NoAccess -> "WALKMAN NEEDS NOTIFICATION ACCESS"
    WalkmanState.Idle -> "NOTHING PLAYING"
    is WalkmanState.Active -> state.nowPlaying.title.trim().ifEmpty { "UNKNOWN" }.uppercase()
}

/** Room above the body outline for the top-edge buttons, and right of it for the volume dial. */
private val TOP_DECO = 6.dp
private val DIAL = 6.dp
/** Horizontal padding inside the body. */
private val BODY_PAD = 10.dp
/** Smallest height the cassette drawing shrinks to before the page scrolls instead. */
private val CASSETTE_MIN = 56.dp

private const val ID_HEADER = "header"
private const val ID_FRAME = "frame"
private const val ID_TOP = "top"
private const val ID_CASSETTE = "cassette"
private const val ID_PLAYER = "player"
private const val ID_STEPS = "steps"

/**
 * Page 2: optional [header] (the clock, when the page is tall enough), then one Walkman body outline holding the
 * cassette, the art + title/artist, the progress bar and the transport controls, then the steps row. The cassette
 * gives up height first; when even its minimum does not fit, the page scrolls.
 */
@Composable
fun WalkmanPage(
    state: HomeUiState,
    art: Bitmap?,
    header: (@Composable () -> Unit)?,
    onPlayPause: () -> Unit,
    onNext: () -> Unit,
    onPrevious: () -> Unit,
    onSeekBy: (Long) -> Unit,
    onSeekToFraction: (Float) -> Unit,
    onOpenSpotify: (() -> Unit)?,
    onOpenAccessSettings: () -> Unit,
    onRequestStepsPermission: () -> Unit,
) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val available = maxHeight
        val showHeader = header != null && available >= 520.dp && LocalDensity.current.fontScale <= 1.3f
        Box(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
            WalkmanLayout(available) {
                if (showHeader) Box(Modifier.layoutId(ID_HEADER).padding(top = CLOCK_TOP_OFFSET)) { header() }
                WalkmanFrame(Modifier.layoutId(ID_FRAME))
                PanelTop(Modifier.layoutId(ID_TOP))
                Cassette(
                    { state.reelAngle },
                    Modifier.layoutId(ID_CASSETTE).let { m ->
                        if (onOpenSpotify != null) m.clickable(role = Role.Button, onClickLabel = "Open Spotify", onClick = onOpenSpotify) else m
                    },
                    art = art, label = cassetteLabel(state.walkman))
                Column(Modifier.layoutId(ID_PLAYER)) {
                    when (val w = state.walkman) {
                        is WalkmanState.Active -> ActiveBody(w.nowPlaying, art, state, onPlayPause, onNext, onPrevious, onSeekBy, onSeekToFraction)
                        else -> InactiveBody(w, onOpenSpotify, onOpenAccessSettings)
                    }
                }
                StepsRow(state.steps, state.stepGoal, onRequestStepsPermission, Modifier.layoutId(ID_STEPS))
            }
        }
    }
}

/**
 * Column-like layout that sizes the cassette to the room left over in [available] (between [CASSETTE_MIN] and its
 * natural size at the body's inner width) and sizes the body frame to wrap the top row, cassette and player.
 */
@Composable
private fun WalkmanLayout(available: Dp, content: @Composable () -> Unit) {
    Layout(content) { measurables, constraints ->
        fun find(id: String) = measurables.firstOrNull { it.layoutId == id }
        val w = constraints.maxWidth
        val dial = DIAL.roundToPx()
        val topDeco = TOP_DECO.roundToPx()
        val pad = BODY_PAD.roundToPx()
        val innerW = (w - dial - 2 * pad).coerceAtLeast(0)
        val loose = Constraints(maxWidth = w)
        val inner = Constraints(maxWidth = innerW)
        val header = find(ID_HEADER)?.measure(loose)
        val top = find(ID_TOP)!!.measure(inner)
        val player = find(ID_PLAYER)!!.measure(inner)
        val steps = find(ID_STEPS)!!.measure(loose)
        val gapAbove = (if (header != null) 16.dp else 8.dp).roundToPx()
        val padTop = 6.dp.roundToPx()
        val gapTop = 4.dp.roundToPx()
        val gapCassette = 12.dp.roundToPx()
        val padBottom = 8.dp.roundToPx()
        val gapSteps = 16.dp.roundToPx()
        val bottom = 8.dp.roundToPx()
        val bodyFixed = padTop + top.height + gapTop + gapCassette + player.height + padBottom
        val fixed = (header?.height ?: 0) + gapAbove + topDeco + bodyFixed + gapSteps + steps.height + bottom
        val ideal = (innerW / CASSETTE_RATIO).roundToInt()
        val cassetteH = (available.roundToPx() - fixed).coerceIn(minOf(CASSETTE_MIN.roundToPx(), ideal), ideal)
        val cassette = find(ID_CASSETTE)!!.measure(Constraints.fixed(innerW, cassetteH))
        val bodyH = bodyFixed + cassetteH
        val frame = find(ID_FRAME)!!.measure(Constraints.fixed(w, topDeco + bodyH))
        val height = max(fixed + cassetteH, constraints.minHeight)
        layout(w, height) {
            var y = 0
            header?.let { it.place((w - it.width) / 2, 0); y += it.height }
            y += gapAbove
            frame.place(0, y)
            y += topDeco + padTop
            top.place(pad, y)
            y += top.height + gapTop
            cassette.place(pad, y)
            y += cassetteH + gapCassette
            player.place(pad, y)
            y += player.height + padBottom + gapSteps
            steps.place(0, y)
        }
    }
}

/**
 * The Walkman body (decorative): 1.dp rounded outline inset by [TOP_DECO] and [DIAL], small buttons standing on
 * the top edge and a ribbed volume dial bulging from the right edge.
 */
@Composable
private fun WalkmanFrame(modifier: Modifier) {
    val ink = LocalPalette.current.ink
    Spacer(
        modifier.clearAndSetSemantics { }.drawWithCache {
            val sw = 1.dp.toPx()
            val half = sw / 2f
            val thin = Stroke(sw)
            val top = TOP_DECO.toPx()
            val bodyW = size.width - DIAL.toPx()
            val bodyH = size.height - top
            val corner = CornerRadius(12.dp.toPx())
            // Top-edge buttons: (start, end) as fractions of the body width.
            val buttons = listOf(0.10f to 0.18f, 0.50f to 0.62f, 0.64f to 0.76f, 0.78f to 0.84f)
            val buttonCorner = CornerRadius(1.5.dp.toPx())
            // Dial: half-ellipse on the right edge with horizontal ribs.
            val dialW = DIAL.toPx() - half
            val dialH = 44.dp.toPx().coerceAtMost(bodyH * 0.3f)
            val dialTop = top + 36.dp.toPx().coerceAtMost(bodyH * 0.2f)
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
                buttons.forEach { (a, b) ->
                    drawRoundRect(ink, Offset(bodyW * a, half), Size(bodyW * (b - a), top), buttonCorner, thin)
                }
                drawArc(ink, -90f, 180f, false, Offset(bodyW - dialW, dialTop), Size(2 * dialW, dialH), style = thin)
                ribs.forEach { (y, x) -> drawLine(ink, Offset(bodyW - half, y), Offset(x, y), sw) }
            }
        },
    )
}

/** Tiny `PHONES` label and a level meter along the top of the body (decorative). */
@Composable
private fun PanelTop(modifier: Modifier) {
    val ink = LocalPalette.current.ink
    Row(modifier.fillMaxWidth().clearAndSetSemantics { }, verticalAlignment = Alignment.CenterVertically) {
        Text("PHONES", style = TextStyle(fontFamily = MonoFont, fontSize = 8.sp, letterSpacing = 0.5.sp), color = ink, maxLines = 1)
        Spacer(Modifier.weight(1f))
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
    }
}

@Composable
private fun InactiveBody(w: WalkmanState, onOpenSpotify: (() -> Unit)?, onOpenAccessSettings: () -> Unit) {
    val ink = LocalPalette.current.ink
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        AlbumArt(null, 64.dp, description = null)
        Spacer(Modifier.width(12.dp))
        Text(
            walkmanHeadline(w),
            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Medium),
            color = ink,
            modifier = Modifier.weight(1f),
        )
    }
    if (w == WalkmanState.NoAccess) {
        Spacer(Modifier.height(10.dp))
        PillButton("Allow notification access", true, onOpenAccessSettings, Modifier.fillMaxWidth()) { PillText("ALLOW ACCESS") }
    } else if (onOpenSpotify != null) {
        Spacer(Modifier.height(10.dp))
        PillButton("Open Spotify", true, onOpenSpotify, Modifier.fillMaxWidth()) { PillText("OPEN SPOTIFY") }
    }
}

@Composable
private fun ActiveBody(
    np: NowPlaying,
    art: Bitmap?,
    state: HomeUiState,
    onPlayPause: () -> Unit,
    onNext: () -> Unit,
    onPrevious: () -> Unit,
    onSeekBy: (Long) -> Unit,
    onSeekToFraction: (Float) -> Unit,
) {
    val p = LocalPalette.current
    // Art and title/artist live on the cassette above (masked in its label, handwritten on its sticker).
    Spacer(Modifier.height(10.dp))
    ProgressBar(state.progress, np.canSeek, onSeekToFraction)
    Spacer(Modifier.height(2.dp))
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(state.positionText, style = MaterialTheme.typography.labelSmall, color = p.ink)
        Text(state.durationText, style = MaterialTheme.typography.labelSmall, color = p.ink)
    }
    Spacer(Modifier.height(6.dp))
    ControlRow(np, onPlayPause, onNext, onPrevious, onSeekBy)
}

/** Five slots in a row (>= 48.dp wide each), or two rows when the body is under 240.dp wide inside. */
@Composable
private fun ControlRow(np: NowPlaying, onPlayPause: () -> Unit, onNext: () -> Unit, onPrevious: () -> Unit, onSeekBy: (Long) -> Unit) {
    val back = @Composable { m: Modifier ->
        PillButton("Back 15 seconds", np.canSeek, { onSeekBy(-SEEK_MS) }, m) { PillText("«15s") }
    }
    val prev = @Composable { m: Modifier ->
        PillButton("Previous track", np.canPrevious, onPrevious, m) { Glyph(GlyphKind.PREVIOUS, it) }
    }
    val play = @Composable { m: Modifier ->
        PillButton(if (np.isPlaying) "Pause" else "Play", true, onPlayPause, m) {
            Glyph(if (np.isPlaying) GlyphKind.PAUSE else GlyphKind.PLAY, it)
        }
    }
    val next = @Composable { m: Modifier ->
        PillButton("Next track", np.canNext, onNext, m) { Glyph(GlyphKind.NEXT, it) }
    }
    val fwd = @Composable { m: Modifier ->
        PillButton("Forward 15 seconds", np.canSeek, { onSeekBy(SEEK_MS) }, m) { PillText("15s»") }
    }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        if (maxWidth >= 240.dp) {
            Row(Modifier.fillMaxWidth()) {
                listOf(back, prev, play, next, fwd).forEach { it(Modifier.weight(1f)) }
            }
        } else {
            Column(Modifier.fillMaxWidth()) {
                Row(Modifier.fillMaxWidth()) { listOf(prev, play, next).forEach { it(Modifier.weight(1f)) } }
                Row(Modifier.fillMaxWidth()) { listOf(back, fwd).forEach { it(Modifier.weight(1f)) } }
            }
        }
    }
}

/**
 * A thin track, a heavier elapsed line and a round knob; a null [progress] is a dashed track, no knob.
 * When [canSeek], a tap or a drag moves the knob under the finger and seeks once on release. 32.dp tall touch target.
 */
@Composable
private fun ProgressBar(progress: Float?, canSeek: Boolean, onSeekToFraction: (Float) -> Unit) {
    val ink = LocalPalette.current.ink
    var drag by remember { mutableStateOf<Float?>(null) }
    val shown = drag ?: progress
    val seekable = canSeek && progress != null
    val currentSeek by rememberUpdatedState(onSeekToFraction)
    fun fractionAt(x: Float, width: Float, knob: Float): Float = ((x - knob) / (width - 2 * knob).coerceAtLeast(1f)).coerceIn(0f, 1f)
    Box(
        Modifier.fillMaxWidth().height(32.dp)
            .semantics {
                contentDescription = if (shown == null) "Progress unknown" else "Progress ${(shown * 100).toInt()} percent" + if (seekable) ", drag to seek" else ""
            }
            .then(
                if (!seekable) Modifier else Modifier
                    .pointerInput(Unit) {
                        val knob = 4.dp.toPx()
                        detectTapGestures { o -> currentSeek(fractionAt(o.x, size.width.toFloat(), knob)) }
                    }
                    .pointerInput(Unit) {
                        val knob = 4.dp.toPx()
                        detectHorizontalDragGestures(
                            onDragStart = { o -> drag = fractionAt(o.x, size.width.toFloat(), knob) },
                            onHorizontalDrag = { change, _ ->
                                change.consume()
                                drag = fractionAt(change.position.x, size.width.toFloat(), knob)
                            },
                            onDragEnd = { drag?.let { currentSeek(it) }; drag = null },
                            onDragCancel = { drag = null },
                        )
                    },
            )
            .drawWithCache {
                val sw = 1.dp.toPx()
                val knob = 4.dp.toPx()
                val cy = size.height / 2f
                val dash = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 6.dp.toPx()))
                onDrawBehind {
                    if (shown != null) {
                        val x = knob + (size.width - 2 * knob) * shown.coerceIn(0f, 1f)
                        drawLine(ink, Offset(0f, cy), Offset(size.width, cy), sw)
                        drawLine(ink, Offset(0f, cy), Offset(x, cy), 2.5.dp.toPx())
                        drawCircle(ink, if (drag != null) knob * 1.5f else knob, Offset(x, cy))
                    } else {
                        drawLine(ink, Offset(0f, cy), Offset(size.width, cy), sw, pathEffect = dash)
                    }
                }
            },
    )
}

/** Button label; capped at 1.3x font scale so it fits its slot (the 48.dp target and description are unaffected). */
@Composable
private fun PillText(text: String) {
    val density = LocalDensity.current
    CompositionLocalProvider(LocalDensity provides Density(density.density, minOf(density.fontScale, 1.3f))) {
        Text(
            text,
            style = MaterialTheme.typography.labelSmall,
            color = LocalPalette.current.ink,
            textAlign = TextAlign.Center,
            maxLines = 1,
            softWrap = false,
        )
    }
}

/**
 * Outlined rounded button: the slot is the >= 48.dp target, the 40.dp pill is drawn inside it. Disabled = dashed
 * outline and dashed glyph, inert. [content] receives `enabled`.
 */
@Composable
private fun PillButton(
    description: String,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable (Boolean) -> Unit,
) {
    val p = LocalPalette.current
    val shape = RoundedCornerShape(8.dp)
    val dash = with(LocalDensity.current) { remember(density) { PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 3.dp.toPx())) } }
    Box(
        modifier
            .heightIn(min = 48.dp).widthIn(min = 48.dp)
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
            Modifier.fillMaxWidth().height(40.dp)
                .let {
                    if (enabled) it.border(1.dp, p.ink, shape)
                    else it.drawBehind {
                        drawRoundRect(
                            p.ink, topLeft = Offset(0.5f, 0.5f), size = Size(size.width - 1f, size.height - 1f),
                            cornerRadius = CornerRadius(8.dp.toPx()),
                            style = Stroke(1.dp.toPx(), pathEffect = dash),
                        )
                    }
                }
                .padding(horizontal = 2.dp),
            contentAlignment = Alignment.Center,
        ) {
            content(enabled)
        }
    }
}
