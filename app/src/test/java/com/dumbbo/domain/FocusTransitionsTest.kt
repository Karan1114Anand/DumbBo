package com.dumbbo.domain

import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Test

class FocusTransitionsTest {
    private val t0 = Instant.parse("2026-12-14T10:00:00Z")

    @Test fun requestNormal_fromSimple_startsCountdownEndingIn10s() =
        assertEquals(
            FocusState.Countdown(t0.plusSeconds(10)),
            FocusTransitions.requestNormal(FocusState.Simple, t0),
        )

    @Test fun tick_before10s_staysCountdown() {
        val c = FocusState.Countdown(t0.plusSeconds(10))
        assertEquals(c, FocusTransitions.tick(c, t0.plusSeconds(9)))
    }

    @Test fun tick_at10s_becomesNormal() {
        val c = FocusState.Countdown(t0.plusSeconds(10))
        assertEquals(FocusState.Normal, FocusTransitions.tick(c, t0.plusSeconds(10)))
    }

    @Test fun cancel_returnsToSimple() =
        assertEquals(
            FocusState.Simple,
            FocusTransitions.cancel(FocusState.Countdown(t0.plusSeconds(10))),
        )

    @Test fun requestNormal_whenAlreadyNormal_isNoop() =
        assertEquals(FocusState.Normal, FocusTransitions.requestNormal(FocusState.Normal, t0))

    @Test fun returnToSimple_fromNormal_isSimple() =
        assertEquals(FocusState.Simple, FocusTransitions.returnToSimple(FocusState.Normal))

    @Test fun restore_countdown_returnsSimple() =
        assertEquals(
            FocusState.Simple,
            FocusTransitions.restore(FocusState.Countdown(t0.plusSeconds(10))),
        )

    @Test fun restore_normal_staysNormal() =
        assertEquals(FocusState.Normal, FocusTransitions.restore(FocusState.Normal))

    /** The countdown label uses the last tick's time, which can lag up to a second behind requestNormal. */
    @Test fun secondsLeft_neverShowsMoreThanTen() {
        val end = t0.plusSeconds(10)
        assertEquals(10L, FocusTransitions.secondsLeft(end.minusMillis(10_900), end))
        assertEquals(10L, FocusTransitions.secondsLeft(end.minusMillis(10_000), end))
        assertEquals(10L, FocusTransitions.secondsLeft(end.minusMillis(9_001), end))
        assertEquals(9L, FocusTransitions.secondsLeft(end.minusMillis(9_000), end))
        assertEquals(1L, FocusTransitions.secondsLeft(end.minusMillis(1), end))
        assertEquals(0L, FocusTransitions.secondsLeft(end, end))
        assertEquals(0L, FocusTransitions.secondsLeft(end.plusSeconds(3), end))
    }
}
