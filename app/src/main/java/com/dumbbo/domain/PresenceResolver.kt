package com.dumbbo.domain

import java.time.ZonedDateTime

object PresenceResolver {
    /** Sleep window is [bedtime, wake); crosses midnight when bedtime > wake. bedtime == wake means always awake. */
    fun scheduled(s: SleepSchedule, now: ZonedDateTime): Presence {
        val t = now.toLocalTime()
        val asleep = when {
            s.bedtime == s.wake -> false
            s.bedtime < s.wake -> t >= s.bedtime && t < s.wake
            else -> t >= s.bedtime || t < s.wake
        }
        return if (asleep) Presence.SLEEP else Presence.AWAKE
    }

    /** First bedtime/wake boundary strictly after [after], in [after]'s zone. DST-safe. */
    fun nextTransition(s: SleepSchedule, after: ZonedDateTime): ZonedDateTime {
        val zone = after.zone
        val date = after.toLocalDate()
        var best: ZonedDateTime? = null
        // Today and tomorrow cover every case; a few extra days guard against DST oddities.
        for (offset in 0L..3L) {
            val d = date.plusDays(offset)
            for (time in listOf(s.bedtime, s.wake)) {
                val candidate = ZonedDateTime.of(d, time, zone)
                if (candidate.isAfter(after) && (best == null || candidate.isBefore(best))) best = candidate
            }
            if (best != null) break
        }
        return best ?: after.plusDays(1)
    }

    fun resolve(s: SleepSchedule, manual: ManualPresence?, now: ZonedDateTime): Presence {
        if (manual != null && now.isBefore(nextTransition(s, manual.setAt))) return manual.presence
        return scheduled(s, now)
    }
}
