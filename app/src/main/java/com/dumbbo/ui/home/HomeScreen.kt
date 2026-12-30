package com.dumbbo.ui.home

import kotlin.math.roundToInt
import androidx.compose.ui.zIndex
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.runtime.key
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import android.graphics.Bitmap
import android.graphics.drawable.Drawable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.ui.text.font.FontWeight
import com.dumbbo.ui.theme.MonoFont
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.drawable.toBitmap
import com.dumbbo.domain.AppEntry
import com.dumbbo.domain.DockItem
import com.dumbbo.domain.FocusState
import com.dumbbo.domain.FocusTransitions
import com.dumbbo.domain.Presence
import com.dumbbo.domain.TimelineGeometry
import com.dumbbo.ui.habits.HabitsSection
import com.dumbbo.ui.theme.LocalPalette
import com.dumbbo.ui.theme.Tokens
import com.dumbbo.ui.theme.Type
import com.dumbbo.domain.HomeLayoutMath
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.text.style.TextOverflow
import com.dumbbo.ui.walkman.MiniCassette
import com.dumbbo.ui.walkman.WalkmanPage
import java.time.format.DateTimeFormatter
import java.util.Locale

private val TIME = DateTimeFormatter.ofPattern("HH:mm")
private val DATE = DateTimeFormatter.ofPattern("EEE, d MMM", Locale.ENGLISH)

const val HOME_PAGES = 3

@Composable
fun HomeScreen(
    state: HomeUiState,
    pagerState: PagerState,
    onAllApps: () -> Unit,
    onLaunch: (AppEntry) -> Unit,
    onRequestNormal: () -> Unit,
    onCancelCountdown: () -> Unit,
    onReturnToSimple: () -> Unit,
    onTogglePresence: () -> Unit,
    onOpenSettings: () -> Unit,
    onRequestStepsPermission: () -> Unit,
    art: Bitmap?,
    onPlayPause: () -> Unit,
    onNext: () -> Unit,
    onPrevious: () -> Unit,
    onSeekBy: (Long) -> Unit,
    onSeekToFraction: (Float) -> Unit,
    onOpenSpotify: (() -> Unit)?,
    onOpenAccessSettings: () -> Unit,
    onToggleHabitToday: (String) -> Unit,
    onOpenHabit: (String) -> Unit,
    onAddHabit: () -> Unit,
    onOpenMood: () -> Unit = {},
    moodScore: Double? = null,
    onLaunchUpi: (AppEntry) -> Unit = {},
    /** NEW dot on the rail's Moments icon. */
    momentsNew: Boolean = false,
    /** Content of page 3 (Moments); gets true while that page is the one showing. */
    momentsPage: @Composable (active: Boolean) -> Unit = {},
    onSwapDock: (String, String) -> Unit = { _, _ -> },
) {
    var habitsOpen by rememberSaveable { mutableStateOf(false) }
    androidx.activity.compose.BackHandler(habitsOpen) { habitsOpen = false }
    val ctx = LocalContext.current
    val photoStore = remember(ctx) { com.dumbbo.data.PhotoStore(ctx) }
    val scope = rememberCoroutineScope()
    val onOpenWalkman: () -> Unit = { scope.launch { pagerState.animateScrollToPage(1) } }
    val onOpenMoments: () -> Unit = { scope.launch { pagerState.animateScrollToPage(2) } }
    Box(Modifier.fillMaxSize().background(LocalPalette.current.background)) {
    Column(Modifier.fillMaxSize().padding(horizontal = Tokens.PageMargin, vertical = 12.dp)) {
        HorizontalPager(pagerState, Modifier.fillMaxWidth().weight(1f)) { page ->
            when (page) {
                0 -> ClockPage(
                    state, art, onOpenSettings, onRequestStepsPermission, onOpenWalkman,
                    onOpenMood, moodScore, photoStore, { habitsOpen = true }, onOpenMoments, momentsNew,
                    onAllApps, onLaunch, onSwapDock,
                ) { ModePills(state, onRequestNormal, onCancelCountdown, onReturnToSimple, onTogglePresence) }
                2 -> momentsPage(pagerState.currentPage == 2)
                else -> WalkmanPage(
                    state, art, { ClockHeader(state, 34) }, onPlayPause, onNext, onPrevious, onSeekBy, onSeekToFraction,
                    onOpenSpotify, onOpenAccessSettings, onRequestStepsPermission,
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        PageDots(count = HOME_PAGES, current = pagerState.currentPage, modifier = Modifier.align(Alignment.CenterHorizontally))
    }
    SlideOverlay(habitsOpen, onClose = { habitsOpen = false }) {
        HabitsSection(
            rows = state.habits,
            loaded = state.habitsLoaded,
            onToggleToday = onToggleHabitToday,
            onOpenHabit = { habitsOpen = false; onOpenHabit(it) },
            onAdd = { habitsOpen = false; onAddHabit() },
        )
    }
    }
}

/** Plain bold mono clock and date. */
@Composable
private fun ClockHeader(state: HomeUiState, size: Int = 60) {
    val ink = LocalPalette.current.ink
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(state.now.format(TIME), fontFamily = MonoFont, fontWeight = FontWeight.Bold, fontSize = size.sp, color = ink, maxLines = 1)
        Text(state.now.format(DATE).uppercase(Locale.ENGLISH), style = Type.label.copy(letterSpacing = 2.sp), color = ink)
    }
}

/** Home, top to bottom: clock, day bar, steps, mood and photo, the icon row, ALL APPS, mode pills, dock. */
@Composable
@OptIn(ExperimentalFoundationApi::class)
private fun ClockPage(
    state: HomeUiState,
    art: Bitmap?,
    onOpenSettings: () -> Unit,
    onRequestStepsPermission: () -> Unit,
    onOpenWalkman: () -> Unit,
    onOpenMood: () -> Unit,
    moodScore: Double?,
    photoStore: com.dumbbo.data.PhotoStore,
    onOpenHabits: () -> Unit,
    onOpenMoments: () -> Unit,
    momentsNew: Boolean,
    onAllApps: () -> Unit,
    onLaunch: (AppEntry) -> Unit,
    onSwapDock: (String, String) -> Unit,
    pills: @Composable () -> Unit,
) {
    val ink = LocalPalette.current.ink
    val scroll = rememberScrollState()
    // Read through a State so a recomposition (the clock ticks) cannot restart a swipe half way.
    val openApps by rememberUpdatedState(onAllApps)
    BoxWithConstraints(
        Modifier.fillMaxSize().onSwipeUp(scroll) { openApps() }.combinedClickable(onClick = {}, onLongClick = onOpenSettings),
    ) {
        val width = maxWidth.value
        val rowHeight = HomeLayoutMath.rowHeight(LocalDensity.current.fontScale)
        // At least the page's height, so the spacer pushes the bottom block down; taller content scrolls.
        Column(Modifier.fillMaxSize().verticalScroll(scroll).heightIn(min = maxHeight)) {
            Spacer(Modifier.height(16.dp))
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { ClockHeader(state) }
            Spacer(Modifier.height(20.dp))
            DayTimeline(state.timeline, state.reminderDots, TimelineGeometry.fillStyle(state.presence))
            Spacer(Modifier.height(8.dp))
            StepsRow(state.steps, state.stepGoal, onRequestStepsPermission)
            Spacer(Modifier.height(20.dp))
            Row(
                Modifier.fillMaxWidth().height(rowHeight.dp),
                horizontalArrangement = Arrangement.spacedBy(HomeLayoutMath.BOX_GAP.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                MoodWidget(moodScore, state.moodPrompt, onOpenMood, Modifier.weight(1f).fillMaxHeight())
                PhotoWidget(photoStore, width, rowHeight)
            }
            Spacer(Modifier.height(16.dp))
            Spacer(Modifier.weight(1f))
            NavRow(art, onOpenHabits, onOpenWalkman, onOpenMoments, momentsNew)
            Box(
                Modifier.align(Alignment.CenterHorizontally).heightIn(min = 40.dp).widthIn(min = 96.dp)
                    .clickable(role = Role.Button, onClick = onAllApps),
                contentAlignment = Alignment.Center,
            ) { Text("↑ ALL APPS", style = Type.labelStrong, color = ink) }
            pills()
            Spacer(Modifier.height(10.dp))
            DockRow(state.dock, onLaunch, onSwapDock)
        }
    }
}

/** Distance of the clock header from the page top; shared by page 1 and the Walkman page so both line up. */
val CLOCK_TOP_OFFSET = 28.dp

/** Full mini-cassette slot (cassette + 8dp above/below) before it has been measured, in dp. */
internal fun defaultFullSlot(fontScale: Float): Float = if (fontScale > 1.3f) 176f else 146f

/**
 * Compact cassette when the page is too short for the full one at all (the old fixed rule: 420dp, 470dp at large
 * fonts), or when the measured content above it would not fit next to the full slot. All values in dp.
 * contentHeight <= 0 means "not measured yet" and never forces compact.
 */
internal fun useCompactCassette(pageHeight: Float, contentHeight: Float, fullSlotHeight: Float, fontScale: Float): Boolean {
    val needed = if (fontScale > 1.3f) 470f else 420f
    if (pageHeight < needed) return true
    return contentHeight > 0f && contentHeight > pageHeight - fullSlotHeight
}

@Composable
private fun PageDots(count: Int, current: Int, modifier: Modifier = Modifier) {
    val p = LocalPalette.current
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        repeat(count) { i ->
            Box(
                Modifier.size(7.dp).border(Tokens.Hairline, p.ink, CircleShape)
                    .background(if (i == current) p.ink else p.background, CircleShape),
            )
        }
    }
}

/** Tap opens the app. Long-press and drag a tile onto another to swap their places. */
@Composable
private fun DockRow(dock: List<DockItem>, onLaunch: (AppEntry) -> Unit, onSwap: (String, String) -> Unit) {
    val ink = LocalPalette.current.ink
    val haptics = LocalHapticFeedback.current
    var dragged by remember { mutableStateOf<String?>(null) }
    var dragX by remember { mutableFloatStateOf(0f) }
    val items by rememberUpdatedState(dock)
    // Equal shares of the row (not fixed slots), so four items fit the 232.dp usable on a 280.dp screen.
    Row(Modifier.fillMaxWidth()) {
        dock.forEachIndexed { i, item ->
            key(item.label) {
                val moving = dragged == item.label
                Column(
                    Modifier.weight(1f)
                        .zIndex(if (moving) 1f else 0f)
                        .graphicsLayer {
                            translationX = if (moving) dragX else 0f
                            scaleX = if (moving) 1.15f else 1f
                            scaleY = scaleX
                        }
                        .semantics {
                            customActions = listOfNotNull(
                                items.getOrNull(i - 1)?.let { o -> CustomAccessibilityAction("Move left") { onSwap(item.label, o.label); true } },
                                items.getOrNull(i + 1)?.let { o -> CustomAccessibilityAction("Move right") { onSwap(item.label, o.label); true } },
                            )
                        }
                        .clickable(role = Role.Button) { onLaunch(item.app) }
                        .pointerInput(item.label) {
                            detectDragGesturesAfterLongPress(
                                onDragStart = {
                                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                    dragged = item.label
                                    dragX = 0f
                                },
                                onDrag = { change, amount -> change.consume(); dragX += amount.x },
                                onDragEnd = {
                                    val from = items.indexOfFirst { it.label == item.label }
                                    val to = (from + (dragX / size.width).roundToInt()).coerceIn(0, items.lastIndex)
                                    if (from >= 0 && to != from) onSwap(item.label, items[to].label)
                                    dragged = null
                                },
                                onDragCancel = { dragged = null },
                            )
                        },
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Box(
                        Modifier.size(DOCK_TILE).border(if (moving) Tokens.Emphasis else Tokens.Hairline, ink, RoundedCornerShape(Tokens.TileCorner)),
                        contentAlignment = Alignment.Center,
                    ) { AppIcon(item.app.packageName, Modifier.size(DOCK_TILE - 16.dp)) }
                    Spacer(Modifier.height(6.dp))
                    Text(item.label.lowercase(Locale.ROOT), style = Type.label, color = ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

private val DOCK_TILE = 52.dp

/** The app's own icon, drawn as-is (images may be coloured). */
@Composable
internal fun AppIcon(packageName: String, modifier: Modifier = Modifier) {
    val pm = LocalContext.current.packageManager
    val bitmap: ImageBitmap? = remember(packageName) {
        runCatching { pm.getApplicationIcon(packageName) }.getOrNull()?.toImage()
    }
    if (bitmap != null) Image(bitmap, contentDescription = null, modifier = modifier) else Spacer(modifier)
}

private fun Drawable.toImage(): ImageBitmap = toBitmap(144, 144).asImageBitmap()

/** AWAKE|SLEEP and SIMPLE|NORMAL side by side, wrapping when they do not fit. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ModePills(
    state: HomeUiState,
    onRequestNormal: () -> Unit,
    onCancelCountdown: () -> Unit,
    onReturnToSimple: () -> Unit,
    onTogglePresence: () -> Unit,
) {
    val ink = LocalPalette.current.ink
    val label = Type.label
    if (state.saveFailed) Text("COULD NOT SAVE", style = label, color = ink)
    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)) {
        TwoWayPill(
            left = "AWAKE",
            right = "SLEEP",
            leftActive = state.presence == Presence.AWAKE,
            onLeft = onTogglePresence,
            onRight = onTogglePresence,
        )
        when (val f = state.focus) {
            is FocusState.Countdown -> Countdown(secondsLeft(state, f), label, onCancelCountdown)
            else -> TwoWayPill(
                left = "SIMPLE",
                right = "NORMAL",
                leftActive = f !is FocusState.Normal,
                onLeft = onReturnToSimple,
                onRight = onRequestNormal,
            )
        }
    }
}

@Composable
private fun Countdown(seconds: Long, style: TextStyle, onCancel: () -> Unit) {
    val ink = LocalPalette.current.ink
    Row(Modifier.heightIn(min = 40.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("NORMAL IN $seconds…", style = style, color = ink)
        Spacer(Modifier.width(12.dp))
        Text(
            "CANCEL",
            style = style,
            color = ink,
            modifier = Modifier.clickable(role = Role.Button, onClick = onCancel).padding(4.dp),
        )
    }
}

private fun secondsLeft(state: HomeUiState, f: FocusState.Countdown): Long =
    FocusTransitions.secondsLeft(state.now.toInstant(), f.endsAt)
