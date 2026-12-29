package com.dumbbo.ui.apps

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.gestures.snapping.SnapLayoutInfoProvider
import androidx.compose.foundation.gestures.snapping.SnapPosition
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListLayoutInfo
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.dumbbo.data.AppIconLoader
import com.dumbbo.domain.AppEntry
import com.dumbbo.domain.AppSearch
import com.dumbbo.domain.MascotCharacter
import com.dumbbo.domain.ReelGeometry
import com.dumbbo.ui.theme.LocalPalette
import kotlinx.coroutines.flow.first

/** Rim travel per row used to turn the backdrop reel: a single-line row at the default font size (40dp icon + 2 x 8dp). */
private val NOMINAL_ROW = 56.dp

/** Wheel radius as a fraction of the reel viewport height: smaller = tighter curve, neighbours fall away faster. */
private const val WHEEL_RADIUS_FRACTION = 0.55f

/** Rows never shift closer than this to the left edge. */
private val LEFT_MARGIN = 4.dp

/** Row centre line in item coordinates: where `SnapPosition.Center` puts a snapped row's centre. */
private fun LazyListLayoutInfo.centreLine(): Float =
    (viewportSize.height - beforeContentPadding - afterContentPadding) / 2f

private fun LazyListLayoutInfo.slots(): List<ReelSlot> = visibleItemsInfo.map { ReelSlot(it.index, it.offset, it.size) }

/**
 * Apps on the rim of a big cassette reel whose centre is off-screen left. Scrolling turns the reel; the
 * row at the centre line is full size and outlined, neighbours curve away smaller and fainter. Snaps so
 * one row is always highlighted. Search field on top; IME Go launches the first match.
 */
@Composable
fun AllAppsScreen(
    apps: List<AppEntry>,
    iconLoader: AppIconLoader?,
    onLaunch: (AppEntry) -> Unit,
    onBack: () -> Unit,
    onPickCharacter: (MascotCharacter) -> Unit,
) {
    var picking by rememberSaveable { mutableStateOf(false) }
    if (picking) {
        BackHandler { picking = false }
        CharacterPicker(onPick = { onPickCharacter(it); picking = false }, onBack = { picking = false })
        return
    }
    val ink = LocalPalette.current.ink
    var query by rememberSaveable { mutableStateOf("") }
    val shown = remember(apps, query) { AppSearch.filter(apps, query) }
    val body = MaterialTheme.typography.bodyLarge.copy(color = ink)
    Column(Modifier.fillMaxSize().background(LocalPalette.current.background).padding(vertical = 16.dp)) {
        Column(Modifier.padding(horizontal = 20.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                // Measured first (not weighted): the back text always keeps its full size; the mascot gets the rest.
                Text(
                    "← ALL APPS",
                    style = MaterialTheme.typography.labelLarge,
                    color = ink,
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .clickable(role = Role.Button, onClick = onBack)
                        .wrapContentHeight(Alignment.CenterVertically),
                )
                Spacer(Modifier.width(12.dp))
                HeaderMascot(onClick = { picking = true }, Modifier.weight(1f))
            }
            Spacer(Modifier.height(16.dp))
            val shape = RoundedCornerShape(50)
            BasicTextField(
                value = query,
                onValueChange = { query = it },
                singleLine = true,
                textStyle = body,
                cursorBrush = SolidColor(ink),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                keyboardActions = KeyboardActions(onGo = { shown.firstOrNull()?.let(onLaunch) }),
                modifier = Modifier.fillMaxWidth(),
                decorationBox = { inner ->
                    Box(Modifier.border(1.dp, ink, shape).padding(horizontal = 16.dp, vertical = 10.dp)) {
                        if (query.isEmpty()) Text("search", style = body) // full ink: black and white only (spec §10)
                        inner()
                    }
                },
            )
        }
        Spacer(Modifier.height(12.dp))
        AppReel(shown, query, iconLoader, onLaunch, Modifier.fillMaxWidth().weight(1f))
    }
}

@Composable
private fun AppReel(
    shown: List<AppEntry>,
    query: String,
    iconLoader: AppIconLoader?,
    onLaunch: (AppEntry) -> Unit,
    modifier: Modifier,
) {
    BoxWithConstraints(modifier.clipToBounds()) {
        val wheelRadiusPx = constraints.maxHeight.toFloat() * WHEEL_RADIUS_FRACTION
        // Where the rows sit on the rim; the backdrop arc ends just left of it.
        val rimStart = (maxWidth * 0.15f).coerceIn(36.dp, 72.dp)
        val density = LocalDensity.current
        val nominalRowPx = with(density) { NOMINAL_ROW.toPx() }
        val rimStartPx = with(density) { rimStart.toPx() }
        val leftMarginPx = with(density) { LEFT_MARGIN.toPx() }
        val state = rememberLazyListState()
        val snap = remember(state) { SnapLayoutInfoProvider(state, SnapPosition.Center) }
        val fling = rememberSnapFlingBehavior(snap)
        val highlight by remember(state) {
            derivedStateOf { state.layoutInfo.let { ReelLayout.highlightIndex(it.slots(), it.centreLine()) } }
        }

        ReelBackdrop(
            rimEnd = rimStart - 6.dp,
            wheelRadiusPx = wheelRadiusPx,
            angleDeg = {
                val info = state.layoutInfo
                val turnedPx = ReelLayout.position(info.slots(), info.centreLine()) * nominalRowPx
                // Content moving up turns the visible right-hand rim upwards: anticlockwise.
                -ReelGeometry.rotationDegrees(turnedPx, ReelLayout.backdropRadius(wheelRadiusPx))
            },
            modifier = Modifier.fillMaxSize(),
        )

        // Always composed, even with no matches, so its layout info stays current and the re-snap after
        // backspacing out of "no apps" measures the new rows, not stale ones.
        LazyColumn(
            state = state,
            flingBehavior = fling,
            // Half the viewport above and below, so the first and last rows can reach the centre line.
            contentPadding = PaddingValues(vertical = maxHeight / 2),
            modifier = Modifier.fillMaxSize(),
        ) {
            itemsIndexed(shown, key = { _, app -> app.packageName }) { index, app ->
                AppRow(
                    app = app,
                    iconLoader = iconLoader,
                    highlighted = { highlight == index },
                    onClick = { onLaunch(app) },
                    modifier = Modifier
                        .padding(start = rimStart, end = 16.dp)
                        .reelTransform(state, index, wheelRadiusPx, rimStartPx, leftMarginPx),
                )
            }
        }
        if (shown.isEmpty()) {
            Text(
                "no apps",
                style = MaterialTheme.typography.bodyLarge,
                color = LocalPalette.current.ink,
                modifier = Modifier.align(Alignment.CenterStart).padding(start = rimStart + 12.dp, end = 16.dp),
            )
        }

        // New query (and first load): back to the first match, centred and highlighted.
        val hasItems = shown.isNotEmpty()
        LaunchedEffect(query, hasItems) {
            if (!hasItems) return@LaunchedEffect
            state.scrollToItem(0)
            snapshotFlow { state.layoutInfo.visibleItemsInfo.firstOrNull()?.index == 0 }.first { it }
            state.scrollBy(snap.calculateSnapOffset(0f))
        }
        // Keyboard shown/hidden (or any resize) moves the centre line: re-snap so the pill sits on a centred row.
        val viewportPx = constraints.maxHeight
        LaunchedEffect(viewportPx) {
            if (!hasItems) return@LaunchedEffect
            snapshotFlow { state.layoutInfo.viewportSize.height }.first { it == viewportPx }
            state.scrollBy(snap.calculateSnapOffset(0f))
        }
    }
}

/** Scale, fade and bend a row by its distance from the centre line; reads scroll state only in the layer block. */
private fun Modifier.reelTransform(
    state: LazyListState,
    index: Int,
    wheelRadiusPx: Float,
    rimStartPx: Float,
    leftMarginPx: Float,
): Modifier = graphicsLayer {
    val info = state.layoutInfo
    val item = info.visibleItemsInfo.firstOrNull { it.index == index } ?: return@graphicsLayer
    val t = ReelGeometry.transform(
        ReelLayout.distance(ReelSlot(item.index, item.offset, item.size), info.centreLine()),
        wheelRadiusPx,
    )
    transformOrigin = TransformOrigin(0f, 0.5f)
    scaleX = t.scale
    scaleY = t.scale
    alpha = t.alpha
    // Scaled about its left edge, so only the shift moves that edge; soft-limited to stay on screen.
    translationX = ReelLayout.rowShift(t.translationXFraction, wheelRadiusPx, rimStartPx, leftMarginPx)
}
