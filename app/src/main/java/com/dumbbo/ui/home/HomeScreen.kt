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
import com.dumbbo.ui.habits.HabitsSection
import com.dumbbo.ui.theme.LocalPalette
import com.dumbbo.ui.walkman.MiniCassette
import com.dumbbo.ui.walkman.WalkmanPage
import java.time.format.DateTimeFormatter
import java.util.Locale

private val TIME = DateTimeFormatter.ofPattern("HH:mm")
private val DATE = DateTimeFormatter.ofPattern("EEE, d MMM", Locale.ENGLISH)

const val HOME_PAGES = 2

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
    onOpenSpotify: (() -> Unit)?,
    onOpenAccessSettings: () -> Unit,
    onToggleHabitToday: (String) -> Unit,
    onOpenHabit: (String) -> Unit,
    onAddHabit: () -> Unit,
    onOpenMood: () -> Unit = {},
) {
    val scope = rememberCoroutineScope()
    val onOpenWalkman: () -> Unit = { scope.launch { pagerState.animateScrollToPage(1) } }
    Column(Modifier.fillMaxSize().background(LocalPalette.current.background).padding(horizontal = 20.dp, vertical = 16.dp)) {
        HorizontalPager(pagerState, Modifier.fillMaxWidth().weight(1f)) { page ->
            when (page) {
                0 -> ClockPage(
                    state, art, onOpenSettings, onRequestStepsPermission, onOpenWalkman,
                    onPlayPause, onNext, onPrevious, onSeekBy,
                    onToggleHabitToday, onOpenHabit, onAddHabit, onOpenMood,
                )
                else -> WalkmanPage(
                    state, art, { ClockHeader(state) }, onPlayPause, onNext, onPrevious, onSeekBy,
                    onOpenSpotify, onOpenAccessSettings, onRequestStepsPermission,
                )
            }
        }
        PageDots(count = HOME_PAGES, current = pagerState.currentPage, modifier = Modifier.align(Alignment.CenterHorizontally))
        Spacer(Modifier.height(20.dp))
        DockRow(state.dock, onLaunch)
        Spacer(Modifier.height(20.dp))
        BottomBar(state, onAllApps, onRequestNormal, onCancelCountdown, onReturnToSimple, onTogglePresence)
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
            style = MaterialTheme.typography.titleMedium.copy(letterSpacing = 1.sp),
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
    onPlayPause: () -> Unit,
    onNext: () -> Unit,
    onPrevious: () -> Unit,
    onSeekBy: (Long) -> Unit,
    onToggleHabitToday: (String) -> Unit,
    onOpenHabit: (String) -> Unit,
    onAddHabit: () -> Unit,
    onOpenMood: () -> Unit,
) {
    // The Walkman slot has a fixed place at the bottom and is never hidden; the content above scrolls if it must.
    BoxWithConstraints(Modifier.fillMaxSize().combinedClickable(onClick = {}, onLongClick = onOpenSettings)) {
        val density = LocalDensity.current
        val fontScale = density.fontScale
        val pageHeight = maxHeight
        // Natural height of the scrolling content and of the full cassette slot, both measured (dp). The slot is
        // only re-measured while it is full, so switching to compact cannot feed back into the decision.
        // Saveable: after recreation / process death the first frame already uses the last measured values, so
        // there is no full -> compact jump. On a true cold start the habits are not loaded on frame 1 (content is
        // short, full is right); the decision then follows the content one frame after it changes.
        var contentDp by rememberSaveable { mutableFloatStateOf(0f) }
        var fullSlotDp by rememberSaveable { mutableFloatStateOf(0f) }
        val compact = useCompactCassette(
            pageHeight = pageHeight.value,
            contentHeight = contentDp,
            fullSlotHeight = if (fullSlotDp > 0f) fullSlotDp else defaultFullSlot(fontScale),
            fontScale = fontScale,
        )
        Column(Modifier.fillMaxSize()) {
            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                val top = maxHeight
                Column(Modifier.fillMaxWidth().heightIn(min = top).verticalScroll(rememberScrollState())) {
                    Column(
                        Modifier.fillMaxWidth().onSizeChanged { contentDp = with(density) { it.height.toDp().value } }.padding(top = CLOCK_TOP_OFFSET),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        // The MOOD button overlays the right end of the date row: the header's height is unchanged.
                        Box(Modifier.fillMaxWidth()) {
                            Box(Modifier.align(Alignment.TopCenter)) { ClockHeader(state) }
                            MoodEntry(state.moodPrompt, onOpenMood, Modifier.align(Alignment.BottomEnd))
                        }
                        Spacer(Modifier.height(12.dp))
                        DayTimeline(state.timeline, state.reminderDots)
                        Spacer(Modifier.height(12.dp))
                        StepsRow(state.steps, state.stepGoal, onRequestStepsPermission)
                        Spacer(Modifier.height(8.dp))
                        HabitsSection(
                            rows = state.habits,
                            loaded = state.habitsLoaded,
                            onToggleToday = onToggleHabitToday,
                            onOpenHabit = onOpenHabit,
                            onAdd = onAddHabit,
                        )
                    }
                }
            }
            MiniCassette(
                walkman = state.walkman,
                art = art,
                reelAngleDeg = { state.reelAngle },
                onOpen = onOpenWalkman,
                onPlayPause = onPlayPause,
                onNext = onNext,
                onPrevious = onPrevious,
                onSeekBy = onSeekBy,
                compact = compact,
                modifier = Modifier
                    .onSizeChanged { if (!compact) fullSlotDp = with(density) { it.height.toDp().value } }
                    .padding(top = 8.dp, bottom = 8.dp).fillMaxWidth(),
            )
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
                Modifier.size(7.dp).border(1.dp, p.ink, CircleShape)
                    .background(if (i == current) p.ink else p.background, CircleShape),
            )
        }
    }
}

@Composable
private fun DockRow(dock: List<DockItem>, onLaunch: (AppEntry) -> Unit) {
    // Equal shares of the row (not fixed 72.dp slots), so four items fit the 280.dp usable on a 320.dp screen.
    Row(Modifier.fillMaxWidth()) {
        dock.forEach { item ->
            Column(
                Modifier.weight(1f).clickable(role = Role.Button) { onLaunch(item.app) },
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                AppIcon(item.app.packageName, Modifier.size(40.dp))
                Spacer(Modifier.height(6.dp))
                Text(item.label, style = MaterialTheme.typography.labelSmall, color = LocalPalette.current.ink, maxLines = 1)
            }
        }
    }
}

/** The app's own icon, drawn as-is (images may be coloured). */
@Composable
private fun AppIcon(packageName: String, modifier: Modifier = Modifier) {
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
    val label = MaterialTheme.typography.labelLarge
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
        Text(
            "ALL APPS →",
            style = label,
            color = ink,
            modifier = Modifier.clickable(role = Role.Button, onClick = onAllApps).padding(vertical = 4.dp),
        )
        Spacer(Modifier.weight(1f))
        Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (state.saveFailed) Text("COULD NOT SAVE", style = MaterialTheme.typography.labelSmall, color = ink)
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
    Row(verticalAlignment = Alignment.CenterVertically) {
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
