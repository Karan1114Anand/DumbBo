package com.dumbbo.domain

object ReelAnimation {
    const val DEG_PER_SEC = 40f

    /** Clockwise spin; result wraps into [0, 360). Paused or dtMs <= 0 returns the angle unchanged. */
    fun advance(angleDeg: Float, dtMs: Long, isPlaying: Boolean): Float {
        if (!isPlaying || dtMs <= 0L) return angleDeg
        val next = (angleDeg + DEG_PER_SEC * (dtMs % 9000L) / 1000f) % 360f
        return if (next < 0f) next + 360f else next
    }
}
