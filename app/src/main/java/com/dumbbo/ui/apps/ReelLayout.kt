package com.dumbbo.ui.apps

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.tanh

/** One laid-out reel row in list-item coordinates (the same space as `LazyListItemInfo.offset`). */
internal data class ReelSlot(val index: Int, val offset: Int, val size: Int)

/** Backdrop cassette shell in px around the reel the rows ride on. */
internal data class CassetteFrame(val left: Float, val top: Float, val width: Float, val height: Float)

/** Pure layout maths for the All Apps reel; the composables only feed it `LazyListLayoutInfo` numbers. */
internal object ReelLayout {
    /** Signed px from the slot's centre to [centre]; positive = below it. */
    fun distance(slot: ReelSlot, centre: Float): Float = slot.offset + slot.size / 2f - centre

    /**
     * Index of the slot nearest [centre], provided the centre line falls within it
     * (|distance| <= half its size); null when nothing is under the centre (empty list).
     */
    fun highlightIndex(slots: List<ReelSlot>, centre: Float): Int? =
        slots.filter { abs(distance(it, centre)) <= it.size / 2f }
            .minByOrNull { abs(distance(it, centre)) }
            ?.index

    /**
     * Continuous reel position in rows: `i` when row i is exactly centred, `i + 0.5` on the seam
     * between rows i and i+1. Continuous across rows of different heights, so it can drive the
     * backdrop's rotation without jumps. 0 for an empty list.
     */
    fun position(slots: List<ReelSlot>, centre: Float): Float {
        // The row containing the centre line (not merely the nearest centre) keeps this continuous at seams.
        val nearest = slots.firstOrNull { abs(distance(it, centre)) <= it.size / 2f }
            ?: slots.minByOrNull { abs(distance(it, centre)) }
            ?: return 0f
        if (nearest.size <= 0) return nearest.index.toFloat()
        return nearest.index - distance(nearest, centre) / nearest.size
    }

    /**
     * Radius of the backdrop reel, tangent to the rows at the highlight point. Rows bend left by
     * `R * (1 - cos(d / R * PI / 2))` (ReelGeometry), whose curvature at d = 0 is `PI^2 / (4 R)`; further out
     * [softShift] flattens the rows while the circle keeps curving, so rows stay just outside the arc.
     */
    fun backdropRadius(wheelRadiusPx: Float): Float =
        if (wheelRadiusPx > 0f) (4.0 * wheelRadiusPx / (PI * PI)).toFloat() else 0f

    /**
     * Soft-limits a leftward row shift [rawPx] (<= 0) to at most [maxPx] of travel: about [rawPx] near the
     * centre (the curve keeps its shape), easing toward -[maxPx] far away, so rows never pass the left edge.
     */
    fun softShift(rawPx: Float, maxPx: Float): Float {
        if (!(maxPx > 0f) || rawPx.isNaN() || rawPx >= 0f) return 0f
        return -maxPx * tanh(-rawPx / maxPx)
    }

    /**
     * Leftward shift of a row on the reel: ReelGeometry's bend ([translationXFraction] x [wheelRadiusPx]),
     * soft-limited so the row's left edge (at [rimStartPx], scaled about that edge) stays >= [marginPx].
     */
    fun rowShift(translationXFraction: Float, wheelRadiusPx: Float, rimStartPx: Float, marginPx: Float): Float =
        softShift(translationXFraction * wheelRadiusPx, rimStartPx - marginPx)

    /**
     * Cassette shell around the reel at ([reelX], [reelY]) with rim radius [rimR]: Cassette.kt's 1.7:1 shell,
     * sized for two reels [REEL_SPACING] rims apart, centred vertically on the reel so both its top and bottom
     * edges fall inside the viewport (only the part in the left margin is drawn).
     */
    fun cassetteFrame(reelX: Float, reelY: Float, rimR: Float): CassetteFrame {
        val width = SHELL_WIDTH * rimR
        val height = width / SHELL_RATIO
        return CassetteFrame(
            left = reelX - SHELL_SIDE * rimR,
            top = reelY - REEL_LINE * height,
            width = width,
            height = height,
        )
    }

    private const val SHELL_RATIO = 1.7f
    private const val REEL_SPACING = 2.8f
    private const val SHELL_SIDE = 1.6f
    private const val SHELL_WIDTH = REEL_SPACING + 2 * SHELL_SIDE
    private const val REEL_LINE = 0.5f

    /** First letter or digit of [label], upper-cased (whole code point), or "?" when there is none. */
    fun placeholderLetter(label: String): String {
        var i = 0
        while (i < label.length) {
            val cp = label.codePointAt(i)
            if (Character.isLetterOrDigit(cp)) return String(Character.toChars(cp)).uppercase()
            i += Character.charCount(cp)
        }
        return "?"
    }
}
