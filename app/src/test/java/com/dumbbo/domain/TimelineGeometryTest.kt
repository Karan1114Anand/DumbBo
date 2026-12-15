package com.dumbbo.domain

import com.dumbbo.domain.SegmentKind.ELAPSED
import com.dumbbo.domain.SegmentKind.REMAINING
import com.dumbbo.domain.SegmentKind.SLEEP
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TimelineGeometryTest {
    private val kolkata = ZoneId.of("Asia/Kolkata")
    private val ny = ZoneId.of("America/New_York")
    private val sched = SleepSchedule(LocalTime.of(23, 0), LocalTime.of(6, 30))
    private val eps = 1e-4f

    private fun at(h: Int, m: Int, zone: ZoneId = kolkata, date: LocalDate = LocalDate.of(2026, 12, 15)) =
        ZonedDateTime.of(date, LocalTime.of(h, m), zone)

    private fun f(h: Double) = (h / 24.0).toFloat()

    private fun assertSeg(s: Segment, kind: SegmentKind, start: Float, end: Float) {
        assertEquals(kind, s.kind)
        assertEquals(start, s.start, eps)
        assertEquals(end, s.end, eps)
    }

    private fun assertValid(t: Timeline) {
        assertEquals(0f, t.segments.first().start, 0f)
        assertEquals(1f, t.segments.last().end, 0f)
        t.segments.zipWithNext().forEach { (a, b) -> assertEquals(a.end, b.start, 0f) }
        t.segments.forEach { assertTrue(it.start < it.end && it.start >= 0f && it.end <= 1f) }
        assertTrue(t.now in 0f..1f)
    }

    @Test fun at1231_hasSleepThenElapsedThenRemainingThenSleep() {
        val t = TimelineGeometry.build(sched, at(12, 31))
        assertEquals(4, t.segments.size)
        assertSeg(t.segments[0], SLEEP, 0f, f(6.5))
        assertSeg(t.segments[1], ELAPSED, f(6.5), f(12.0 + 31 / 60.0))
        assertSeg(t.segments[2], REMAINING, f(12.0 + 31 / 60.0), f(23.0))
        assertSeg(t.segments[3], SLEEP, f(23.0), 1f)
        assertEquals(12.5167f / 24f, t.now, eps)
    }

    @Test fun segmentsCoverWholeDayContiguously() = assertValid(TimelineGeometry.build(sched, at(12, 31)))

    @Test fun at0200_nowInsideSleep_noElapsedWakingSegment() {
        val t = TimelineGeometry.build(sched, at(2, 0))
        assertEquals(3, t.segments.size)
        assertSeg(t.segments[0], SLEEP, 0f, f(6.5))
        assertSeg(t.segments[1], REMAINING, f(6.5), f(23.0))
        assertSeg(t.segments[2], SLEEP, f(23.0), 1f)
        assertTrue(t.now > t.segments[0].start && t.now < t.segments[0].end)
        assertValid(t)
    }

    @Test fun at2330_nowInsideSleep_allWakingElapsed() {
        val t = TimelineGeometry.build(sched, at(23, 30))
        assertEquals(3, t.segments.size)
        assertSeg(t.segments[0], SLEEP, 0f, f(6.5))
        assertSeg(t.segments[1], ELAPSED, f(6.5), f(23.0))
        assertSeg(t.segments[2], SLEEP, f(23.0), 1f)
        assertTrue(t.now > t.segments[2].start && t.now < t.segments[2].end)
        assertValid(t)
    }

    @Test fun bedtimeEqualsWake_hasNoSleepSegment() {
        val t = TimelineGeometry.build(SleepSchedule(LocalTime.of(22, 0), LocalTime.of(22, 0)), at(12, 0))
        assertEquals(listOf(ELAPSED, REMAINING), t.segments.map { it.kind })
        assertValid(t)
    }

    @Test fun sameDaySleepWindow_0100to0900_singleSleepSegment() {
        val t = TimelineGeometry.build(SleepSchedule(LocalTime.of(1, 0), LocalTime.of(9, 0)), at(12, 0))
        assertEquals(listOf(ELAPSED, SLEEP, ELAPSED, REMAINING), t.segments.map { it.kind })
        assertEquals(1, t.segments.count { it.kind == SLEEP })
        assertSeg(t.segments[1], SLEEP, f(1.0), f(9.0))
        assertValid(t)
    }

    @Test fun exactlyAtBedtime_nowAtBoundary_noZeroLengthSegments() {
        val t = TimelineGeometry.build(sched, at(23, 0))
        assertEquals(listOf(SLEEP, ELAPSED, SLEEP), t.segments.map { it.kind })
        assertEquals(f(23.0), t.now, eps)
        assertValid(t)
    }

    @Test fun exactlyAtMidnight_nowIsZero() {
        val t = TimelineGeometry.build(sched, at(0, 0))
        assertEquals(0f, t.now, 0f)
        assertEquals(listOf(SLEEP, REMAINING, SLEEP), t.segments.map { it.kind })
        assertValid(t)
    }

    @Test fun dstDay_newYork_springForward_fractionsStayWithin0And1AndCover() {
        val d = LocalDate.of(2027, 3, 14)
        val t = TimelineGeometry.build(sched, at(12, 0, ny, d))
        assertValid(t)
        // 23 h day: 06:30 wall clock is 5.5 real hours after midnight (gap at 02:00), 23:00 is 22 h.
        assertSeg(t.segments[0], SLEEP, 0f, 5.5f / 23f)
        assertSeg(t.segments.last(), SLEEP, 22f / 23f, 1f)
        assertEquals(11f / 23f, t.now, eps)
    }

    @Test fun dstDay_newYork_fallBack_25hDay() {
        val d = LocalDate.of(2026, 11, 1)
        val t = TimelineGeometry.build(sched, at(12, 0, ny, d))
        assertValid(t)
        // 25 h day: 06:30 is 7.5 real hours after midnight, 23:00 is 24 h.
        assertSeg(t.segments[0], SLEEP, 0f, 7.5f / 25f)
        assertSeg(t.segments.last(), SLEEP, 24f / 25f, 1f)
        assertEquals(13f / 25f, t.now, eps)
    }

    @Test fun reminderDotsSortedDedupedScheduledOnly() {
        val day = LocalDate.of(2026, 12, 15) // Tuesday, bit 1
        val hs = listOf(
            Habit("a", "A", emptySet(), reminderMinute = 18 * 60),
            Habit("b", "B", emptySet(), reminderMinute = 6 * 60),
            Habit("c", "C", emptySet(), reminderMinute = 18 * 60),
            Habit("d", "D", emptySet(), weekdays = 0b0000001, reminderMinute = 12 * 60), // Monday only
            Habit("e", "E", emptySet()), // no reminder
        )
        assertEquals(listOf(0.25f, 0.75f), TimelineGeometry.reminderDots(hs, day, kolkata))
    }

    @Test fun reminderDotsUseRealDayOnDst() {
        val day = LocalDate.of(2026, 3, 8) // NY spring forward, 23 h day
        val dots = TimelineGeometry.reminderDots(listOf(Habit("a", "A", emptySet(), reminderMinute = 12 * 60)), day, ny)
        assertEquals(11f / 23f, dots.single(), eps)
    }
}
