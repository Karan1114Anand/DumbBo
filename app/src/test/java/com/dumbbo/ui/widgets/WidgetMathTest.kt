package com.dumbbo.ui.widgets

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WidgetMathTest {
    @Test fun fitKeepsSmallSizes() {
        assertEquals(300 to 200, WidgetMath.fit(300, 200))
    }

    @Test fun fitScalesBigSizesUnderBudgetKeepingAspect() {
        val (w, h) = WidgetMath.fit(2400, 1200)
        assertTrue(WidgetMath.bytes(w, h) <= WidgetMath.MAX_BYTES)
        assertEquals(2.0, w.toDouble() / h, 0.02)
    }

    @Test fun fitHandlesBadInput() {
        val (w, h) = WidgetMath.fit(0, -5)
        assertTrue(w > 0 && h > 0)
    }

    @Test fun unitIsTheTighterRatio() {
        assertEquals(2f, WidgetMath.unit(640, 1000, 320f, 100f), 0.001f)
        assertEquals(1f, WidgetMath.unit(1000, 100, 320f, 100f), 0.001f)
    }

    @Test fun unitNeverZero() {
        assertTrue(WidgetMath.unit(0, 0, 320f, 100f) > 0f)
    }

    @Test fun nextMinuteDelayIsWithinAMinute() {
        assertEquals(WidgetMath.TICK_SLACK_MS + 1_000L, WidgetMath.msToNextMinute(59_000L))
        assertEquals(60_000L + WidgetMath.TICK_SLACK_MS, WidgetMath.msToNextMinute(0L))
        assertTrue(WidgetMath.msToNextMinute(123_456_789L) in 1L..(60_000L + WidgetMath.TICK_SLACK_MS))
    }

    @Test fun photoIndexRotatesHourlyAndStaysInRange() {
        val hour = 3_600_000L
        assertEquals(0, WidgetMath.photoIndex(0, 0))
        assertEquals(0, WidgetMath.photoIndex(5 * hour, 1))
        assertEquals(1, WidgetMath.photoIndex(hour, 3))
        assertEquals(0, WidgetMath.photoIndex(3 * hour, 3))
    }

    @Test fun tapPages() {
        assertEquals(0, WidgetKind.CLOCK.tapPage)
        assertEquals(1, WidgetKind.WALKMAN.tapPage)
        assertEquals(0, WidgetKind.PHOTO.tapPage)
        assertEquals(0, WidgetKind.STEPS.tapPage)
        assertTrue(WidgetKind.MOOD.opensMood)
        assertEquals(false, WidgetKind.CLOCK.opensMood)
    }

    @Test fun stepsStaleOnAnotherDay() {
        assertEquals(true, WidgetMath.stepsFresh(storedDay = 10, today = 10))
        assertEquals(false, WidgetMath.stepsFresh(storedDay = 9, today = 10))
    }

    @Test fun moodLabel() {
        assertEquals("MOOD", WidgetMath.moodLabel(null, false))
        assertEquals("MOOD ●", WidgetMath.moodLabel(null, true))
        assertEquals("HAPPY", WidgetMath.moodLabel(1.7, false))
    }

    @Test fun moodVisualBrighterWhenBetter() {
        assertTrue(WidgetMath.moodSaturation(4) > WidgetMath.moodSaturation(0))
        assertTrue(WidgetMath.moodAlpha(4) > WidgetMath.moodAlpha(0))
        assertEquals(WidgetMath.moodSaturation(2), WidgetMath.moodSaturation(9), 0f)
    }

    @Test fun pillLeftClampedInside() {
        assertEquals(0f, WidgetMath.pillLeft(0f, 320f, 36f), 0.001f)
        assertEquals(284f, WidgetMath.pillLeft(1f, 320f, 36f), 0.001f)
        assertEquals(142f, WidgetMath.pillLeft(0.5f, 320f, 36f), 0.001f)
    }

    @Test fun stripWidthHonoursMinimum() {
        assertEquals(212f, WidgetMath.stripWidth(240f), 0.001f)
        assertEquals(0.84f * 400f, WidgetMath.stripWidth(400f), 0.001f)
        assertEquals(150f, WidgetMath.stripWidth(150f), 0.001f)
    }

    @Test fun cassetteLines() {
        assertEquals(listOf("WALKMAN", "TAP TO SET UP"), WidgetMath.walkmanLines(WidgetMath.WalkKind.NO_ACCESS, "", ""))
        assertEquals(listOf("WALKMAN", "NOTHING PLAYING"), WidgetMath.walkmanLines(WidgetMath.WalkKind.IDLE, "", ""))
        assertEquals(listOf("SONG - BAND"), WidgetMath.walkmanLines(WidgetMath.WalkKind.ACTIVE, "song", "band"))
        assertEquals(listOf("UNKNOWN"), WidgetMath.walkmanLines(WidgetMath.WalkKind.ACTIVE, " ", ""))
    }

    private val count = com.dumbbo.domain.StepsResult.Count(1234)
    private val cachedCount = com.dumbbo.domain.StepsResult.Count(900)

    @Test fun mergeSteps_freshCountWins() = assertEquals(count, WidgetMath.mergeSteps(count, cachedCount))
    @Test fun mergeSteps_failedFallsBackToCachedCount() =
        assertEquals(cachedCount, WidgetMath.mergeSteps(com.dumbbo.domain.StepsResult.Failed, cachedCount))
    @Test fun mergeSteps_noPermissionIsShownAsIs() =
        assertEquals(com.dumbbo.domain.StepsResult.NeedsPermission, WidgetMath.mergeSteps(com.dumbbo.domain.StepsResult.NeedsPermission, cachedCount))
    @Test fun mergeSteps_nothingAtAllIsNull() = assertNull(WidgetMath.mergeSteps(null, null))
}
