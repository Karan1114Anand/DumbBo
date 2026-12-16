package com.dumbbo.ui.home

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
    momentsPage: @Composable (active: Boolean, header: @Composable () -> Unit) -> Unit = { _, _ -> },
) {
    var habitsOpen by rememberSaveable { mutableStateOf(false) }
    androidx.activity.compose.BackHandler(habitsOpen) { habitsOpen = false }
    val ctx = LocalContext.current
    val photoStore = remember(ctx) { com.dumbbo.data.PhotoStore(ctx) }
    val scope = rememberCoroutineScope()
    val onOpenWalkman: () -> Unit = { scope.launch { pagerState.animateScrollToPage(1) } }
    val onOpenMoments: () -> Unit = { scope.launch { pagerState.animateScrollToPage(2) } }
    Box(Modifier.fillMaxSize().background(LocalPalette.current.background).dotGrid(LocalPalette.current.ink)) {
    Column(Modifier.fillMaxSize().padding(horizontal = Tokens.PageMargin, vertical = 16.dp)) {
        HorizontalPager(pagerState, Modifier.fillMaxWidth().weight(1f)) { page ->
            when (page) {
                0 -> ClockPage(
                    state, art, onOpenSettings, onRequestStepsPermission, onOpenWalkman,
                    onOpenMood, moodScore, photoStore, { habitsOpen = true }, onOpenMoments, momentsNew,
                )
                2 -> momentsPage(
                    pagerState.currentPage == 2,
                    { ClockHeader(state) },
                )
                else -> WalkmanPage(
                    state, art, { ClockHeader(state) }, onPlayPause, onNext, onPrevious, onSeekBy, onSeekToFraction,
                    onOpenSpotify, onOpenAccessSettings, onRequestStepsPermission,
                )
            }
        }
        Spacer(Modifier.height(Tokens.Section))
        PageDots(count = HOME_PAGES, current = pagerState.currentPage, modifier = Modifier.align(Alignment.CenterHorizontally))
        Spacer(Modifier.height(Tokens.Section))
        DottedRule()
        Spacer(Modifier.height(Tokens.Section))
        DockRow(state.dock, onLaunch)
        Spacer(Modifier.height(Tokens.Section))
        DottedRule()
        Spacer(Modifier.height(4.dp))
        BottomBar(state, onAllApps, onRequestNormal, onCancelCountdown, onReturnToSimple, onTogglePresence)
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

/** Dot-matrix clock and date. Each page draws its own copy at the same offset ([CLOCK_TOP_OFFSET] from the page top). */
@Composable
private fun ClockHeader(state: HomeUiState) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        DotMatrixText(state.now.format(TIME), dotSize = 9.dp)
        Spacer(Modifier.height(8.dp))
        Text(
            state.now.format(DATE).uppercase(Locale.ENGLISH),
            style = Type.label.copy(letterSpacing = 2.sp),
            color = LocalPalette.current.ink,
        )
    }
}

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
) {
    BoxWithConstraints(Modifier.fillMaxSize().combinedClickable(onClick = {}, onLongClick = onOpenSettings)) {
        val density = LocalDensity.current
        val pageHeight = maxHeight
        var contentDp by rememberSaveable { mutableFloatStateOf(0f) }
        // The widget row takes what the clock, timeline and steps leave, but never less than 200dp (then the page scrolls).
        val rowHeight = (pageHeight - contentDp.dp - 12.dp).coerceAtLeast(150.dp)
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(top = CLOCK_TOP_OFFSET)) {
            Column(
                Modifier.fillMaxWidth().onSizeChanged { contentDp = with(density) { it.height.toDp().value } + CLOCK_TOP_OFFSET.value },
            ) {
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { ClockHeader(state) }
                Spacer(Modifier.height(Tokens.Section))
                SectionHeader("DAY")
                Spacer(Modifier.height(4.dp))
                DayTimeline(state.timeline, state.reminderDots, TimelineGeometry.fillStyle(state.presence))
                Spacer(Modifier.height(Tokens.Section))
                StepsRow(state.steps, state.stepGoal, onRequestStepsPermission)
                habitsLine(state.habits)?.let {
                    Spacer(Modifier.height(4.dp))
                    Text(it, style = Type.body, color = LocalPalette.current.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Spacer(Modifier.height(Tokens.Section))
                SectionHeader("TODAY")
            }
            Spacer(Modifier.height(8.dp))
            // Rail on the left margin, boxes fill the rest up to the right margin; the rail spreads over the boxes' height.
            BoxWithConstraints(Modifier.fillMaxWidth().height(rowHeight)) {
                val fontScale = density.fontScale
                val lay = HomeLayoutMath.compute(maxWidth.value, rowHeight.value, fontScale)
                Row(Modifier.fillMaxWidth().height(lay.groupHeight.dp).align(Alignment.Center)) {
                    SideRail(art, onOpenHabits, onOpenWalkman, onOpenMoments, momentsNew, lay.rail.dp, Modifier.fillMaxHeight())
                    Spacer(Modifier.width(lay.gutter.dp))
                    Column(Modifier.weight(1f).padding(top = lay.boxTop.dp), verticalArrangement = Arrangement.spacedBy(lay.boxGap.dp)) {
                        MoodWidget(moodScore, state.moodPrompt, onOpenMood, Modifier.fillMaxWidth().height(lay.boxHeight.dp))
                        PhotoWidget(photoStore, Modifier.fillMaxWidth().height(lay.boxHeight.dp))
                    }
                }
            }
        }
    }
}

/** Small text button at the date row's right end; shows a dot while a check-in waits. 48dp tap target. */
@Composable
private fun MoodEntry(prompt: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Box(
        modifier.heightIn(min = 48.dp).widthIn(min = 48.dp)
            .clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.BottomEnd,
    ) {
        Text(
            com.dumbbo.ui.mood.MoodUiLogic.moodButtonLabel(prompt),
            style = MaterialTheme.typography.labelSmall,
            color = LocalPalette.current.ink,
            modifier = Modifier.padding(bottom = 2.dp),
        )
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

@Composable
private fun DockRow(dock: List<DockItem>, onLaunch: (AppEntry) -> Unit) {
    val ink = LocalPalette.current.ink
    // Equal shares of the row (not fixed slots), so four items fit the 232.dp usable on a 280.dp screen.
    Row(Modifier.fillMaxWidth()) {
        dock.forEach { item ->
            Column(
                Modifier.weight(1f).clickable(role = Role.Button) { onLaunch(item.app) },
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(
                    Modifier.size(DOCK_TILE).border(Tokens.Hairline, ink, RoundedCornerShape(Tokens.TileCorner)),
                    contentAlignment = Alignment.Center,
                ) { AppIcon(item.app.packageName, Modifier.size(DOCK_TILE - 16.dp)) }
                Spacer(Modifier.height(6.dp))
                Text(item.label.lowercase(Locale.ROOT), style = Type.label, color = ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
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

@Composable
private fun BottomBar(
    state: HomeUiState,
    onAllApps: () -> Unit,
    onRequestNormal: () -> Unit,
    onCancelCountdown: () -> Unit,
    onReturnToSimple: () -> Unit,
    onTogglePresence: () -> Unit,
) {
    val ink = LocalPalette.current.ink
    val label = Type.label
    // ALL APPS shares the lower pill's 48dp row and its baseline.
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
        Box(
            Modifier.heightIn(min = 48.dp).clickable(role = Role.Button, onClick = onAllApps),
            contentAlignment = Alignment.CenterStart,
        ) { Text("ALL APPS →", style = Type.labelStrong, color = ink) }
        Spacer(Modifier.weight(1f))
        Column(horizontalAlignment = Alignment.End) {
            if (state.saveFailed) Text("COULD NOT SAVE", style = label, color = ink)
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
}

@Composable
private fun Countdown(seconds: Long, style: TextStyle, onCancel: () -> Unit) {
    val ink = LocalPalette.current.ink
    Row(Modifier.heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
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
