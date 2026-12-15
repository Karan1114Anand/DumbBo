package com.dumbbo.domain

import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReminderPlannerTest {
    private val ny = ZoneId.of("America/New_York")
    private val sched = SleepSchedule(LocalTime.of(23, 0), LocalTime.of(6, 30))
    private fun z(y: Int, mo: Int, d: Int, h: Int, mi: Int, zone: ZoneId = ny) =
        ZonedDateTime.of(LocalDate.of(y, mo, d), LocalTime.of(h, mi), zone)
    private fun habit(min: Int?, wd: Int = Habit.ALL_DAYS, done: Set<Long> = emptySet()) =
        Habit("a", "A", done, wd, min)

    @Test fun todayWhenStillAhead() =
        assertEquals(z(2026, 12, 15, 18, 0), ReminderPlanner.nextTrigger(habit(18 * 60), z(2026, 12, 15, 9, 0), sched))

    @Test fun tomorrowWhenPassedOrEqualNow() {
        assertEquals(z(2026, 12, 16, 18, 0), ReminderPlanner.nextTrigger(habit(18 * 60), z(2026, 12, 15, 19, 0), sched))
        assertEquals(z(2026, 12, 16, 18, 0), ReminderPlanner.nextTrigger(habit(18 * 60), z(2026, 12, 15, 18, 0), sched))
    }

    @Test fun skipsUnscheduledWeekday() {
        // Dec 15 2026 is Tuesday; only Friday (bit 4) scheduled -> Dec 18.
        assertEquals(z(2026, 12, 18, 8, 0), ReminderPlanner.nextTrigger(habit(8 * 60, 0b0010000), z(2026, 12, 15, 9, 0), sched))
        // Only Tuesday, already passed today -> next Tuesday.
        assertEquals(z(2026, 12, 22, 8, 0), ReminderPlanner.nextTrigger(habit(8 * 60, 0b0000010), z(2026, 12, 15, 9, 0), sched))
    }

    @Test fun nullWhenNoReminderOutsideWakingOrNoSchedule() {
        assertNull(ReminderPlanner.nextTrigger(habit(null), z(2026, 12, 15, 9, 0), sched))
        assertNull(ReminderPlanner.nextTrigger(habit(2 * 60), z(2026, 12, 15, 9, 0), sched))
        assertNull(ReminderPlanner.nextTrigger(habit(8 * 60, 0), z(2026, 12, 15, 9, 0), sched))
    }

    @Test fun springForwardDay() {
        // 2026-03-08 NY: 02:00 -> 03:00. 09:30 local is 8h30 of real time after midnight? still 09:30 local.
        val t = ReminderPlanner.nextTrigger(habit(9 * 60 + 30), z(2026, 3, 8, 1, 0), sched)!!
        assertEquals(z(2026, 3, 8, 9, 30), t)
        assertEquals(-4 * 3600, t.offset.totalSeconds)
        // A reminder inside the gap (waking window starting earlier) lands on the same date.
        val open = SleepSchedule(LocalTime.of(23, 0), LocalTime.of(1, 0))
        val g = ReminderPlanner.nextTrigger(habit(2 * 60 + 30), z(2026, 3, 8, 0, 10), open)!!
        assertEquals(LocalDate.of(2026, 3, 8), g.toLocalDate())
        assertTrue(g.isAfter(z(2026, 3, 8, 0, 10)))
    }

    @Test fun fallBackDay() {
        // 2026-11-01 NY: 02:00 EDT -> 01:00 EST. 09:00 is on EST.
        val t = ReminderPlanner.nextTrigger(habit(9 * 60), z(2026, 11, 1, 0, 30), sched)!!
        assertEquals(z(2026, 11, 1, 9, 0), t)
        assertEquals(-5 * 3600, t.offset.totalSeconds)
        // Day before: next trigger is the fall-back day at local 09:00.
        assertEquals(z(2026, 11, 1, 9, 0), ReminderPlanner.nextTrigger(habit(9 * 60), z(2026, 10, 31, 12, 0), sched))
    }

    @Test fun overnightWakingWindow() {
        // wake 20:00 > bedtime 04:00? waking = wake..bedtime wrapping: bed 04:00, wake 12:00 (sleep by day).
        val night = SleepSchedule(LocalTime.of(4, 0), LocalTime.of(12, 0))
        assertTrue(ReminderPlanner.insideWaking(23 * 60, night))
        assertTrue(ReminderPlanner.insideWaking(1 * 60, night))
        assertFalse(ReminderPlanner.insideWaking(4 * 60, night))
        assertFalse(ReminderPlanner.insideWaking(8 * 60, night))
        assertTrue(ReminderPlanner.insideWaking(12 * 60, night))
        assertEquals(z(2026, 12, 15, 1, 0), ReminderPlanner.nextTrigger(habit(60), z(2026, 12, 15, 0, 0), night))
        assertNull(ReminderPlanner.nextTrigger(habit(8 * 60), z(2026, 12, 15, 0, 0), night))
    }

    @Test fun insideWakingBoundariesAndNoSleep() {
        assertTrue(ReminderPlanner.insideWaking(6 * 60 + 30, sched))
        assertFalse(ReminderPlanner.insideWaking(23 * 60, sched))
        assertFalse(ReminderPlanner.insideWaking(3 * 60, sched))
        assertTrue(ReminderPlanner.insideWaking(3 * 60, SleepSchedule(LocalTime.of(7, 0), LocalTime.of(7, 0))))
        assertFalse(ReminderPlanner.insideWaking(-1, sched))
        assertFalse(ReminderPlanner.insideWaking(1440, sched))
    }

    @Test fun reminderAt2359() {
        val late = SleepSchedule(LocalTime.of(0, 30), LocalTime.of(7, 0))
        assertEquals(z(2026, 12, 15, 23, 59), ReminderPlanner.nextTrigger(habit(1439), z(2026, 12, 15, 23, 58), late))
        assertEquals(z(2026, 12, 16, 23, 59), ReminderPlanner.nextTrigger(habit(1439), z(2026, 12, 15, 23, 59), late))
        assertNull(ReminderPlanner.nextTrigger(habit(1439), z(2026, 12, 15, 9, 0), sched)) // 23:59 asleep under 23:00 bedtime
    }

    @Test fun shouldFireRules() {
        val today = LocalDate.of(2026, 12, 15).toEpochDay()
        assertTrue(ReminderPlanner.shouldFire(habit(480), today))
        assertFalse(ReminderPlanner.shouldFire(null, today))
        assertFalse(ReminderPlanner.shouldFire(habit(null), today))
        assertFalse(ReminderPlanner.shouldFire(habit(480, done = setOf(today)), today))
        assertTrue(ReminderPlanner.shouldFire(habit(480, done = setOf(today - 1)), today))
        assertFalse(ReminderPlanner.shouldFire(habit(480, wd = 0b0000001), today)) // Tuesday not scheduled
    }
}
