package com.dumbbo.domain

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class HabitMathTest {
    private val today = 20_000L
    private fun habit(vararg days: Long) = Habit("id", "Run", days.toSet())

    @Test fun streakCountsRunEndingToday() =
        assertEquals(3, HabitMath.streak(habit(today, today - 1, today - 2), today))

    @Test fun streakCountsRunEndingYesterdayWhenTodayNotDone() =
        assertEquals(2, HabitMath.streak(habit(today - 1, today - 2), today))

    @Test fun streakZeroWhenFullDayMissed() =
        assertEquals(0, HabitMath.streak(habit(today - 2, today - 3), today))

    @Test fun streakStopsAtGap() =
        assertEquals(1, HabitMath.streak(habit(today, today - 2), today))

    @Test fun streakZeroWhenEmpty() = assertEquals(0, HabitMath.streak(habit(), today))

    @Test fun dotsOldestToToday() {
        val dots = HabitMath.lastSevenDots(habit(today, today - 2, today - 6, today - 7), today)
        assertEquals(
            listOf(DotState.DONE, DotState.MISSED, DotState.MISSED, DotState.MISSED, DotState.DONE, DotState.MISSED, DotState.DONE),
            dots,
        )
    }

    // today = 20000 is a Friday; today-4 is Monday, today-5 Sunday, today-6 Saturday.
    private val monday = today - 4
    private val sunday = today - 5
    private val saturday = today - 6
    private val monToSat = 0b0111111
    private fun sched(weekdays: Int, vararg days: Long) = Habit("id", "Run", days.toSet(), weekdays)

    @Test fun isScheduledUsesWeekdayBits() {
        val h = sched(0b0000001)
        assertTrue(HabitMath.isScheduled(h, monday))
        assertFalse(HabitMath.isScheduled(h, today))
        assertTrue(HabitMath.isScheduled(sched(0b1000000), sunday))
    }

    @Test fun defaultWeekdaysAllDays() = assertEquals(0b1111111, habit().weekdays)

    @Test fun streakSkipsUnscheduledSunday() =
        // Mon-Sat schedule: Sat, (Sun off), Mon..Fri done -> run continues across Sunday
        assertEquals(6, HabitMath.streak(sched(monToSat, today, today - 1, today - 2, today - 3, monday, saturday), today))

    @Test fun streakUnscheduledDayDoesNotBreak() =
        assertEquals(2, HabitMath.streak(sched(monToSat, monday, saturday), monday))

    @Test fun streakBrokenByMissedScheduledDay() =
        assertEquals(1, HabitMath.streak(sched(monToSat, today, today - 2, saturday), today))

    @Test fun streakBonusDoneOnUnscheduledDayCounts() =
        assertEquals(3, HabitMath.streak(sched(monToSat, monday, sunday, saturday), monday))

    @Test fun streakTodayUnscheduledNotDoneKeepsRun() =
        // Sunday today, unscheduled, not done: run ending Saturday still counts
        assertEquals(2, HabitMath.streak(sched(monToSat, saturday, saturday - 1), sunday))

    @Test fun streakTodayScheduledNotDoneUsesPreviousScheduledDay() =
        assertEquals(2, HabitMath.streak(sched(monToSat, today - 1, today - 2, sunday), today))

    @Test fun streakMondayOnly() {
        val h = sched(0b0000001, monday, monday - 7, monday - 14)
        assertEquals(3, HabitMath.streak(h, today))
        assertEquals(3, HabitMath.streak(h, monday))
        assertEquals(1, HabitMath.streak(sched(0b0000001, monday, monday - 14), today))
    }

    @Test fun streakNoScheduleTerminates() =
        assertEquals(1, HabitMath.streak(sched(0, today - 100), today)) // no scheduled day to break it; bonus day counts

    @Test fun dotsOffForUnscheduledNotDone() {
        val dots = HabitMath.lastSevenDots(sched(monToSat, today, sunday), today)
        // days today-6..today = Sat, Sun, Mon, Tue, Wed, Thu, Fri
        assertEquals(
            listOf(DotState.MISSED, DotState.DONE, DotState.MISSED, DotState.MISSED, DotState.MISSED, DotState.MISSED, DotState.DONE),
            dots,
        )
        assertEquals(DotState.OFF, HabitMath.lastSevenDots(sched(monToSat), today)[1])
    }

    @Test fun toggleUnscheduledDayAllowed() {
        val h = sched(0b0000001)
        assertEquals(setOf(today), HabitMath.toggle(h, today, today).doneDays)
    }

    @Test fun monthGridFlagsScheduled() {
        val grid = HabitMath.monthGrid(sched(0b0000001), 2025, 3, 0L)
        // 2025-03-03 is a Monday, 2025-03-01 a Saturday
        assertTrue(grid[2].scheduled)
        assertFalse(grid[0].scheduled)
        assertEquals(5, grid.count { it.scheduled })
    }

    @Test fun toggleTwiceIsIdentity() {
        val h = habit(today - 1)
        assertEquals(h, HabitMath.toggle(HabitMath.toggle(h, today, today), today, today))
        assertEquals(h, HabitMath.toggle(HabitMath.toggle(h, today - 1, today), today - 1, today))
    }

    @Test fun toggleAddsAndRemoves() {
        val h = habit()
        assertEquals(setOf(today), HabitMath.toggle(h, today, today).doneDays)
        assertEquals(emptySet<Long>(), HabitMath.toggle(habit(today), today, today).doneDays)
    }

    @Test fun toggleFutureIgnored() {
        val h = habit(today)
        assertSame(h, HabitMath.toggle(h, today + 1, today))
    }

    private fun size(y: Int, m: Int) = HabitMath.monthGrid(habit(), y, m, 0L).size

    @Test fun monthGridSizes() {
        assertEquals(28, size(2025, 2))
        assertEquals(29, size(2024, 2))
        assertEquals(29, size(2000, 2))
        assertEquals(28, size(2100, 2))
        assertEquals(30, size(2025, 4))
        assertEquals(31, size(2025, 12))
    }

    @Test fun monthGridFlagsDoneAndFuture() {
        val d = { day: Int -> LocalDate.of(2025, 3, day).toEpochDay() }
        val grid = HabitMath.monthGrid(habit(d(1), d(10)), 2025, 3, d(10))
        assertEquals(31, grid.size)
        assertEquals(1, grid.first().dayOfMonth)
        assertEquals(31, grid.last().dayOfMonth)
        assertTrue(grid[0].done)
        assertFalse(grid[1].done)
        assertTrue(grid[9].done)
        assertFalse(grid[9].isFuture)
        assertTrue(grid[10].isFuture)
        assertEquals(21, grid.count { it.isFuture })
    }

    @Test fun monthGridAllFutureAndAllPast() {
        val past = HabitMath.monthGrid(habit(), 2025, 1, LocalDate.of(2025, 2, 1).toEpochDay())
        assertTrue(past.none { it.isFuture })
        val future = HabitMath.monthGrid(habit(), 2025, 3, LocalDate.of(2025, 2, 28).toEpochDay())
        assertTrue(future.all { it.isFuture })
    }

    @Test fun sanitizeTrims() = assertEquals("Read", HabitMath.sanitizeName("  Read  "))

    @Test fun sanitizeRemovesControlChars() =
        assertEquals("ab c", HabitMath.sanitizeName("a\u0000b\n c\t"))

    @Test fun sanitizeEmptyIsNull() {
        assertNull(HabitMath.sanitizeName(""))
        assertNull(HabitMath.sanitizeName("   "))
        assertNull(HabitMath.sanitizeName("\n\t\u0007"))
    }

    @Test fun sanitizeCutsTo30() {
        assertEquals(30, HabitMath.sanitizeName("x".repeat(50))!!.length)
        assertEquals("x".repeat(30), HabitMath.sanitizeName("x".repeat(30)))
    }

    @Test fun sanitizeKeepsCodecSeparators() =
        assertEquals("a|b,c", HabitMath.sanitizeName("a|b,c"))

    @Test fun sanitizeDoesNotSplitSurrogatePair() {
        val raw = "x".repeat(29) + "😀" + "tail"
        val out = HabitMath.sanitizeName(raw)!!
        assertEquals("x".repeat(29), out)
    }

    @Test fun sanitizeStripsZeroWidthOnlyToNull() =
        assertNull(HabitMath.sanitizeName("\u200B\u200C\u200D\uFEFF"))

    @Test fun sanitizeRemovesBidiOverride() =
        assertEquals("abc", HabitMath.sanitizeName("a\u202Eb\u202Ac"))

    @Test fun sanitizeRemovesLineAndParagraphSeparators() {
        assertEquals("ab", HabitMath.sanitizeName("a\u2028b\u2029"))
        assertNull(HabitMath.sanitizeName("\u2028\u2029"))
    }

    @Test fun sanitizeKeepsZwjInsideEmojiSequence() {
        val family = "\uD83D\uDC68\u200D\uD83D\uDC69\u200D\uD83D\uDC67"
        assertEquals(family, HabitMath.sanitizeName(family))
    }

    @Test fun sanitizeStripsZwjAtEdges() {
        assertEquals("a", HabitMath.sanitizeName("a\u200D"))
        assertEquals("a", HabitMath.sanitizeName("\u200Da"))
        assertEquals("a", HabitMath.sanitizeName("a\u200C"))
    }

    @Test fun sanitizeStripsZwjNextToWhitespaceOrFormat() {
        assertEquals("a b", HabitMath.sanitizeName("a\u200D b"))
        assertEquals("ab", HabitMath.sanitizeName("a\u200D\u200Db"))
        assertEquals("ab", HabitMath.sanitizeName("a\u200D\u200Bb"))
    }
}
