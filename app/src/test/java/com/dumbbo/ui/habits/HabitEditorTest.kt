package com.dumbbo.ui.habits

import com.dumbbo.domain.MonthCell
import com.dumbbo.domain.SleepSchedule
import com.dumbbo.ui.home.ReminderOutcome
import java.time.LocalTime
import com.dumbbo.ui.home.AddOutcome
import com.dumbbo.ui.home.RenameOutcome
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.YearMonth

class HabitEditorTest {
    private val dec26 = YearMonth.of(2026, 12)

    // ---- routes ----
    @Test fun routesRoundTrip() {
        assertNull(HabitEditorRoutes.encode(null))
        assertNull(HabitEditorRoutes.decode(null))
        listOf(HabitEditorRoute.Add, HabitEditorRoute.Edit("abc-123"), HabitEditorRoute.Edit("edit:x"), HabitEditorRoute.Edit("add")).forEach {
            assertEquals(it, HabitEditorRoutes.decode(HabitEditorRoutes.encode(it)))
        }
        assertNull(HabitEditorRoutes.decode("edit:"))
        assertNull(HabitEditorRoutes.decode("garbage"))
        assertNull(HabitEditorRoutes.decode(""))
    }

    // ---- messages ----
    @Test fun addMessages() {
        assertNull(addOutcomeMessage(AddOutcome.Added("x")))
        assertEquals("NAME IS EMPTY", addOutcomeMessage(AddOutcome.EmptyName))
        assertEquals("MAX 12 HABITS", addOutcomeMessage(AddOutcome.TooMany))
        assertEquals("COULD NOT SAVE - TRY AGAIN", addOutcomeMessage(AddOutcome.SaveFailed))
    }

    @Test fun renameMessages() {
        assertNull(renameOutcomeMessage(RenameOutcome.Renamed))
        assertNull(renameOutcomeMessage(RenameOutcome.NotFound))
        assertEquals("NAME IS EMPTY", renameOutcomeMessage(RenameOutcome.EmptyName))
        assertEquals("COULD NOT SAVE - TRY AGAIN", renameOutcomeMessage(RenameOutcome.SaveFailed))
    }

    @Test fun topSaveFailedOnlyAfterEditorWrite() {
        assertFalse(showEditorSaveFailed(saveFailed = true, wroteSinceOpen = false, nameMessage = null)) // stale from before
        assertTrue(showEditorSaveFailed(saveFailed = true, wroteSinceOpen = true, nameMessage = null))
        assertFalse(showEditorSaveFailed(saveFailed = false, wroteSinceOpen = true, nameMessage = null))
        assertFalse(showEditorSaveFailed(saveFailed = true, wroteSinceOpen = true, nameMessage = "NAME IS EMPTY"))
    }

    // ---- weekdays ----
    @Test fun weekdayToggleFlipsBit() {
        assertEquals(0b1111110, toggleWeekdayMask(0b1111111, 0))
        assertEquals(0b1111111, toggleWeekdayMask(0b1111110, 0))
        assertEquals(0b0111111, toggleWeekdayMask(0b1111111, 6))
    }

    @Test fun weekdayToggleCannotClearLast() {
        assertNull(toggleWeekdayMask(0b0000001, 0))
        assertNull(toggleWeekdayMask(0b1000000, 6))
        assertEquals(0b1000001, toggleWeekdayMask(0b1000000, 0))
    }

    @Test fun weekdayToggleBadIndexUnchanged() {
        assertEquals(0b0000101, toggleWeekdayMask(0b0000101, 7))
        assertEquals(0b0000101, toggleWeekdayMask(0b0000101, -1))
        assertFalse(isWeekdayOn(0b1111111, 7))
        assertTrue(isWeekdayOn(0b0000100, 2))
        assertFalse(isWeekdayOn(0b0000100, 1))
    }

    @Test fun toggleTwiceIsIdentityForEveryDay() {
        for (i in 0..6) assertEquals(0b1010101, toggleWeekdayMask(toggleWeekdayMask(0b1010101, i)!!, i))
    }

    // ---- month navigation ----
    @Test fun shiftMonthAcrossYear() {
        assertEquals(YearMonth.of(2027, 1), shiftMonth(dec26, 1, dec26))
        assertEquals(YearMonth.of(2026, 11), shiftMonth(dec26, -1, dec26))
        assertEquals(YearMonth.of(2025, 12), shiftMonth(dec26, -12, dec26))
    }

    @Test fun shiftMonthClampedToTenYears() {
        assertEquals(YearMonth.of(2036, 12), shiftMonth(dec26, 10_000, dec26))
        assertEquals(YearMonth.of(2016, 12), shiftMonth(dec26, -10_000, dec26))
        assertEquals(YearMonth.of(2036, 12), shiftMonth(dec26, Int.MAX_VALUE, dec26))
        assertEquals(YearMonth.of(2016, 12), shiftMonth(dec26, Int.MIN_VALUE, dec26))
        assertFalse(canShiftMonth(YearMonth.of(2036, 12), 1, dec26))
        assertTrue(canShiftMonth(YearMonth.of(2036, 12), -1, dec26))
        assertFalse(canShiftMonth(YearMonth.of(2016, 12), -1, dec26))
        assertTrue(canShiftMonth(dec26, 1, dec26))
    }

    @Test fun clampMonthOutOfRangeInputs() {
        assertEquals(YearMonth.of(2016, 12), clampMonth(YearMonth.of(1900, 3), dec26))
        assertEquals(YearMonth.of(2036, 12), clampMonth(YearMonth.of(3000, 3), dec26))
        assertEquals(YearMonth.of(2020, 5), clampMonth(YearMonth.of(2020, 5), dec26))
    }

    @Test fun monthIndexRoundTripsAndNeverThrows() {
        listOf(YearMonth.of(2026, 1), YearMonth.of(2026, 12), YearMonth.of(-5, 3), YearMonth.of(0, 1)).forEach {
            assertEquals(it, monthOfIndex(monthIndex(it)))
        }
        monthOfIndex(Long.MAX_VALUE); monthOfIndex(Long.MIN_VALUE)
        val extreme = YearMonth.of(java.time.Year.MAX_VALUE, 12)
        assertEquals(extreme, shiftMonth(extreme, 5, extreme))
        val low = YearMonth.of(java.time.Year.MIN_VALUE, 1)
        assertEquals(low, shiftMonth(low, -5, low))
    }

    @Test fun monthTitleIsUppercaseEnglish() {
        assertEquals("DECEMBER 2026", monthTitle(dec26))
        assertEquals("MAY 2025", monthTitle(YearMonth.of(2025, 5)))
    }

    // ---- grid layout ----
    @Test fun leadingBlanksMondayFirst() {
        assertEquals(1, leadingBlanks(dec26)) // 1 Dec 2026 is a Tuesday
        assertEquals(6, leadingBlanks(YearMonth.of(2026, 11))) // 1 Nov 2026 is a Sunday
        assertEquals(0, leadingBlanks(YearMonth.of(2026, 6))) // 1 Jun 2026 is a Monday
    }

    @Test fun weekRowsPadToFullWeeks() {
        val days = (1..31).toList()
        val rows = weekRows(days, 1)
        assertTrue(rows.all { it.size == 7 })
        assertEquals(5, rows.size)
        assertNull(rows[0][0]); assertEquals(1, rows[0][1])
        assertEquals(31, rows[4][3]); assertNull(rows[4][4])
        assertEquals(31, rows.flatten().count { it != null })
        // Feb 2021: starts Monday, 28 days = exactly 4 rows.
        assertEquals(4, weekRows((1..28).toList(), leadingBlanks(YearMonth.of(2021, 2))).size)
        assertEquals(6, weekRows((1..31).toList(), 6).size)
        assertEquals(weekRows(days, 6), weekRows(days, 99)) // clamped
    }

    @Test fun columnMatchesWeekdayBit() {
        // Day placed in column c must be weekday ordinal c (bit c in the mask).
        val ym = YearMonth.of(2026, 3)
        weekRows((1..ym.lengthOfMonth()).toList(), leadingBlanks(ym)).forEach { week ->
            week.forEachIndexed { col, d -> if (d != null) assertEquals(col, ym.atDay(d).dayOfWeek.ordinal) }
        }
    }

    @Test fun cellEpochDays() {
        assertEquals(LocalDate.of(2026, 12, 5).toEpochDay(), cellEpochDay(dec26, 5))
        assertEquals(LocalDate.of(2024, 2, 29).toEpochDay(), cellEpochDay(YearMonth.of(2024, 2), 29))
        assertNull(cellEpochDay(YearMonth.of(2026, 2), 29))
        assertNull(cellEpochDay(dec26, 0))
        assertNull(cellEpochDay(dec26, 32))
    }

    @Test fun cellDescriptions() {
        assertEquals("December 5, done", cellDescription(dec26, MonthCell(5, done = true, isFuture = false, scheduled = true)))
        assertEquals("December 5, not done", cellDescription(dec26, MonthCell(5, done = false, isFuture = false, scheduled = true)))
        assertEquals("December 5, not scheduled", cellDescription(dec26, MonthCell(5, done = false, isFuture = false, scheduled = false)))
        assertEquals("December 5, future", cellDescription(dec26, MonthCell(5, done = false, isFuture = true, scheduled = true)))
    }

    // ---- name input ----
    @Test fun nameInputCapped() {
        assertEquals("abc", capNameInput("abc"))
        assertEquals(30, capNameInput("x".repeat(50)).length)
        val emoji = "x".repeat(29) + "😀" // surrogate pair straddles the 30 limit
        assertEquals("x".repeat(29), capNameInput(emoji))
    }

    // ---- reminder helpers ----
    @Test fun stepReminder_wrapsBothWays() {
        assertEquals(555, stepReminder(540, 15))
        assertEquals(480, stepReminder(540, -60))
        assertEquals(0, stepReminder(1439, 1))
        assertEquals(1425, stepReminder(0, -15))
        assertEquals(1380, stepReminder(30, -90))
        assertEquals(60, stepReminder(1400, 100))
    }

    @Test fun stepReminder_clampsBadInput() {
        assertEquals(1439, stepReminder(5000, 0))
        assertEquals(0, stepReminder(-3, 0))
    }

    @Test fun formatReminder_zeroPadded() {
        assertEquals("00:00", formatReminder(0))
        assertEquals("09:05", formatReminder(545))
        assertEquals("23:59", formatReminder(1439))
        assertEquals("23:59", formatReminder(9999))
        assertEquals("00:00", formatReminder(-5))
    }

    @Test fun defaultReminderMinute_insideWakingElseWake() {
        val day = SleepSchedule(LocalTime.of(23, 0), LocalTime.of(6, 30))
        assertEquals(540, defaultReminderMinute(day))
        val lateRiser = SleepSchedule(LocalTime.of(2, 0), LocalTime.of(10, 0)) // asleep 02:00-10:00 -> 09:00 is asleep
        assertEquals(600, defaultReminderMinute(lateRiser))
    }

    @Test fun reminderMessages() {
        assertNull(reminderOutcomeMessage(ReminderOutcome.Saved))
        assertNull(reminderOutcomeMessage(ReminderOutcome.NotFound))
        assertEquals("OUTSIDE WAKING HOURS", reminderOutcomeMessage(ReminderOutcome.OutsideWaking))
        assertEquals("COULD NOT SAVE", reminderOutcomeMessage(ReminderOutcome.SaveFailed))
    }
}
