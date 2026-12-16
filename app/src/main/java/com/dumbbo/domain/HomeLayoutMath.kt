package com.dumbbo.domain

/** Home page rail + boxes geometry, all in dp. [boxTop] is the boxes' offset inside [groupHeight]. */
data class HomeLayout(
    val rail: Float,
    val railGap: Float,
    val gutter: Float,
    val boxWidth: Float,
    val boxHeight: Float,
    val boxGap: Float,
    val boxTop: Float,
    val groupHeight: Float,
)

object HomeLayoutMath {
    const val GUTTER = 16f
    const val BOX_GAP = 10f
    const val MIN_RAIL_GAP = 4f
    private const val MIN_BOX = 64f

    /**
     * [contentWidth]: width inside the page margin. [availableHeight]: height the group may use.
     * Rail left edge and boxes' right edge sit on the margin; boxes fill the rest of the width, square at most.
     */
    fun compute(contentWidth: Float, availableHeight: Float, fontScale: Float): HomeLayout {
        val rail = if (fontScale > 1.3f) 56f else 48f
        val boxW = (contentWidth - rail - GUTTER).coerceAtLeast(MIN_BOX)
        val minBox = MIN_BOX * fontScale.coerceIn(1f, 1.5f)
        val boxH = maxOf(minBox, minOf(boxW, (availableHeight - BOX_GAP) / 2))
        val boxesTotal = 2 * boxH + BOX_GAP
        val group = maxOf(boxesTotal, 4 * rail + 3 * MIN_RAIL_GAP)
        return HomeLayout(rail, (group - 4 * rail) / 3, GUTTER, boxW, boxH, BOX_GAP, (group - boxesTotal) / 2, group)
    }
}
