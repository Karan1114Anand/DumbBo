package com.dumbbo.domain

/** A size in dp. */
data class FrameSize(val width: Float, val height: Float)

/** Home page `[ MOOD ] [ PHOTO ]` row geometry, all in dp. */
object HomeLayoutMath {
    const val BOX_GAP = 12f
    const val ROW_HEIGHT = 144f
    const val MIN_MOOD = 96f
    /** Margin between the frame's outline and the picture. */
    const val PHOTO_PAD = 5f
    /** Frame shape while there is no photo. */
    private const val EMPTY_ASPECT = 0.75f

    fun rowHeight(fontScale: Float): Float = ROW_HEIGHT * fontScale.coerceIn(1f, 1.4f)

    /**
     * Outer size of the photo frame for a picture of [aspect] (width / height), so the picture fills it uncropped:
     * as tall as the row unless that would leave the mood box under [MIN_MOOD], then as wide as allowed.
     */
    fun photoFrame(contentWidth: Float, rowHeight: Float, aspect: Float?): FrameSize {
        val a = if (aspect != null && aspect > 0f) aspect else EMPTY_ASPECT
        val pad = 2 * PHOTO_PAD
        val maxW = (contentWidth - BOX_GAP - MIN_MOOD).coerceAtLeast(pad + 1f)
        val w = (rowHeight - pad) * a + pad
        return if (w <= maxW) FrameSize(w, rowHeight) else FrameSize(maxW, (maxW - pad) / a + pad)
    }
}
