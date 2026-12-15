package com.dumbbo.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ReelAnimationTest {
    @Test fun playing_1000ms_adds40() = assertEquals(40f, ReelAnimation.advance(0f, 1000, true), 0.001f)
    @Test fun paused_returnsSameAngle() = assertEquals(42f, ReelAnimation.advance(42f, 1000, false), 0f)
    @Test fun wrapsAt360() = assertEquals(30f, ReelAnimation.advance(350f, 1000, true), 0.001f)
    @Test fun negativeDt_isIgnored() = assertEquals(10f, ReelAnimation.advance(10f, -500, true), 0f)
    @Test fun zeroDt_isSame() = assertEquals(10f, ReelAnimation.advance(10f, 0, true), 0f)
    @Test fun hugeDt_staysIn0Until360() {
        val r = ReelAnimation.advance(123f, Long.MAX_VALUE, true)
        assertTrue(r >= 0f && r < 360f)
    }
}
