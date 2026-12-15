package com.dumbbo.domain

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max

data class ReelItemTransform(val scale: Float, val alpha: Float, val translationXFraction: Float)

/** Pure wheel maths for the All Apps reel. Distances are px from the reel centre. */
object ReelGeometry {
    private const val MIN_SCALE = 0.55f
    private const val MIN_ALPHA = 0.25f
    private val IDENTITY = ReelItemTransform(1f, 1f, 0f)

    fun transform(distancePx: Float, radiusPx: Float): ReelItemTransform {
        if (!(radiusPx > 0f) || distancePx.isNaN()) return IDENTITY
        val theta = (distancePx / radiusPx).coerceIn(-1f, 1f) * (PI / 2).toFloat()
        val c = cos(theta.toDouble()).toFloat()
        return ReelItemTransform(
            scale = max(MIN_SCALE, c),
            alpha = max(MIN_ALPHA, c * c),
            translationXFraction = -(1f - c),
        )
    }

    /** Rotation in degrees of the wheel for a scroll offset; 0 for a non-positive radius. */
    fun rotationDegrees(scrollPx: Float, radiusPx: Float): Float {
        if (!(radiusPx > 0f) || scrollPx.isNaN()) return 0f
        return Math.toDegrees((scrollPx / radiusPx).toDouble()).toFloat()
    }
}
