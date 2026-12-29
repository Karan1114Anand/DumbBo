package com.dumbbo.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UsagePlannerTest {
    private val day = 20_000L
    private val hour = 3_600_000L
    private fun opened(s: UsageState = UsageState(), d: Long = day) = UsagePlanner.record(s, d, "id-1")

    @Test fun firstRecordCreatesIdAndZeroDay() {
        val s = opened()
        assertEquals("id-1", s.installId)
        assertEquals(listOf(UsageDay(day, 0, 0)), s.days)
    }

    @Test fun idIsKeptAndDayRollsOver() {
        var s = UsagePlanner.record(opened(), day, "other", sent = 2)
        s = UsagePlanner.record(s, day + 1, "other", received = 3)
        assertEquals("id-1", s.installId)
        assertEquals(listOf(day to 2, day + 1 to 0), s.days.map { it.day to it.sent })
        assertEquals(3, s.days.last().received)
    }

    @Test fun countsClampToServerRange() {
        val s = UsagePlanner.record(opened(), day, "x", sent = Int.MAX_VALUE, received = -5)
        assertEquals(UsagePlanner.MAX_COUNT, s.days.single().sent)
        assertEquals(0, s.days.single().received)
    }

    @Test fun reportedPastDaysArePrunedAndTooOldDaysDropped() {
        var s = opened()
        s = UsagePlanner.markReported(s, s.days.single(), 0)
        assertEquals(listOf(day + 1), opened(s, day + 1).days.map { it.day })
        val unsent = opened()
        assertEquals(2, opened(unsent, day + UsagePlanner.KEEP_DAYS).days.size)
        assertEquals(1, opened(unsent, day + UsagePlanner.KEEP_DAYS + 1).days.size)
    }

    @Test fun newDayIsDueAtOnceThenThrottled() {
        var s = opened()
        assertEquals(1, UsagePlanner.due(s, day, 0).size)
        s = UsagePlanner.markReported(s, s.days.single(), 10 * hour)
        assertTrue(UsagePlanner.due(s, day, 20 * hour).isEmpty()) // nothing changed
        s = UsagePlanner.record(s, day, "x", sent = 1)
        assertTrue(UsagePlanner.due(s, day, 11 * hour).isEmpty())
        assertEquals(1, UsagePlanner.due(s, day, 14 * hour).size)
        assertEquals(1, UsagePlanner.due(s, day, 1 * hour).size) // clock went back
        // The next day has never been reported: no waiting.
        assertEquals(2, UsagePlanner.due(opened(s, day + 1), day + 1, 11 * hour).size)
    }

    @Test fun failureBacksOff() {
        val s = UsagePlanner.markFailed(opened(), 10 * hour)
        assertTrue(UsagePlanner.due(s, day, 10 * hour + 60_000).isEmpty())
        assertEquals(1, UsagePlanner.due(s, day, 11 * hour).size)
    }

    @Test fun recordDuringSendStaysDirty() {
        val s = opened()
        val inFlight = s.days.single()
        val later = UsagePlanner.record(s, day, "x", sent = 1)
        val done = UsagePlanner.markReported(later, inFlight, 0)
        assertEquals(1, UsagePlanner.due(done, day, 10 * hour).single().sent)
    }

    @Test fun codecRoundTripsAndSurvivesGarbage() {
        var s = UsagePlanner.record(opened(), day, "x", sent = 2, received = 4)
        s = UsagePlanner.markReported(s, s.days.single(), 5)
        s = UsagePlanner.markFailed(UsagePlanner.record(s, day + 1, "x"), 7)
        assertEquals(s, UsagePlanner.decode(UsagePlanner.encode(s)))
        assertEquals(UsageState(), UsagePlanner.decode(null))
        assertNull(UsagePlanner.decode("junk\nmore,junk").installId)
    }
}
