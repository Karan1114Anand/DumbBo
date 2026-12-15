package com.dumbbo.ui.habits

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dumbbo.domain.DotState
import com.dumbbo.ui.home.HabitRow
import com.dumbbo.ui.theme.LocalPalette
import com.dumbbo.ui.theme.MonoFont

const val HABIT_DOTS = 7

/** Sizes (in dp) of the 7-dot toggle strip for one row. */
internal data class HabitDotsLayout(val areaWidth: Float, val cell: Float, val dot: Float)

/**
 * Dot strip sizing from the row's available width (dp): about 42% of the row goes to the dots,
 * each cell 14..26dp, the dot 62% of its cell, 10..12dp (12 = the steps dots). Never below 7 x 10dp dots.
 */
internal fun habitDotsLayout(rowWidthDp: Float): HabitDotsLayout {
    val cell = (rowWidthDp.coerceAtLeast(0f) * 0.42f / HABIT_DOTS).coerceIn(MIN_CELL, MAX_CELL)
    val dot = (cell * 0.62f).coerceIn(MIN_DOT, MAX_DOT)
    return HabitDotsLayout(areaWidth = cell * HABIT_DOTS, cell = cell, dot = dot)
}

internal const val MIN_CELL = 14f
internal const val MAX_CELL = 26f
internal const val MIN_DOT = 10f
internal const val MAX_DOT = 12f

/** `5d`; negative or missing streaks read `0d`. */
internal fun habitStreakLabel(streak: Int): String = "${streak.coerceAtLeast(0)}d"

/** Today is the last dot; anything but DONE (incl. an unscheduled day) reads "not done today". */
internal fun habitDoneToday(row: HabitRow): Boolean = row.dots.lastOrNull() == DotState.DONE

/** Dots-strip label; the done/not-done state is announced separately as the toggle's state. */
internal fun habitRowDescription(row: HabitRow): String {
    val s = row.streak.coerceAtLeast(0)
    return "${row.name}, streak $s ${if (s == 1) "day" else "days"}"
}

internal fun habitTodayState(done: Boolean): String = if (done) "done today" else "not done today"

/** Header row height; the `+` keeps a 48dp touch target via touch-target expansion. */
internal val HEADER_HEIGHT = 40.dp

/** Habit row height: 44dp laid out (3 rows fit the 360x798 page), >= 48dp hit area via touch-target expansion. */
internal val ROW_HEIGHT = 44.dp

/** Length of the OFF (unscheduled day) dash as a fraction of the dot diameter (drawn r * f each side of centre). */
internal const val OFF_DASH_FRACTION = 0.8f

internal const val HABITS_EMPTY_TEXT = "NO HABITS YET - TAP +"

private val small = TextStyle(fontFamily = MonoFont, fontSize = 12.sp)

/** Page-1 habits block: header with `+`, one row per habit (name / 7 dots / streak). */
@Composable
fun HabitsSection(
    rows: List<HabitRow>,
    loaded: Boolean,
    onToggleToday: (String) -> Unit,
    onOpenHabit: (String) -> Unit,
    onAdd: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val p = LocalPalette.current
    Column(modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().heightIn(min = HEADER_HEIGHT), verticalAlignment = Alignment.CenterVertically) {
            Text(
                "HABITS",
                style = MaterialTheme.typography.labelLarge.copy(letterSpacing = 1.sp),
                color = p.ink,
                modifier = Modifier.weight(1f).semantics { heading() },
            )
            Box(
                // 48 x 40dp laid out; Compose's minimum-touch-target expansion makes the hit area 48 x 48dp.
                Modifier.width(48.dp).heightIn(min = HEADER_HEIGHT)
                    .clickable(role = Role.Button, onClickLabel = "add habit", onClick = onAdd)
                    .semantics { contentDescription = "Add habit" },
                contentAlignment = Alignment.Center,
            ) {
                Canvas(Modifier.size(14.dp)) {
                    val w = 1.dp.toPx()
                    drawLine(p.ink, Offset(size.width / 2, 0f), Offset(size.width / 2, size.height), w)
                    drawLine(p.ink, Offset(0f, size.height / 2), Offset(size.width, size.height / 2), w)
                }
            }
        }
        if (!loaded) return@Column // No flash of the empty state before the store answers.
        if (rows.isEmpty()) {
            Text(HABITS_EMPTY_TEXT, style = small, color = p.ink, modifier = Modifier.padding(vertical = 8.dp))
            return@Column
        }
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val layout = habitDotsLayout(maxWidth.value)
            Column(Modifier.fillMaxWidth()) {
                rows.forEach { row -> HabitRowView(row, layout, onToggleToday, onOpenHabit) }
            }
        }
    }
}

@Composable
private fun HabitRowView(
    row: HabitRow,
    layout: HabitDotsLayout,
    onToggleToday: (String) -> Unit,
    onOpenHabit: (String) -> Unit,
) {
    val p = LocalPalette.current
    val haptic = LocalHapticFeedback.current
    val doneToday = habitDoneToday(row)
    val toggle = {
        haptic.performHapticFeedback(if (doneToday) HapticFeedbackType.ToggleOff else HapticFeedbackType.ToggleOn)
        onToggleToday(row.id)
    }
    val open = { onOpenHabit(row.id) }
    val description = habitRowDescription(row)
    Row(Modifier.fillMaxWidth().heightIn(min = ROW_HEIGHT), verticalAlignment = Alignment.CenterVertically) {
        // Name: opens the editor.
        Box(
            Modifier.weight(1f).heightIn(min = ROW_HEIGHT)
                .clickable(role = Role.Button, onClickLabel = "edit habit", onClick = open)
                .clearAndSetSemantics {
                    contentDescription = row.name
                    role = Role.Button
                    onClick(label = "edit habit") { open(); true }
                },
            contentAlignment = Alignment.CenterStart,
        ) {
            Text(
                row.name,
                style = TextStyle(fontFamily = MonoFont, fontSize = 14.sp),
                color = p.ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(end = 8.dp),
            )
        }
        // Dots: the whole strip toggles today (the last, underlined dot).
        Box(
            Modifier.width(layout.areaWidth.dp).heightIn(min = ROW_HEIGHT)
                .toggleable(value = doneToday, role = Role.Checkbox, onValueChange = { toggle() })
                .clearAndSetSemantics {
                    contentDescription = description
                    toggleableState = ToggleableState(doneToday)
                    // Replaces TalkBack's generic "checked / not checked".
                    stateDescription = habitTodayState(doneToday)
                    role = Role.Checkbox
                    onClick(label = "toggle today") { toggle(); true }
                },
            contentAlignment = Alignment.Center,
        ) {
            HabitDots(row.dots, layout)
        }
        Text(
            habitStreakLabel(row.streak),
            style = small,
            color = p.ink,
            maxLines = 1,
            textAlign = TextAlign.End,
            // min width keeps `5d` / `12d` column-aligned; long streaks just grow.
            modifier = Modifier.padding(start = 8.dp).widthIn(min = 28.dp).clearAndSetSemantics {},
        )
    }
}

@Composable
private fun HabitDots(dots: List<DotState>, layout: HabitDotsLayout) {
    val ink = LocalPalette.current.ink
    // Height: dot + gap + today underline, all inside the 48dp hit area.
    Canvas(Modifier.width(layout.areaWidth.dp).heightIn(min = (layout.dot + 8f).dp)) {
        val cell = size.width / HABIT_DOTS
        val r = layout.dot.dp.toPx() / 2
        val stroke = 1.dp.toPx()
        val cy = size.height / 2 - 2.dp.toPx()
        // Pad to 7 so a short list still draws as "missed", oldest..today.
        val padded = List((HABIT_DOTS - dots.size).coerceAtLeast(0)) { DotState.MISSED } + dots.takeLast(HABIT_DOTS)
        padded.forEachIndexed { i, state ->
            val c = Offset(cell * i + cell / 2, cy)
            when (state) {
                DotState.DONE -> drawCircle(ink, r, c)
                DotState.MISSED -> drawCircle(ink, r - stroke / 2, c, style = Stroke(stroke))
                // Unscheduled day: a short dash, clearly not a circle.
                DotState.OFF -> drawLine(ink, Offset(c.x - r * OFF_DASH_FRACTION, c.y), Offset(c.x + r * OFF_DASH_FRACTION, c.y), stroke)
            }
        }
        // Today marker: a 1dp underline under the last dot.
        val tx = cell * (HABIT_DOTS - 1) + cell / 2
        val ty = cy + r + 4.dp.toPx()
        drawLine(ink, Offset(tx - r, ty), Offset(tx + r, ty), stroke)
    }
}
