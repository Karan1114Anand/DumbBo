package com.dumbbo.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.UUID

class HabitReminderSchedulerTest {
    @Test fun requestCodesStableAndUniqueForTwelveIds() {
        val ids = (1..12).map { UUID.nameUUIDFromBytes("habit-$it".toByteArray()).toString() }
        val codes = ids.map { HabitReminderScheduler.requestCode(it) }
        assertEquals(12, codes.toSet().size)
        assertEquals(codes, ids.map { HabitReminderScheduler.requestCode(it) })
    }

    @Test fun planCancelsRemovedAndSchedulesDesired() {
        val p = HabitReminderScheduler.plan(setOf("a", "b"), mapOf("b" to 5L, "c" to 9L))
        assertEquals(setOf("a"), p.toCancel)
        assertEquals(mapOf("b" to 5L, "c" to 9L), p.toSchedule)
    }

    @Test fun planWithNothingDesiredCancelsAll() {
        val p = HabitReminderScheduler.plan(setOf("a", "b"), emptyMap())
        assertEquals(setOf("a", "b"), p.toCancel)
        assertTrue(p.toSchedule.isEmpty())
    }

    @Test fun planFromEmptySchedulesAll() {
        val p = HabitReminderScheduler.plan(emptySet(), mapOf("a" to 1L))
        assertTrue(p.toCancel.isEmpty())
        assertEquals(mapOf("a" to 1L), p.toSchedule)
    }
}

class HabitReminderShouldPostTest {
    private val sched = com.dumbbo.domain.SleepSchedule(java.time.LocalTime.of(23, 0), java.time.LocalTime.of(6, 30))
    private fun at(h: Int, m: Int) = java.time.ZonedDateTime.of(2026, 12, 15, h, m, 0, 0, java.time.ZoneId.of("UTC"))
    private val habit = com.dumbbo.domain.Habit("a", "A", emptySet(), reminderMinute = 12 * 60)

    @Test fun postsWhenAwake() = assertTrue(HabitReminderScheduler.shouldPost(habit, at(12, 0), sched))
    @Test fun skipsWhenAsleep() = assertEquals(false, HabitReminderScheduler.shouldPost(habit, at(2, 0), sched))
    @Test fun skipsWhenDone() {
        val done = habit.copy(doneDays = setOf(at(12, 0).toLocalDate().toEpochDay()))
        assertEquals(false, HabitReminderScheduler.shouldPost(done, at(12, 0), sched))
    }
    @Test fun notificationIdAboveModeIds() = assertTrue(HabitReminderScheduler.notificationId("x") >= 1000)
}
