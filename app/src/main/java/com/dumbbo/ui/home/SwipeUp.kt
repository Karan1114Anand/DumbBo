package com.dumbbo.ui.home

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import kotlin.math.abs

/** A drag counts when it began with the page at its bottom and went clearly upwards, further than [threshold]. */
internal fun isSwipeUp(dx: Float, dy: Float, threshold: Float, startedAtBottom: Boolean): Boolean =
    startedAtBottom && -dy > threshold && -dy > abs(dx) * 1.5f

/** Watches (never consumes) one-finger drags, so scrolling, paging and taps keep working. [action] must be stable. */
internal fun Modifier.onSwipeUp(scroll: ScrollState, action: () -> Unit): Modifier = pointerInput(scroll) {
    val threshold = 72.dp.toPx()
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        val atBottom = !scroll.canScrollForward
        var last = down.position
        var fingers = 1
        while (true) {
            val event = awaitPointerEvent(PointerEventPass.Initial)
            fingers = maxOf(fingers, event.changes.count { it.pressed })
            val change = event.changes.firstOrNull { it.id == down.id } ?: break
            last = change.position
            if (!change.pressed) {
                val d = last - down.position
                if (fingers == 1 && isSwipeUp(d.x, d.y, threshold, atBottom)) action()
                break
            }
        }
    }
}
