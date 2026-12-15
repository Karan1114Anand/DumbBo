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

class CheckInPlannerTest {
    private val ny = ZoneId.of("America/New_York")
    private val sched = SleepSchedule(LocalTime.of(23, 0), LocalTime.of(6, 30))
    private fun z(y: Int, mo: Int, d: Int, h: Int, mi: Int, zone: ZoneId = ny) =
        ZonedDateTime.of(LocalDate.of(y, mo, d), LocalTime.of(h, mi), zone)
    private fun ms(t: ZonedDateTime) = t.toInstant().toEpochMilli()

    @Test fun firstSlotAtWake() =
        assertEquals(z(2026, 12, 15, 6, 30), CheckInPlanner.nextCheckIn(z(2026, 12, 15, 3, 0), sched))

    @Test fun wakeEdgeIsStrictlyAfter() =
        assertEquals(z(2026, 12, 15, 7, 30), CheckInPlanner.nextCheckIn(z(2026, 12, 15, 6, 30), sched))

    @Test fun lastSlotBeforeBedtime_thenNextWake() {
        assertEquals(z(2026, 12, 15, 22, 30), CheckInPlanner.nextCheckIn(z(2026, 12, 15, 22, 0), sched))
        assertEquals(z(2026, 12, 16, 6, 30), CheckInPlanner.nextCheckIn(z(2026, 12, 15, 22, 30), sched))
        assertEquals(z(2026, 12, 16, 6, 30), CheckInPlanner.nextCheckIn(z(2026, 12, 15, 23, 0), sched))
    }

    @Test fun bedtimeOnTheSlotIsExcluded() {
        val s = SleepSchedule(LocalTime.of(22, 30), LocalTime.of(6, 30))
        assertEquals(z(2026, 12, 16, 6, 30), CheckInPlanner.nextCheckIn(z(2026, 12, 15, 21, 40), s))
    }

    @Test fun overnightAwakeWindow() {
        // Awake 07:00 -> 01:00 next day (bedtime after midnight).
        val s = SleepSchedule(LocalTime.of(1, 0), LocalTime.of(7, 0))
        assertEquals(z(2026, 12, 16, 0, 0), CheckInPlanner.nextCheckIn(z(2026, 12, 15, 23, 15), s))
        assertEquals(z(2026, 12, 16, 7, 0), CheckInPlanner.nextCheckIn(z(2026, 12, 16, 0, 0), s))
        assertEquals(z(2026, 12, 16, 0, 0), CheckInPlanner.currentCheckInSlot(z(2026, 12, 16, 0, 30), s))
        assertNull(CheckInPlanner.currentCheckInSlot(z(2026, 12, 16, 3, 0), s))
    }

    @Test fun dstSpringForwardKeepsHourlySpacing() {
        // 2026-03-08 02:00 -> 03:00 in New York; wake 01:30 gives 01:30 then 03:30 (wall) since 02:30 does not exist.
        val s = SleepSchedule(LocalTime.of(10, 0), LocalTime.of(1, 30))
        val a = CheckInPlanner.nextCheckIn(z(2026, 3, 8, 1, 30), s)!!
        assertEquals(z(2026, 3, 8, 3, 30), a)
        assertEquals(3600_000L, ms(a) - ms(z(2026, 3, 8, 1, 30)))
    }

    @Test fun dstFallBackHasNoDuplicateInstants() {
        val s = SleepSchedule(LocalTime.of(10, 0), LocalTime.of(0, 30))
        var t = CheckInPlanner.nextCheckIn(z(2026, 11, 1, 0, 0), s)!!
        val seen = HashSet<Long>()
        repeat(8) { assertTrue(seen.add(ms(t))); t = CheckInPlanner.nextCheckIn(t, s)!! }
    }

    @Test fun water_everyNHoursFromWake() {
        assertEquals(z(2026, 12, 15, 8, 30), CheckInPlanner.nextWater(z(2026, 12, 15, 6, 30), sched, 2))
        assertEquals(z(2026, 12, 15, 10, 30), CheckInPlanner.nextWater(z(2026, 12, 15, 9, 0), sched, 2))
        assertEquals(z(2026, 12, 16, 6, 30), CheckInPlanner.nextWater(z(2026, 12, 15, 22, 30), sched, 2))
        assertEquals(z(2026, 12, 15, 9, 30), CheckInPlanner.nextWater(z(2026, 12, 15, 6, 30), sched, 3))
    }

    @Test fun lastDoneInTheFutureSkipsSlot() =
        assertEquals(
            z(2026, 12, 15, 10, 30),
            CheckInPlanner.nextWater(z(2026, 12, 15, 7, 0), sched, 2, ms(z(2026, 12, 15, 8, 40))),
        )

    @Test fun lateAnswerCountsOncePerSlot() {
        val last = ms(z(2026, 12, 15, 10, 10)) // answered the 09:30 slot late
        assertFalse(CheckInPlanner.isPendingCheckIn(z(2026, 12, 15, 10, 20), sched, last))
        assertTrue(CheckInPlanner.isPendingCheckIn(z(2026, 12, 15, 10, 30), sched, last))
        assertTrue(CheckInPlanner.isPendingCheckIn(z(2026, 12, 15, 10, 45), sched, null))
        assertFalse(CheckInPlanner.isPendingCheckIn(z(2026, 12, 15, 23, 30), sched, null))
    }

    @Test fun snooze() {
        assertEquals(z(2026, 12, 15, 12, 10), CheckInPlanner.snooze(z(2026, 12, 15, 12, 0), sched))
        assertEquals(z(2026, 12, 15, 22, 55), CheckInPlanner.snooze(z(2026, 12, 15, 22, 45), sched))
        assertNull(CheckInPlanner.snooze(z(2026, 12, 15, 22, 55), sched))
        assertNull(CheckInPlanner.snooze(z(2026, 12, 15, 23, 30), sched))
    }
}
