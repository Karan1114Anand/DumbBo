package com.dumbbo.domain

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.time.Clock

/**
 * Process-wide Simple/Normal state. Lives in the Application so the home activity, the
 * "Back to Simple" receiver and the mode notification all see the same value.
 * Not persisted: a fresh process starts in Simple.
 */
class FocusController(private val clock: Clock) {
    private val _state = MutableStateFlow<FocusState>(FocusState.Simple)
    val state: StateFlow<FocusState> = _state.asStateFlow()

    fun requestNormal() = _state.update { FocusTransitions.requestNormal(it, clock.instant()) }

    fun cancel() = _state.update { FocusTransitions.cancel(it) }

    fun tick() = _state.update { FocusTransitions.tick(it, clock.instant()) }

    fun returnToSimple() = _state.update { FocusTransitions.returnToSimple(it) }
}
