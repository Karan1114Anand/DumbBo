package com.dumbbo.domain

import java.time.LocalTime
import java.time.ZonedDateTime

object ReminderPlanner {
    /**
     * True if [minute] (since local midnight) is awake under [s]. Mirrors PresenceResolver: sleep is
     * [bedtime, wake), crossing midnight when bedtime > wake; bedtime == wake means always awake.
     */
    fun insideWaking(minute: Int, s: SleepSchedule): Boolean {
        if (minute !in 0..1439) return false
        val t = LocalTime.of(minute / 60, minute % 60)
        val asleep = when {
            s.bedtime == s.wake -> false
            s.bedtime < s.wake -> t >= s.bedtime && t < s.wake
            else -> t >= s.bedtime || t < s.wake
        }
        return !asleep
    }

    /** Next instant strictly after [now] on a scheduled weekday at the reminder minute, or null. */
    fun nextTrigger(h: Habit, now: ZonedDateTime, schedule: SleepSchedule): ZonedDateTime? {
        val m = h.reminderMinute ?: return null
        if (!insideWaking(m, schedule)) return null
        val time = LocalTime.of(m / 60, m % 60)
        val first = now.toLocalDate()
        for (i in 0L..7L) {
            val date = first.plusDays(i)
            if (!HabitMath.isScheduled(h, date.toEpochDay())) continue
            // ZonedDateTime.of resolves a DST gap forward and an overlap to the earlier offset.
            val c = ZonedDateTime.of(date, time, now.zone)
            if (c.isAfter(now)) return c
        }
        return null
    }

    /** Habit exists, has a reminder, is scheduled on [today] (epoch day) and is not done. */
    fun shouldFire(h: Habit?, today: Long): Boolean =
        h != null && h.reminderMinute != null && HabitMath.isScheduled(h, today) && today !in h.doneDays
}
