package com.dumbbo.domain

import java.util.Locale

object ProgressMath {
    private fun known(n: NowPlaying) = n.durationMs > 0L

    private const val SAFE = Long.MAX_VALUE / 4

    private fun safeAdd(a: Long, b: Long): Long =
        a.coerceIn(-SAFE, SAFE) + b.coerceIn(-SAFE, SAFE)

    fun positionNow(n: NowPlaying, nowMs: Long): Long {
        val elapsed = (nowMs - n.positionUpdatedAtMs).coerceAtLeast(0L)
        val ext = if (n.isPlaying && !n.speed.isNaN()) {
            (elapsed.toDouble() * n.speed.toDouble()).coerceIn(-SAFE.toDouble(), SAFE.toDouble()).toLong()
        } else 0L
        val raw = safeAdd(n.positionMs, ext)
        return if (known(n)) raw.coerceIn(0L, n.durationMs) else raw.coerceAtLeast(0L)
    }

    fun fraction(n: NowPlaying, nowMs: Long): Float? {
        if (!known(n)) return null
        return (positionNow(n, nowMs).toFloat() / n.durationMs).coerceIn(0f, 1f)
    }

    fun seekTarget(n: NowPlaying, nowMs: Long, deltaMs: Long): Long {
        val t = safeAdd(positionNow(n, nowMs), deltaMs)
        return if (known(n)) t.coerceIn(0L, n.durationMs) else t.coerceAtLeast(0L)
    }

    /** Target position for a drag/tap on the bar at [fraction] (0..1) of the track; null when the length is unknown. */
    fun seekToFraction(n: NowPlaying, fraction: Float): Long? {
        if (!known(n) || fraction.isNaN()) return null
        return (n.durationMs.toDouble() * fraction.coerceIn(0f, 1f)).toLong().coerceIn(0L, n.durationMs)
    }

    fun clock(ms: Long): String {
        val s = ms.coerceAtLeast(0L) / 1000L
        val h = s / 3600
        val m = (s % 3600) / 60
        val sec = s % 60
        return if (h > 0) "%d:%02d:%02d".format(Locale.ENGLISH, h, m, sec) else "%d:%02d".format(Locale.ENGLISH, m, sec)
    }
}
