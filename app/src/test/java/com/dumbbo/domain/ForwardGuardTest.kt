package com.dumbbo.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ForwardGuardTest {
    private val fwd = HomeAction.FORWARD_TO_ORIGINAL

    @Test fun forward_usable_neverForwarded_allows() {
        assertTrue(ForwardGuard.shouldForward(fwd, notificationsUsable = true, nowMillis = 1_000, lastForwardMillis = null))
    }

    @Test fun stayAction_denies() {
        assertFalse(ForwardGuard.shouldForward(HomeAction.STAY, true, 10_000, null))
    }

    @Test fun notificationsUnusable_denies() {
        assertFalse(ForwardGuard.shouldForward(fwd, notificationsUsable = false, nowMillis = 10_000, lastForwardMillis = null))
    }

    @Test fun recentForward_denies() {
        assertFalse(ForwardGuard.shouldForward(fwd, true, nowMillis = 10_499, lastForwardMillis = 10_000))
    }

    @Test fun exactly500msAfterLastForward_allows() {
        assertTrue(ForwardGuard.shouldForward(fwd, true, nowMillis = 10_500, lastForwardMillis = 10_000))
    }

    @Test fun longAfterLastForward_allows() {
        assertTrue(ForwardGuard.shouldForward(fwd, true, nowMillis = 60_000, lastForwardMillis = 10_000))
    }

    @Test fun decide_launch_whenAllowed() {
        assertEquals(ForwardGuard.Decision.LAUNCH, ForwardGuard.decide(fwd, true, 10_000, null))
    }

    @Test fun decide_duplicateInsideDebounce_isAlreadyForwarded() {
        assertEquals(ForwardGuard.Decision.ALREADY_FORWARDED, ForwardGuard.decide(fwd, true, 10_100, 10_000))
    }

    @Test fun decide_noNotification_orStay_isStay() {
        assertEquals(ForwardGuard.Decision.STAY, ForwardGuard.decide(fwd, false, 10_100, 10_000))
        assertEquals(ForwardGuard.Decision.STAY, ForwardGuard.decide(HomeAction.STAY, true, 10_100, 10_000))
    }
}
