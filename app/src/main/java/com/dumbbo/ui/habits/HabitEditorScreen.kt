package com.dumbbo.ui.habits

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.dumbbo.domain.Habit
import com.dumbbo.domain.HabitMath
import com.dumbbo.domain.MonthCell
import com.dumbbo.domain.ReminderPlanner
import com.dumbbo.domain.SleepSchedule
import com.dumbbo.ui.home.ReminderOutcome
import com.dumbbo.ui.home.AddOutcome
import com.dumbbo.ui.home.HabitRow
import com.dumbbo.ui.home.RenameOutcome
import com.dumbbo.ui.theme.LocalPalette
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.Year
import java.time.YearMonth
import java.time.format.TextStyle as JavaTextStyle
import java.util.Locale

// ---------------------------------------------------------------------------------------------
// Route
// ---------------------------------------------------------------------------------------------

/** Which habit editor is open: a new habit, or an existing one by id. */
sealed interface HabitEditorRoute {
    data object Add : HabitEditorRoute
    data class Edit(val id: String) : HabitEditorRoute
}

/** String form of a route, for rememberSaveable (null = closed). Unknown strings decode to null. */
object HabitEditorRoutes {
    private const val ADD = "add"
    private const val EDIT = "edit:"

    fun encode(route: HabitEditorRoute?): String? = when (route) {
        null -> null
        HabitEditorRoute.Add -> ADD
        is HabitEditorRoute.Edit -> EDIT + route.id
    }

    fun decode(s: String?): HabitEditorRoute? = when {
        s == null -> null
        s == ADD -> HabitEditorRoute.Add
        s.startsWith(EDIT) && s.length > EDIT.length -> HabitEditorRoute.Edit(s.substring(EDIT.length))
        else -> null
    }
}

// ---------------------------------------------------------------------------------------------
// Pure helpers
// ---------------------------------------------------------------------------------------------

internal const val MSG_EMPTY = "NAME IS EMPTY"
internal const val MSG_TOO_MANY = "MAX 12 HABITS"
internal const val MSG_SAVE_FAILED = "COULD NOT SAVE - TRY AGAIN"
internal const val MSG_LAST_DAY = "KEEP AT LEAST ONE DAY"

/** Message under the name field for an add result; null = success (the editor closes). */
internal fun addOutcomeMessage(o: AddOutcome): String? = when (o) {
    is AddOutcome.Added -> null
    AddOutcome.EmptyName -> MSG_EMPTY
    AddOutcome.TooMany -> MSG_TOO_MANY
    AddOutcome.SaveFailed -> MSG_SAVE_FAILED
}

/** Message for a rename result; null = close (Renamed, or NotFound: the habit is gone). */
internal fun renameOutcomeMessage(o: RenameOutcome): String? = when (o) {
    RenameOutcome.Renamed, RenameOutcome.NotFound -> null
    RenameOutcome.EmptyName -> MSG_EMPTY
    RenameOutcome.SaveFailed -> MSG_SAVE_FAILED
}

/**
 * Flips weekday [dayIndex] (0 = Monday .. 6 = Sunday) in [mask]. Null if that would leave no day on
 * (the last on-day cannot be switched off). An index outside 0..6 returns [mask] unchanged; the
 * result is always within 1..127 for a valid input.
 */
internal fun toggleWeekdayMask(mask: Int, dayIndex: Int): Int? {
    val m = mask and Habit.ALL_DAYS
    if (dayIndex !in 0..6) return m
    val next = m xor (1 shl dayIndex)
    return if (next == 0) null else next
}

internal const val MSG_OUTSIDE_WAKING = "OUTSIDE WAKING HOURS"
internal const val MSG_REMINDER_SAVE_FAILED = "COULD NOT SAVE"

/** Message under the reminder row; null = nothing to say (Saved, or the habit is gone and the editor closes). */
internal fun reminderOutcomeMessage(o: ReminderOutcome): String? = when (o) {
    ReminderOutcome.Saved, ReminderOutcome.NotFound -> null
    ReminderOutcome.OutsideWaking -> MSG_OUTSIDE_WAKING
    ReminderOutcome.SaveFailed -> MSG_REMINDER_SAVE_FAILED
}

private const val DAY_MINUTES = 1440

/** [minute] moved by [delta] minutes, wrapping around midnight; an out-of-range input is clamped to 0..1439 first. */
internal fun stepReminder(minute: Int, delta: Int): Int =
    Math.floorMod(minute.coerceIn(0, DAY_MINUTES - 1).toLong() + delta, DAY_MINUTES.toLong()).toInt()

/** `HH:MM` (24 h, zero-padded, Locale-independent); out-of-range input is clamped. */
internal fun formatReminder(minute: Int): String {
    val m = minute.coerceIn(0, DAY_MINUTES - 1)
    val h = m / 60
    val mm = m % 60
    return "${if (h < 10) "0" else ""}$h:${if (mm < 10) "0" else ""}$mm"
}

/** Time a reminder starts at when turned on: 09:00 if awake then, else the wake time (always inside waking hours). */
internal fun defaultReminderMinute(s: SleepSchedule): Int {
    val nine = 9 * 60
    return if (ReminderPlanner.insideWaking(nine, s)) nine else s.wake.hour * 60 + s.wake.minute
}

/** Top "could not save" line: only after this editor wrote something, and not doubled with a name message. */
internal fun showEditorSaveFailed(saveFailed: Boolean, wroteSinceOpen: Boolean, nameMessage: String?): Boolean =
    saveFailed && wroteSinceOpen && nameMessage == null

internal fun isWeekdayOn(mask: Int, dayIndex: Int): Boolean = dayIndex in 0..6 && (mask shr dayIndex) and 1 == 1

/** The month grid may be paged this many years either side of today's month. */
internal const val MONTH_RANGE_YEARS = 10

private val MIN_INDEX = Year.MIN_VALUE.toLong() * 12
private val MAX_INDEX = Year.MAX_VALUE.toLong() * 12 + 11

/** Months since year 0 (January = 0); round-trips with [monthOfIndex]. */
internal fun monthIndex(ym: YearMonth): Long = ym.year.toLong() * 12 + (ym.monthValue - 1)

internal fun monthOfIndex(index: Long): YearMonth {
    val i = index.coerceIn(MIN_INDEX, MAX_INDEX)
    return YearMonth.of(Math.floorDiv(i, 12L).toInt(), Math.floorMod(i, 12L).toInt() + 1)
}

/** [target] clamped to today's month +- [MONTH_RANGE_YEARS] years. Never throws. */
internal fun clampMonth(target: YearMonth, today: YearMonth): YearMonth {
    val t = monthIndex(today)
    val span = MONTH_RANGE_YEARS * 12L
    return monthOfIndex(monthIndex(target).coerceIn(t - span, t + span))
}

/** [current] moved by [delta] months, clamped like [clampMonth]. */
internal fun shiftMonth(current: YearMonth, delta: Int, today: YearMonth): YearMonth =
    clampMonth(monthOfIndex(monthIndex(clampMonth(current, today)) + delta), today)

internal fun canShiftMonth(current: YearMonth, delta: Int, today: YearMonth): Boolean =
    shiftMonth(current, delta, today) != clampMonth(current, today)

/** Empty cells before the 1st in a Monday-first grid (0 when the month starts on a Monday). */
internal fun leadingBlanks(ym: YearMonth): Int = ym.atDay(1).dayOfWeek.ordinal

/** Cells laid out in weeks of 7 (Mon..Sun); null = empty slot before the 1st / after the last day. */
internal fun <T> weekRows(cells: List<T>, blanks: Int): List<List<T?>> {
    val padded: List<T?> = List(blanks.coerceIn(0, 6)) { null } + cells
    return padded.chunked(7).map { w -> w + List(7 - w.size) { null } }
}

/** Epoch day of a cell's day in [ym]; null if the day is not in that month. */
internal fun cellEpochDay(ym: YearMonth, dayOfMonth: Int): Long? =
    if (dayOfMonth in 1..ym.lengthOfMonth()) ym.atDay(dayOfMonth).toEpochDay() else null

/** `DECEMBER 2026`; English, locale-independent. */
internal fun monthTitle(ym: YearMonth): String = "${ym.month.name} ${ym.year}"

/** TalkBack label for one grid cell, e.g. `December 5, done`. */
internal fun cellDescription(ym: YearMonth, cell: MonthCell): String {
    val month = ym.month.getDisplayName(JavaTextStyle.FULL, Locale.ENGLISH)
    val state = when {
        cell.isFuture -> "future"
        cell.done -> "done"
        cell.scheduled -> "not done"
        else -> "not scheduled"
    }
    return "$month ${cell.dayOfMonth}, $state"
}

/** Caps typed input to [HabitMath.MAX_NAME] chars without splitting a surrogate pair. */
internal fun capNameInput(s: String): String {
    if (s.length <= HabitMath.MAX_NAME) return s
    var end = HabitMath.MAX_NAME
    if (s[end - 1].isHighSurrogate()) end--
    return s.substring(0, end)
}

internal val WEEKDAY_LETTERS = listOf("M", "T", "W", "T", "F", "S", "S")

private fun weekdayName(i: Int) = DayOfWeek.entries[i].getDisplayName(JavaTextStyle.FULL, Locale.ENGLISH)

// ---------------------------------------------------------------------------------------------
// Screen
// ---------------------------------------------------------------------------------------------

/** What the editor can do; all writes go through the home ViewModel. */
class HabitEditorActions(
    val add: (name: String, weekdays: Int, onResult: (AddOutcome) -> Unit) -> Unit,
    val rename: (id: String, name: String, onResult: (RenameOutcome) -> Unit) -> Unit,
    val delete: (id: String) -> Unit,
    val move: (id: String, delta: Int) -> Unit,
    val setWeekdays: (id: String, mask: Int) -> Unit,
    val setReminder: (id: String, minute: Int?, onResult: (ReminderOutcome) -> Unit) -> Unit,
    val toggleDay: (id: String, epochDay: Long) -> Unit,
)

/**
 * Full-screen habit editor. Add mode: name + weekdays, SAVE adds. Edit mode: weekdays, order and
 * month-grid taps apply immediately; the name applies on SAVE (Back discards only a name edit);
 * DELETE asks first. [habits] drives redraws ([habitById] is a snapshot); in edit mode the screen
 * closes itself if the habit disappears.
 */
@Composable
fun HabitEditorScreen(
    route: HabitEditorRoute,
    habits: List<HabitRow>,
    habitsLoaded: Boolean,
    habitById: (String) -> Habit?,
    today: LocalDate,
    saveFailed: Boolean,
    schedule: SleepSchedule,
    actions: HabitEditorActions,
    onClose: () -> Unit,
) {
    val p = LocalPalette.current
    // Async results arriving after this screen left must not close or message a later screen.
    val alive = remember { booleanArrayOf(true) }
    DisposableEffect(Unit) { onDispose { alive[0] = false } }
    val editId = (route as? HabitEditorRoute.Edit)?.id
    val habit = remember(habits, editId) { editId?.let(habitById) }
    if (editId != null) {
        LaunchedEffect(habitsLoaded, habit == null) { if (habitsLoaded && habit == null) onClose() }
    }
    Column(
        Modifier.fillMaxSize().background(p.background).imePadding()
            .verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 16.dp),
    ) {
        Text(
            if (editId == null) "← NEW HABIT" else "← EDIT HABIT",
            style = MaterialTheme.typography.labelLarge,
            color = p.ink,
            modifier = Modifier.heightIn(min = 48.dp)
                .clickable(role = Role.Button, onClickLabel = "back", onClick = onClose)
                .wrapContentHeight(Alignment.CenterVertically),
        )
        when {
            editId == null -> EditorBody(null, habits, today, saveFailed, schedule, actions, onClose, alive)
            habit != null -> EditorBody(habit, habits, today, saveFailed, schedule, actions, onClose, alive)
            else -> Unit // loading, or gone (closing)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun EditorBody(
    habit: Habit?,
    habits: List<HabitRow>,
    today: LocalDate,
    saveFailed: Boolean,
    schedule: SleepSchedule,
    actions: HabitEditorActions,
    onClose: () -> Unit,
    alive: BooleanArray,
) {
    val p = LocalPalette.current
    val id = habit?.id
    var name by rememberSaveable { mutableStateOf(habit?.name ?: "") }
    // Add mode keeps the days locally; edit mode always shows the stored days (the store is the truth).
    var addMask by rememberSaveable { mutableIntStateOf(Habit.ALL_DAYS) }
    val mask = habit?.weekdays ?: addMask
    // The shared saveFailed flag may be stale from before this screen; only show it after an editor write.
    var wrote by rememberSaveable { mutableStateOf(false) }
    var nameMessage by rememberSaveable { mutableStateOf<String?>(null) }
    var dayMessage by rememberSaveable { mutableStateOf<String?>(null) }
    var reminderMessage by rememberSaveable { mutableStateOf<String?>(null) }
    val write: (() -> Unit) -> Unit = { w -> wrote = true; dayMessage = null; w() }
    var confirmDelete by rememberSaveable { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    BackHandler(enabled = confirmDelete) { confirmDelete = false }

    val save: () -> Unit = save@{
        if (saving) return@save
        nameMessage = null
        dayMessage = null
        if (id == null) {
            val chosen = mask
            saving = true
            actions.add(name, chosen) { o ->
                if (!alive[0]) return@add
                saving = false
                val msg = addOutcomeMessage(o)
                if (msg == null) onClose() else nameMessage = msg
            }
        } else {
            saving = true
            actions.rename(id, name) { o ->
                if (!alive[0]) return@rename
                saving = false
                val msg = renameOutcomeMessage(o)
                if (msg == null) onClose() else nameMessage = msg
            }
        }
    }

    if (showEditorSaveFailed(saveFailed, wrote, nameMessage)) {
        Spacer(Modifier.height(8.dp))
        Text(
            MSG_SAVE_FAILED,
            style = MaterialTheme.typography.labelMedium,
            color = p.ink,
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        )
    }

    Section("NAME")
    val body = MaterialTheme.typography.bodyLarge.copy(color = p.ink)
    BasicTextField(
        value = name,
        onValueChange = { name = capNameInput(it); nameMessage = null },
        singleLine = true,
        textStyle = body,
        cursorBrush = SolidColor(p.ink),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { save() }),
        modifier = Modifier.fillMaxWidth().semantics { contentDescription = "habit name" },
        decorationBox = { inner ->
            Box(Modifier.heightIn(min = 48.dp).border(1.dp, p.ink).padding(horizontal = 12.dp, vertical = 10.dp)) {
                if (name.isEmpty()) Text("habit name", style = body)
                inner()
            }
        },
    )
    Text(
        "${name.length}/${HabitMath.MAX_NAME}",
        style = MaterialTheme.typography.labelSmall,
        color = p.ink,
        modifier = Modifier.padding(top = 4.dp).clearAndSetSemantics {},
    )
    nameMessage?.let { Message(it) }

    Section("DAYS")
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        for (i in 0..6) {
            val on = isWeekdayOn(mask, i)
            val flip = {
                val next = toggleWeekdayMask(mask, i)
                if (next == null) {
                    dayMessage = MSG_LAST_DAY
                } else {
                    dayMessage = null
                    if (id == null) addMask = next else write { actions.setWeekdays(id, next) }
                }
            }
            Box(
                Modifier.weight(1f).heightIn(min = 48.dp).border(1.dp, p.ink).background(if (on) p.ink else p.background)
                    .clickable(role = Role.Checkbox, onClick = flip)
                    .clearAndSetSemantics {
                        contentDescription = weekdayName(i)
                        role = Role.Checkbox
                        toggleableState = ToggleableState(on)
                        stateDescription = if (on) "on" else "off"
                        onClick { flip(); true }
                    },
                contentAlignment = Alignment.Center,
            ) {
                Text(WEEKDAY_LETTERS[i], style = MaterialTheme.typography.titleMedium, color = if (on) p.background else p.ink)
            }
        }
    }
    dayMessage?.let { Message(it) }

    if (habit != null) {
        val hid = habit.id
        val setReminder: (Int?) -> Unit = { m ->
            wrote = true
            reminderMessage = null
            actions.setReminder(hid, m) { o -> if (alive[0]) reminderMessage = reminderOutcomeMessage(o) }
        }
        Section("REMINDER")
        ReminderRow(habit.reminderMinute, schedule, setReminder)
        reminderMessage?.let { Message(it) }

        val index = habits.indexOfFirst { it.id == id }
        Section("ORDER")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            EditorButton("MOVE UP", enabled = index > 0) { write { actions.move(hid, -1) } }
            EditorButton("MOVE DOWN", enabled = index in 0 until habits.size - 1) { write { actions.move(hid, 1) } }
        }

        Section("MONTH")
        MonthGrid(habit, today) { day -> write { actions.toggleDay(hid, day) } }
    }

    Spacer(Modifier.height(28.dp))
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        EditorButton(if (saving) "SAVING..." else "SAVE", enabled = !saving, filled = true, onClick = save)
        if (id != null && !confirmDelete) EditorButton("DELETE") { dayMessage = null; confirmDelete = true }
    }
    if (habit != null && confirmDelete) {
        val hid = habit.id
        Spacer(Modifier.height(16.dp))
        Text("DELETE \"${habit.name}\"?", style = MaterialTheme.typography.labelLarge, color = p.ink)
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            EditorButton("YES") { actions.delete(hid); onClose() }
            EditorButton("NO") { confirmDelete = false }
        }
    }
    Spacer(Modifier.height(24.dp))
}

/** OFF/ON toggle plus, when on, the `HH:MM` and -1h/-15m/+15m/+1h steppers; wraps on narrow widths. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ReminderRow(minute: Int?, schedule: SleepSchedule, onSet: (Int?) -> Unit) {
    val p = LocalPalette.current
    FlowRow(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            if (minute == null) "OFF" else formatReminder(minute),
            style = MaterialTheme.typography.titleMedium,
            color = p.ink,
            modifier = Modifier.heightIn(min = 48.dp).wrapContentHeight(Alignment.CenterVertically)
                .semantics { contentDescription = if (minute == null) "reminder off" else "reminder at ${formatReminder(minute)}" },
        )
        if (minute != null) {
            EditorButton("-1h") { onSet(stepReminder(minute, -60)) }
            EditorButton("-15m") { onSet(stepReminder(minute, -15)) }
            EditorButton("+15m") { onSet(stepReminder(minute, 15)) }
            EditorButton("+1h") { onSet(stepReminder(minute, 60)) }
        }
        EditorButton(if (minute == null) "TURN ON" else "TURN OFF", filled = minute == null) {
            onSet(if (minute == null) defaultReminderMinute(schedule) else null)
        }
    }
}

@Composable
private fun MonthGrid(habit: Habit, today: LocalDate, onToggle: (Long) -> Unit) {
    val p = LocalPalette.current
    val haptic = LocalHapticFeedback.current
    val todayMonth = YearMonth.from(today)
    var shownIndex by rememberSaveable { mutableStateOf(monthIndex(todayMonth)) }
    val shown = clampMonth(monthOfIndex(shownIndex), todayMonth)
    val drawn = habit
    val todayEpoch = today.toEpochDay()
    val cells = remember(drawn, shown, todayEpoch) {
        HabitMath.monthGrid(drawn, shown.year, shown.monthValue, todayEpoch)
    }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        NavButton("<", "previous month", canShiftMonth(shown, -1, todayMonth)) {
            shownIndex = monthIndex(shiftMonth(shown, -1, todayMonth))
        }
        Text(
            monthTitle(shown),
            style = MaterialTheme.typography.labelLarge,
            color = p.ink,
            textAlign = TextAlign.Center,
            modifier = Modifier.weight(1f).padding(horizontal = 4.dp).semantics { heading() },
        )
        NavButton(">", "next month", canShiftMonth(shown, 1, todayMonth)) {
            shownIndex = monthIndex(shiftMonth(shown, 1, todayMonth))
        }
    }
    Spacer(Modifier.height(8.dp))
    Row(Modifier.fillMaxWidth().clearAndSetSemantics {}, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        WEEKDAY_LETTERS.forEach {
            Text(it, style = MaterialTheme.typography.labelSmall, color = p.ink, textAlign = TextAlign.Center, modifier = Modifier.weight(1f))
        }
    }
    Spacer(Modifier.height(4.dp))
    weekRows(cells, leadingBlanks(shown)).forEach { week ->
        Row(Modifier.fillMaxWidth().padding(vertical = 1.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            week.forEach { cell ->
                if (cell == null) {
                    Spacer(Modifier.weight(1f).heightIn(min = CELL_HEIGHT))
                } else {
                    val day = cellEpochDay(shown, cell.dayOfMonth)
                    val toggle = {
                        if (day != null && !cell.isFuture) {
                            haptic.performHapticFeedback(if (cell.done) HapticFeedbackType.ToggleOff else HapticFeedbackType.ToggleOn)
                            onToggle(day)
                        }
                    }
                    DayCell(cell, isToday = day == todayEpoch, description = cellDescription(shown, cell), onClick = toggle, modifier = Modifier.weight(1f))
                }
            }
        }
    }
    Spacer(Modifier.height(6.dp))
    Text(
        "FILLED = DONE  BOX = MISSED  - = OFF DAY",
        style = MaterialTheme.typography.labelSmall,
        color = p.ink,
        modifier = Modifier.clearAndSetSemantics {},
    )
}

/** 48dp tall; 7 to a row (about 38dp wide at 280dp), so width relies on Compose touch-target expansion. */
private val CELL_HEIGHT = 48.dp

@Composable
private fun DayCell(cell: MonthCell, isToday: Boolean, description: String, onClick: () -> Unit, modifier: Modifier) {
    val p = LocalPalette.current
    val tappable = !cell.isFuture
    val faint = p.ink.copy(alpha = 0.4f)
    val textColor = when {
        cell.done -> p.background
        cell.isFuture -> faint
        else -> p.ink
    }
    Box(
        modifier.heightIn(min = CELL_HEIGHT)
            .drawBehind {
                val sw = 1.dp.toPx()
                val inset = sw / 2
                val topLeft = Offset(inset, inset)
                val boxSize = androidx.compose.ui.geometry.Size(size.width - sw, size.height - sw)
                when {
                    cell.done -> drawRect(p.ink)
                    cell.isFuture -> drawRect(
                        faint, topLeft, boxSize,
                        style = Stroke(sw, pathEffect = PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 3.dp.toPx()))),
                    )
                    cell.scheduled -> drawRect(p.ink, topLeft, boxSize, style = Stroke(sw))
                    else -> { // unscheduled, not done: a short dash under the number
                        val y = size.height - 8.dp.toPx()
                        drawLine(p.ink, Offset(size.width / 2 - 4.dp.toPx(), y), Offset(size.width / 2 + 4.dp.toPx(), y), sw)
                    }
                }
                if (isToday) {
                    val y = size.height - 3.dp.toPx()
                    val c = if (cell.done) p.background else p.ink
                    drawLine(c, Offset(size.width * 0.25f, y), Offset(size.width * 0.75f, y), 2.dp.toPx())
                }
            }
            .then(if (tappable) Modifier.clickable(role = Role.Checkbox, onClick = onClick) else Modifier)
            .clearAndSetSemantics {
                contentDescription = if (isToday) "$description, today" else description
                if (tappable) {
                    role = Role.Checkbox
                    toggleableState = ToggleableState(cell.done)
                    onClick(label = "toggle") { onClick(); true }
                } else {
                    disabled()
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Text(cell.dayOfMonth.toString(), style = MaterialTheme.typography.labelMedium, color = textColor, textAlign = TextAlign.Center)
    }
}

@Composable
private fun NavButton(label: String, description: String, enabled: Boolean, onClick: () -> Unit) {
    val p = LocalPalette.current
    Box(
        Modifier.width(48.dp).heightIn(min = 48.dp)
            .dashedIf(!enabled, p.ink)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .clearAndSetSemantics {
                contentDescription = description
                role = Role.Button
                if (enabled) onClick { onClick(); true } else disabled()
            },
        contentAlignment = Alignment.Center,
    ) {
        Text(label, style = MaterialTheme.typography.titleMedium, color = if (enabled) p.ink else p.ink.copy(alpha = 0.4f))
    }
}

@Composable
private fun EditorButton(label: String, enabled: Boolean = true, filled: Boolean = false, onClick: () -> Unit) {
    val p = LocalPalette.current
    val solid = filled && enabled
    Box(
        Modifier.heightIn(min = 48.dp).widthIn(min = 64.dp)
            .dashedIf(!enabled, p.ink)
            .background(if (solid) p.ink else Color.Transparent)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 14.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label,
            style = MaterialTheme.typography.labelLarge,
            color = when {
                solid -> p.background
                enabled -> p.ink
                else -> p.ink.copy(alpha = 0.4f)
            },
        )
    }
}

/** 1dp solid outline, or a dashed one when [dashed] (disabled controls). */
private fun Modifier.dashedIf(dashed: Boolean, ink: Color): Modifier =
    if (!dashed) border(1.dp, ink) else drawBehind {
        val sw = 1.dp.toPx()
        drawRect(
            ink.copy(alpha = 0.6f), Offset(sw / 2, sw / 2),
            androidx.compose.ui.geometry.Size(size.width - sw, size.height - sw),
            style = Stroke(sw, pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 4.dp.toPx()))),
        )
    }

@Composable
private fun Section(title: String) {
    val ink = LocalPalette.current.ink
    Spacer(Modifier.height(24.dp))
    Text(title, style = MaterialTheme.typography.labelLarge, color = ink, modifier = Modifier.semantics { heading() })
    Box(Modifier.fillMaxWidth().padding(top = 6.dp, bottom = 12.dp).height(1.dp).background(ink))
}

@Composable
private fun Message(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.labelMedium,
        color = LocalPalette.current.ink,
        modifier = Modifier.padding(top = 6.dp).semantics { liveRegion = LiveRegionMode.Polite },
    )
}
