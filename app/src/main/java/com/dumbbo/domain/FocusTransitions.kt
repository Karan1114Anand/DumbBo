package com.dumbbo.domain

import java.time.Instant
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlin.time.toJavaDuration

sealed interface FocusState {
    data object Simple : FocusState
    data class Countdown(val endsAt: Instant) : FocusState
    data object Normal : FocusState
}

object FocusTransitions {
    val COUNTDOWN: Duration = 10.seconds

    fun requestNormal(s: FocusState, now: Instant): FocusState =
        if (s is FocusState.Simple) FocusState.Countdown(now.plus(COUNTDOWN.toJavaDuration())) else s

    fun cancel(s: FocusState): FocusState =
        if (s is FocusState.Countdown) FocusState.Simple else s

    fun tick(s: FocusState, now: Instant): FocusState =
        if (s is FocusState.Countdown && !now.isBefore(s.endsAt)) FocusState.Normal else s

    fun returnToSimple(s: FocusState): FocusState = FocusState.Simple

    /**
     * Whole seconds left in a countdown ending at [endsAt], rounded up and clamped to 0..10: [now]
     * comes from the last clock tick and may lag up to a second behind requestNormal.
     */
    fun secondsLeft(now: Instant, endsAt: Instant): Long {
        val ms = java.time.Duration.between(now, endsAt).toMillis().coerceAtLeast(0)
        return ((ms + 999) / 1000).coerceAtMost(COUNTDOWN.inWholeSeconds)
    }

    fun restore(persisted: FocusState): FocusState =
        if (persisted is FocusState.Countdown) FocusState.Simple else persisted
}
