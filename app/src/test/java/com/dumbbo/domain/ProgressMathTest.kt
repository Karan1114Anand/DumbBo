package com.dumbbo.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ProgressMathTest {
    private fun np(
        dur: Long = 60_000, pos: Long = 10_000, at: Long = 1_000,
        speed: Float = 1f, playing: Boolean = true,
    ) = NowPlaying("t", "a", dur, pos, at, speed, playing, true, true, true)

    @Test fun seekToFraction_mapsAndClamps() {
        assertEquals(30_000L, ProgressMath.seekToFraction(np(), 0.5f))
        assertEquals(0L, ProgressMath.seekToFraction(np(), -3f))
        assertEquals(60_000L, ProgressMath.seekToFraction(np(), 9f))
    }
    @Test fun seekToFraction_unknownDurationOrNaN_isNull() {
        assertNull(ProgressMath.seekToFraction(np(dur = 0), 0.5f))
        assertNull(ProgressMath.seekToFraction(np(), Float.NaN))
    }
    @Test fun positionNow_playing_extrapolatesBySpeed() =
        assertEquals(15_000L, ProgressMath.positionNow(np(), 6_000))
    @Test fun positionNow_speed2x() =
        assertEquals(20_000L, ProgressMath.positionNow(np(speed = 2f), 6_000))
    @Test fun positionNow_paused_doesNotAdvance() =
        assertEquals(10_000L, ProgressMath.positionNow(np(playing = false), 6_000))
    @Test fun positionNow_clampsToDuration() =
        assertEquals(60_000L, ProgressMath.positionNow(np(), 500_000))
    @Test fun positionNow_clampsToZero() =
        assertEquals(0L, ProgressMath.positionNow(np(pos = -5_000, playing = false), 6_000))
    @Test fun positionNow_unknownDuration_doesNotClampAbove() {
        assertEquals(510_000L, ProgressMath.positionNow(np(dur = -1), 501_000))
        assertEquals(510_000L, ProgressMath.positionNow(np(dur = 0), 501_000))
    }
    @Test fun fraction_known_isPositionOverDuration() =
        assertEquals(0.25f, ProgressMath.fraction(np(), 6_000)!!, 0.0001f)
    @Test fun fraction_unknownDuration_isNull() =
        assertNull(ProgressMath.fraction(np(dur = 0), 6_000))
    @Test fun seekTarget_plus15_clampsToDuration() =
        assertEquals(60_000L, ProgressMath.seekTarget(np(pos = 55_000, playing = false), 6_000, 15_000))
    @Test fun seekTarget_minus15_clampsToZero() =
        assertEquals(0L, ProgressMath.seekTarget(np(pos = 5_000, playing = false), 6_000, -15_000))
    @Test fun seekTarget_unknownDuration_minus15ClampsToZero_plusAllowed() {
        val n = np(dur = 0, pos = 5_000, playing = false)
        assertEquals(0L, ProgressMath.seekTarget(n, 6_000, -15_000))
        assertEquals(20_000L, ProgressMath.seekTarget(n, 6_000, 15_000))
    }
    @Test fun clock_formats() {
        assertEquals("0:00", ProgressMath.clock(0))
        assertEquals("1:05", ProgressMath.clock(65_000))
        assertEquals("1:02:05", ProgressMath.clock(3_725_000))
        assertEquals("0:00", ProgressMath.clock(-10))
    }

    @Test fun clock_isLocaleIndependent() {
        val old = java.util.Locale.getDefault()
        try {
            java.util.Locale.setDefault(java.util.Locale("ar"))
            assertEquals("1:05", ProgressMath.clock(65_000))
            assertEquals("1:02:05", ProgressMath.clock(3_725_000))
        } finally { java.util.Locale.setDefault(old) }
    }
    @Test fun positionNow_hugeSpeed_knownDuration_clampsToDuration() {
        assertEquals(60_000L, ProgressMath.positionNow(np(speed = Float.MAX_VALUE), Long.MAX_VALUE))
        assertEquals(60_000L, ProgressMath.positionNow(np(speed = Float.POSITIVE_INFINITY), 6_000))
    }
    @Test fun positionNow_nanSpeed_noExtrapolation() =
        assertEquals(10_000L, ProgressMath.positionNow(np(speed = Float.NaN), 6_000))
    @Test fun seekTarget_extremeDeltas_saturate() {
        val n = np(playing = false)
        assertEquals(60_000L, ProgressMath.seekTarget(n, 6_000, Long.MAX_VALUE))
        assertEquals(0L, ProgressMath.seekTarget(n, 6_000, Long.MIN_VALUE))
    }
}
