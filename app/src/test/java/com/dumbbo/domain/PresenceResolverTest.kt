package com.dumbbo.domain

import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PresenceResolverTest {
    private val kolkata = ZoneId.of("Asia/Kolkata")
    private val s = SleepSchedule(LocalTime.of(23, 0), LocalTime.of(6, 30))

    private fun at(h: Int, m: Int, day: Int = 14, zone: ZoneId = kolkata) =
        ZonedDateTime.of(LocalDate.of(2026, 12, day), LocalTime.of(h, m), zone)

    @Test fun scheduled_atMidnight_isSleep() =
        assertEquals(Presence.SLEEP, PresenceResolver.scheduled(s, at(0, 0)))

    @Test fun scheduled_at0630_isAwake() =
        assertEquals(Presence.AWAKE, PresenceResolver.scheduled(s, at(6, 30)))

    @Test fun scheduled_at2259_isAwake() =
        assertEquals(Presence.AWAKE, PresenceResolver.scheduled(s, at(22, 59)))

    @Test fun scheduled_at2300_isSleep() =
        assertEquals(Presence.SLEEP, PresenceResolver.scheduled(s, at(23, 0)))

    @Test fun sameDaySchedule_works() {
        val d = SleepSchedule(LocalTime.of(1, 0), LocalTime.of(9, 0))
        assertEquals(Presence.SLEEP, PresenceResolver.scheduled(d, at(3, 0)))
        assertEquals(Presence.AWAKE, PresenceResolver.scheduled(d, at(10, 0)))
        assertEquals(Presence.AWAKE, PresenceResolver.scheduled(d, at(0, 30)))
    }

    @Test fun bedtimeEqualsWake_isAlwaysAwake() {
        val e = SleepSchedule(LocalTime.of(7, 0), LocalTime.of(7, 0))
        for (h in 0..23) assertEquals(Presence.AWAKE, PresenceResolver.scheduled(e, at(h, 0)))
        val now = at(7, 0)
        assertTrue(PresenceResolver.nextTransition(e, now).isAfter(now))
    }

    @Test fun manualSleepAt2000_holdsUntilNextTransition() {
        val m = ManualPresence(Presence.SLEEP, at(20, 0))
        assertEquals(Presence.SLEEP, PresenceResolver.resolve(s, m, at(22, 59)))
        assertEquals(Presence.AWAKE, PresenceResolver.resolve(s, m, at(6, 31, day = 15)))
    }

    @Test fun manualAwakeAt0100_holdsUntil0630() {
        val m = ManualPresence(Presence.AWAKE, at(1, 0))
        assertEquals(Presence.AWAKE, PresenceResolver.resolve(s, m, at(5, 0)))
        assertEquals(Presence.AWAKE, PresenceResolver.resolve(s, m, at(6, 31)))
        // after wake, schedule applies again; at 23:30 it is SLEEP
        assertEquals(Presence.SLEEP, PresenceResolver.resolve(s, m, at(23, 30)))
    }

    @Test fun dstZone_noCrash() {
        val ny = ZoneId.of("America/New_York")
        // 2026-03-08 spring forward (02:00 -> 03:00); 2026-11-01 fall back
        val gap = SleepSchedule(LocalTime.of(2, 30), LocalTime.of(6, 0))
        for (date in listOf(LocalDate.of(2026, 3, 7), LocalDate.of(2026, 3, 8), LocalDate.of(2026, 10, 31), LocalDate.of(2026, 11, 1))) {
            for (sched in listOf(s, gap)) {
                for (h in 0..23) {
                    val now = ZonedDateTime.of(date, LocalTime.of(h, 15), ny)
                    val next = PresenceResolver.nextTransition(sched, now)
                    assertTrue("$now -> $next", next.isAfter(now))
                    PresenceResolver.resolve(sched, ManualPresence(Presence.SLEEP, now), now.plusHours(1))
                }
            }
        }
    }
}
