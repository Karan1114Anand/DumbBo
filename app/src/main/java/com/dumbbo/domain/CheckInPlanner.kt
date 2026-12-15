package com.dumbbo.domain

import java.time.ZonedDateTime

/**
 * Pure planner for the hourly mood check-in and the water reminder. Slots are `wake + k * step hours`
 * (elapsed hours, so a DST day keeps real one-hour spacing) strictly before the bedtime that ends that
 * waking window. The window may cross midnight (bedtime <= wake means it ends the next day); bedtime == wake
 * is a 24 h window.
 */
object CheckInPlanner {
    const val SNOOZE_MINUTES = 10L

    /** Slots of the windows starting yesterday .. in 3 days, ascending. Yesterday's window can still be open. */
    private fun slots(now: ZonedDateTime, s: SleepSchedule, stepHours: Int): List<ZonedDateTime> {
        val step = stepHours.coerceAtLeast(1).toLong()
        val out = ArrayList<ZonedDateTime>()
        val first = now.toLocalDate().minusDays(1)
        for (i in 0L..4L) {
            val d = first.plusDays(i)
            val start = ZonedDateTime.of(d, s.wake, now.zone)
            val end = when {
                s.bedtime == s.wake -> ZonedDateTime.of(d.plusDays(1), s.wake, now.zone)
                s.bedtime > s.wake -> ZonedDateTime.of(d, s.bedtime, now.zone)
                else -> ZonedDateTime.of(d.plusDays(1), s.bedtime, now.zone)
            }
            var t = start
            var k = 0L
            while (t.isBefore(end)) {
                out += t
                k++
                t = start.plusHours(k * step)
            }
        }
        return out.sorted()
    }

    private fun next(now: ZonedDateTime, s: SleepSchedule, step: Int, lastMillis: Long?): ZonedDateTime? {
        val floor = maxOf(now.toInstant().toEpochMilli(), lastMillis ?: Long.MIN_VALUE)
        return slots(now, s, step).firstOrNull { it.toInstant().toEpochMilli() > floor }
    }

    /** The slot at or before [now] that is still open (latest one), or null outside waking hours. */
    private fun current(now: ZonedDateTime, s: SleepSchedule, step: Int): ZonedDateTime? {
        val all = slots(now, s, step)
        val cur = all.lastOrNull { !it.isAfter(now) } ?: return null
        // Outside waking hours the latest slot lies before the bedtime that already passed.
        return if (ReminderPlanner.insideWaking(now.hour * 60 + now.minute, s)) cur else null
    }

    /** Next hourly check-in strictly after [now] (and after the last answered one), or null (never in practice). */
    fun nextCheckIn(now: ZonedDateTime, s: SleepSchedule, lastCheckInMillis: Long? = null): ZonedDateTime? =
        next(now, s, 1, lastCheckInMillis)

    /** Next water slot every [intervalHours] from wake, strictly after [now] and after the last "done". */
    fun nextWater(now: ZonedDateTime, s: SleepSchedule, intervalHours: Int, lastDoneMillis: Long? = null): ZonedDateTime? =
        next(now, s, intervalHours, lastDoneMillis)

    /** Start of the hourly slot [now] belongs to, or null when asleep. */
    fun currentCheckInSlot(now: ZonedDateTime, s: SleepSchedule): ZonedDateTime? = current(now, s, 1)

    fun currentWaterSlot(now: ZonedDateTime, s: SleepSchedule, intervalHours: Int): ZonedDateTime? =
        current(now, s, intervalHours)

    /**
     * Dedupe: a check-in is due when [now] is inside an hourly slot and nothing was answered since that slot
     * began. An answer given late (still inside the slot) therefore counts once for that slot.
     */
    fun isPendingCheckIn(now: ZonedDateTime, s: SleepSchedule, lastCheckInMillis: Long?): Boolean {
        val slot = currentCheckInSlot(now, s) ?: return false
        return lastCheckInMillis == null || lastCheckInMillis < slot.toInstant().toEpochMilli()
    }

    fun isPendingWater(now: ZonedDateTime, s: SleepSchedule, intervalHours: Int, lastDoneMillis: Long?): Boolean {
        val slot = currentWaterSlot(now, s, intervalHours) ?: return false
        return lastDoneMillis == null || lastDoneMillis < slot.toInstant().toEpochMilli()
    }

    /** [minutes] from [now], or null when that moment is not inside waking hours (would pass bedtime). */
    fun snooze(now: ZonedDateTime, s: SleepSchedule, minutes: Long = SNOOZE_MINUTES): ZonedDateTime? {
        val t = now.plusMinutes(minutes)
        val inside = ReminderPlanner.insideWaking(t.hour * 60 + t.minute, s) &&
            ReminderPlanner.insideWaking(now.hour * 60 + now.minute, s)
        return if (inside) t else null
    }
}
