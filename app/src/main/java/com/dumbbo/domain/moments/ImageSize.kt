package com.dumbbo.domain.moments

object ImageSize {
    const val MAX_SIDE = 1280

    /** Keeps aspect ratio, never upscales, each side at least 1. Non-positive input gives (1, 1). */
    fun fit(width: Int, height: Int, maxSide: Int = MAX_SIDE): Pair<Int, Int> {
        if (width <= 0 || height <= 0 || maxSide <= 0) return 1 to 1
        val longest = maxOf(width, height)
        if (longest <= maxSide) return width to height
        val w = Math.round(width.toDouble() * maxSide / longest).toInt().coerceAtLeast(1)
        val h = Math.round(height.toDouble() * maxSide / longest).toInt().coerceAtLeast(1)
        return w to h
    }
}
