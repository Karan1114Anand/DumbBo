package com.dumbbo.domain.moments

import com.dumbbo.domain.ReminderPlanner
import com.dumbbo.domain.SleepSchedule
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZonedDateTime
import kotlin.random.Random

/** Picks the one random moment per day for the "Time for a Moment" reminder. Pure. */
object NudgePlanner {
    /** A nudge never lands closer than this to waking up or going to bed. */
    const val MARGIN_MINUTES = 30

    /** Used when bedtime == wake (no schedule): a nudge still stays in daytime. */
    private const val FALLBACK_FROM = 8 * 60
    private const val FALLBACK_TO = 22 * 60

    /** Minutes since midnight where a nudge may fire: awake now and [MARGIN_MINUTES] before and after. Wraps midnight. */
    fun candidateMinutes(schedule: SleepSchedule): List<Int> {
        if (schedule.bedtime == schedule.wake) return (FALLBACK_FROM until FALLBACK_TO).toList()
        return (0 until 1440).filter { m ->
            (-MARGIN_MINUTES..MARGIN_MINUTES step MARGIN_MINUTES).all { d ->
                ReminderPlanner.insideWaking(Math.floorMod(m + d, 1440), schedule)
            }
        }
    }

    /** Deterministic for a given [random]: callers seed it per day so a re-arm does not move the time. */
    fun minuteFor(schedule: SleepSchedule, random: Random): Int? =
        candidateMinutes(schedule).let { if (it.isEmpty()) null else it[random.nextInt(it.size)] }

    /**
     * The next nudge strictly after [now]: today's slot if it is still ahead, else tomorrow's (up to 3 days out).
     * Days up to [lastNudgeDay] (epoch day; a nudge was sent or the owner posted that day) are skipped.
     * [randomForDay] gets the epoch day and must return an equally seeded Random each time it is asked for that day.
     */
    fun next(now: ZonedDateTime, schedule: SleepSchedule, randomForDay: (Long) -> Random, lastNudgeDay: Long?): ZonedDateTime? {
        val today = now.toLocalDate()
        for (i in 0L..2L) {
            val date: LocalDate = today.plusDays(i)
            if (lastNudgeDay != null && date.toEpochDay() <= lastNudgeDay) continue
            val minute = minuteFor(schedule, randomForDay(date.toEpochDay())) ?: return null
            // ZonedDateTime.of moves a DST gap forward and takes the earlier offset in an overlap.
            val at = ZonedDateTime.of(date, LocalTime.of(minute / 60, minute % 60), now.zone)
            if (at.isAfter(now)) return at
        }
        return null
    }

    /** Overload for one fixed Random (tests, single use). */
    fun next(now: ZonedDateTime, schedule: SleepSchedule, random: Random, lastNudgeDay: Long?): ZonedDateTime? =
        next(now, schedule, { random }, lastNudgeDay)

    /** The per-day seeded Random the scheduler uses. */
    fun seededFor(epochDay: Long): Random = Random(epochDay * 6364136223846793005L + 1442695040888963407L)
}
