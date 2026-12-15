package com.dumbbo.domain.moments

import com.dumbbo.domain.ReminderPlanner
import com.dumbbo.domain.SleepSchedule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlin.random.Random

class NudgePlannerTest {
    private val utc = ZoneId.of("UTC")
    private val normal = SleepSchedule(bedtime = LocalTime.of(23, 0), wake = LocalTime.of(6, 30))
    private fun at(y: Int, m: Int, d: Int, h: Int, min: Int, zone: ZoneId = utc) = ZonedDateTime.of(y, m, d, h, min, 0, 0, zone)
    private fun minuteOf(t: ZonedDateTime) = t.hour * 60 + t.minute

    @Test fun candidatesStayOffWakeAndBedtimeEdges() {
        val c = NudgePlanner.candidateMinutes(normal)
        assertEquals(7 * 60, c.min()) // wake 06:30 + 30
        assertEquals(22 * 60 + 29, c.max()) // +30 min must still be before bedtime 23:00
        assertTrue(c.all { ReminderPlanner.insideWaking(it, normal) })
    }

    @Test fun wakeEdgeAndBedtimeEdgeNeverChosenOverManySeeds() {
        repeat(300) { seed ->
            val m = NudgePlanner.minuteFor(normal, Random(seed))!!
            assertTrue("$m", m in (7 * 60)..(22 * 60 + 30))
        }
    }

    @Test fun scheduleCrossingMidnightForWaking() {
        // Sleeps 01:00-09:00; awake across midnight. 23:45 is fine (00:15 margin is still awake), 00:45 is not.
        val s = SleepSchedule(bedtime = LocalTime.of(1, 0), wake = LocalTime.of(9, 0))
        val c = NudgePlanner.candidateMinutes(s)
        assertTrue(23 * 60 + 45 in c)
        assertTrue(15 in c) // 00:15: both 23:45 and 00:45 are awake
        assertFalse(30 in c) // 00:30 + 30 min = 01:00 is bedtime
        assertFalse(45 in c)
        assertEquals(9 * 60 + 30, c.filter { it >= 9 * 60 }.min())
        assertTrue(c.none { it in 30..(9 * 60 + 29) })
    }

    @Test fun equalBedtimeAndWakeUsesDaytime() {
        val s = SleepSchedule(LocalTime.of(7, 0), LocalTime.of(7, 0))
        val c = NudgePlanner.candidateMinutes(s)
        assertEquals(8 * 60, c.min())
        assertEquals(22 * 60 - 1, c.max())
    }

    @Test fun sameSeedSameTimeDifferentDaysDiffer() {
        val now = at(2026, 12, 15, 5, 0)
        val a = NudgePlanner.next(now, normal, { NudgePlanner.seededFor(it) }, null)
        val b = NudgePlanner.next(now, normal, { NudgePlanner.seededFor(it) }, null)
        assertEquals(a, b)
        val times = (0L..20L).map { minuteOf(NudgePlanner.next(now.plusDays(it), normal, { d -> NudgePlanner.seededFor(d) }, null)!!) }
        assertTrue("not clustered on one minute", times.toSet().size > 10)
    }

    @Test fun rearmLaterTheSameDayKeepsTheSlot() {
        val early = NudgePlanner.next(at(2026, 12, 15, 5, 0), normal, { NudgePlanner.seededFor(it) }, null)!!
        val later = NudgePlanner.next(at(2026, 12, 15, 5, 30), normal, { NudgePlanner.seededFor(it) }, null)!!
        assertEquals(early, later)
    }

    @Test fun todaysSlotPassedGoesToTomorrow() {
        val slot = NudgePlanner.next(at(2026, 12, 15, 0, 5), normal, { NudgePlanner.seededFor(it) }, null)!!
        assertEquals(LocalDate.of(2026, 12, 15), slot.toLocalDate())
        val after = NudgePlanner.next(slot.plusMinutes(1), normal, { NudgePlanner.seededFor(it) }, null)!!
        assertEquals(LocalDate.of(2026, 12, 16), after.toLocalDate())
        assertTrue(after.isAfter(slot))
    }

    @Test fun alreadyNudgedOrPostedTodaySkipsToTomorrow() {
        val now = at(2026, 12, 15, 5, 0)
        val today = now.toLocalDate().toEpochDay()
        val n = NudgePlanner.next(now, normal, { NudgePlanner.seededFor(it) }, today)!!
        assertEquals(LocalDate.of(2026, 12, 16), n.toLocalDate())
        // a last day in the future skips more days; none left within 3 days gives null
        assertNull(NudgePlanner.next(now, normal, { NudgePlanner.seededFor(it) }, today + 5))
    }

    @Test fun neverReturnsNowOrEarlier() {
        repeat(200) { s ->
            val now = at(2026, 12, 15, (s % 24), (s * 7) % 60)
            val n = NudgePlanner.next(now, normal, Random(s), null)!!
            assertTrue(n.isAfter(now))
            assertTrue(minuteOf(n) in (7 * 60)..(22 * 60 + 30))
        }
    }

    @Test fun deterministicWithInjectedRandom() {
        val now = at(2026, 12, 15, 5, 0)
        assertEquals(NudgePlanner.next(now, normal, Random(42), null), NudgePlanner.next(now, normal, Random(42), null))
    }

    @Test fun dstSpringForwardDayStaysAwakeAndAhead() {
        val ny = ZoneId.of("America/New_York") // 2026-03-08 02:00 -> 03:00
        val s = SleepSchedule(bedtime = LocalTime.of(23, 0), wake = LocalTime.of(1, 0)) // awake 01:00-23:00, spans the gap
        repeat(200) { seed ->
            val now = at(2026, 3, 8, 0, 10, ny)
            val n = NudgePlanner.next(now, s, Random(seed), null)
            assertNotNull(n)
            assertTrue(n!!.isAfter(now))
            assertEquals(ny, n.zone)
            // lands on a real local time that is not inside the skipped hour
            assertNotEquals(2, n.hour)
        }
    }

    @Test fun dstFallBackDayGivesOneSlot() {
        val ny = ZoneId.of("America/New_York") // 2026-11-01 02:00 -> 01:00
        val now = at(2026, 11, 1, 0, 10, ny)
        val n = NudgePlanner.next(now, normal, { NudgePlanner.seededFor(it) }, null)!!
        assertEquals(LocalDate.of(2026, 11, 1), n.toLocalDate())
        val after = NudgePlanner.next(n.plusMinutes(1), normal, { NudgePlanner.seededFor(it) }, null)!!
        assertEquals(LocalDate.of(2026, 11, 2), after.toLocalDate())
    }

    @Test fun noCandidatesGivesNull() {
        // awake for only 20 minutes: margins leave nothing
        val s = SleepSchedule(bedtime = LocalTime.of(12, 20), wake = LocalTime.of(12, 0)) // asleep 12:20-12:00 next day... awake 12:00-12:20
        assertNull(NudgePlanner.next(at(2026, 12, 15, 5, 0), s, Random(1), null))
    }
}
