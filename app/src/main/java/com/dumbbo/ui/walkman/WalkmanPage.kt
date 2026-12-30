package com.dumbbo.ui.walkman

import androidx.compose.foundation.layout.ColumnScope
import android.graphics.Bitmap
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.withFrameMillis
import com.dumbbo.domain.ReelAnimation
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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dumbbo.domain.NowPlaying
import com.dumbbo.domain.WalkmanState
import com.dumbbo.ui.home.HomeUiState
import com.dumbbo.ui.home.StepsRow
import com.dumbbo.ui.theme.LocalPalette
import kotlin.math.max

internal fun walkmanHeadline(state: WalkmanState): String = when (state) {
    WalkmanState.NoAccess -> "WALKMAN NEEDS NOTIFICATION ACCESS"
    WalkmanState.Idle -> "NOTHING PLAYING"
    is WalkmanState.Active -> state.nowPlaying.title.trim().ifEmpty { "UNKNOWN" }.uppercase()
}

/**
 * Page 2: [header] (the clock), the Walkman body (cassette with the art, title/artist, progress bar, transport
 * buttons) and the steps line. Scrolls when it does not fit.
 */
@Composable
fun WalkmanPage(
    state: HomeUiState,
    art: Bitmap?,
    header: @Composable () -> Unit,
    onPlayPause: () -> Unit,
    onNext: () -> Unit,
    onPrevious: () -> Unit,
    onSeekBy: (Long) -> Unit,
    onSeekToFraction: (Float) -> Unit,
    onOpenSpotify: (() -> Unit)?,
    onOpenAccessSettings: () -> Unit,
    onRequestStepsPermission: () -> Unit,
) {
    val np = (state.walkman as? WalkmanState.Active)?.nowPlaying
    val angle = rememberReelAngle(state.reelAngle, np?.isPlaying == true)
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Spacer(Modifier.height(16.dp))
        header()
        Spacer(Modifier.height(20.dp))
        WalkmanBody {
            // The door: tap the tape to open Spotify.
            Box(
                Modifier.fillMaxWidth().border(1.5.dp, LocalPalette.current.ink, RoundedCornerShape(22.dp))
                    .let { m -> if (onOpenSpotify != null) m.clickable(role = Role.Button, onClickLabel = "Open Spotify", onClick = onOpenSpotify) else m }
                    .padding(10.dp),
            ) {
                Cassette(angle, art, Modifier.fillMaxWidth().aspectRatio(CASSETTE_RATIO))
            }
            Spacer(Modifier.height(12.dp))
            TrackTitle(state.walkman)
            Spacer(Modifier.height(8.dp))
            if (np != null) ActiveBody(np, state, onPlayPause, onNext, onPrevious, onSeekBy, onSeekToFraction)
            else InactiveBody(state.walkman, onOpenSpotify, onOpenAccessSettings)
        }
        Spacer(Modifier.height(32.dp))
        StepsRow(state.steps, state.stepGoal, onRequestStepsPermission, dots = false)
        Spacer(Modifier.height(8.dp))
    }
}

/** Turns the reels every frame while playing (the view model's angle only moves once a second). */
@Composable
private fun rememberReelAngle(start: Float, playing: Boolean): () -> Float {
    var angle by remember { mutableFloatStateOf(start) }
    LaunchedEffect(playing) {
        if (!playing) return@LaunchedEffect
        var last = withFrameMillis { it }
        while (true) {
            val now = withFrameMillis { it }
            angle = ReelAnimation.advance(angle, now - last, true)
            last = now
        }
    }
    return { angle }
}

/** The Walkman itself: a soft-cornered body with three keys on its top edge and the volume wheel on its side. */
@Composable
private fun WalkmanBody(content: @Composable ColumnScope.() -> Unit) {
    val ink = LocalPalette.current.ink
    val paper = LocalPalette.current.background
    Column(
        Modifier.fillMaxWidth().widthIn(max = 420.dp)
            .drawBehind {
                val sw = 2.5.dp.toPx()
                val line = Stroke(sw)
                val top = 9.dp.toPx()
                val side = 7.dp.toPx()
                val body = Size(size.width - side - sw, size.height - top - sw)
                val key = CornerRadius(4.dp.toPx())
                listOf(0.14f, 0.28f, 0.42f).forEach {
                    drawRoundRect(ink, Offset(body.width * it, sw / 2), Size(body.width * 0.11f, top + 4.dp.toPx()), key, line)
                }
                drawRoundRect(ink, Offset(body.width - 2.dp.toPx(), top + body.height * 0.14f), Size(side + 2.dp.toPx(), 48.dp.toPx()), key, line)
                // Filled so the keys and wheel tuck in behind the body.
                drawRoundRect(paper, Offset(sw / 2, top), body, CornerRadius(34.dp.toPx()))
                drawRoundRect(ink, Offset(sw / 2, top), body, CornerRadius(34.dp.toPx()), style = line)
            }
            .padding(start = 14.dp, end = 21.dp, top = 24.dp, bottom = 14.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        content = content,
    )
}

@Composable
private fun TrackTitle(walkman: WalkmanState) {
    val ink = LocalPalette.current.ink
    val label = cassetteLabel(walkman)
    Text(
        if (walkman is WalkmanState.Active) label.title else walkmanHeadline(walkman),
        style = MaterialTheme.typography.titleMedium, color = ink, textAlign = TextAlign.Center,
        maxLines = 2, overflow = TextOverflow.Ellipsis,
    )
    if (walkman is WalkmanState.Active && label.artist.isNotEmpty()) Text(
        "${label.side} side · ${label.artist}",
        style = MaterialTheme.typography.labelMedium, color = ink, maxLines = 1, overflow = TextOverflow.Ellipsis,
    )
}

@Composable
private fun InactiveBody(w: WalkmanState, onOpenSpotify: (() -> Unit)?, onOpenAccessSettings: () -> Unit) {
    if (w == WalkmanState.NoAccess) {
        PillButton("Allow notification access", true, onOpenAccessSettings, Modifier.fillMaxWidth()) { PillText("ALLOW ACCESS") }
    } else if (onOpenSpotify != null) {
        PillButton("Open Spotify", true, onOpenSpotify, Modifier.fillMaxWidth()) { PillText("OPEN SPOTIFY") }
    }
}

@Composable
private fun ActiveBody(
    np: NowPlaying,
    state: HomeUiState,
    onPlayPause: () -> Unit,
    onNext: () -> Unit,
    onPrevious: () -> Unit,
    onSeekBy: (Long) -> Unit,
    onSeekToFraction: (Float) -> Unit,
) {
    val p = LocalPalette.current
    ProgressBar(state.progress, np.canSeek, onSeekToFraction)
    Spacer(Modifier.height(2.dp))
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(state.positionText, style = MaterialTheme.typography.labelSmall, color = p.ink)
        Text(state.durationText, style = MaterialTheme.typography.labelSmall, color = p.ink)
    }
    Spacer(Modifier.height(16.dp))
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
    // Glide between the once-a-second updates; jump on a seek or a new track.
    val previous = remember { floatArrayOf(0f) }
    val target = progress ?: 0f
    val step = target - previous[0]
    val glide by animateFloatAsState(
        target, if (step < 0f || step > 0.05f) snap() else tween(1_000, easing = LinearEasing), label = "progress",
    )
    SideEffect { previous[0] = target }
    val shown = drag ?: progress?.let { glide }
    val seekable = canSeek && progress != null
    val currentSeek by rememberUpdatedState(onSeekToFraction)
    fun fractionAt(x: Float, width: Float, knob: Float): Float = ((x - knob) / (width - 2 * knob).coerceAtLeast(1f)).coerceIn(0f, 1f)
    Box(
        Modifier.fillMaxWidth().height(32.dp)
            .semantics {
                contentDescription = if (progress == null) "Progress unknown" else "Progress ${(progress * 100).toInt()} percent" + if (seekable) ", drag to seek" else ""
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
    val shape = RoundedCornerShape(50)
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
            Modifier.fillMaxWidth().height(44.dp)
                .let {
                    if (enabled) it.border(1.dp, p.ink, shape)
                    else it.drawBehind {
                        drawRoundRect(
                            p.ink, topLeft = Offset(0.5f, 0.5f), size = Size(size.width - 1f, size.height - 1f),
                            cornerRadius = CornerRadius(size.height / 2),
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
