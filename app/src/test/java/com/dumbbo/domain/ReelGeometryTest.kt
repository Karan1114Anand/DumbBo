package com.dumbbo.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReelGeometryTest {
    private val r = 400f

    @Test fun centre_isIdentity() {
        val t = ReelGeometry.transform(0f, r)
        assertEquals(1f, t.scale, 1e-6f)
        assertEquals(1f, t.alpha, 1e-6f)
        assertEquals(0f, t.translationXFraction, 1e-6f)
    }

    @Test fun symmetric() {
        val a = ReelGeometry.transform(150f, r)
        val b = ReelGeometry.transform(-150f, r)
        assertEquals(a, b)
    }

    @Test fun monotonicDecreasing() {
        var prev = ReelGeometry.transform(0f, r)
        for (d in listOf(50f, 100f, 200f, 300f, 400f)) {
            val t = ReelGeometry.transform(d, r)
            assertTrue(t.scale <= prev.scale)
            assertTrue(t.alpha <= prev.alpha)
            assertTrue(t.translationXFraction <= prev.translationXFraction)
            prev = t
        }
    }

    @Test fun clampsBeyondRadius() {
        val edge = ReelGeometry.transform(r, r)
        assertEquals(edge, ReelGeometry.transform(5 * r, r))
        assertEquals(0.55f, edge.scale, 1e-6f)
        assertEquals(0.25f, edge.alpha, 1e-6f)
        assertEquals(-1f, edge.translationXFraction, 1e-6f)
    }

    @Test fun nonPositiveRadius_identity() {
        for (rad in listOf(0f, -10f, Float.NaN)) {
            val t = ReelGeometry.transform(100f, rad)
            assertEquals(ReelItemTransform(1f, 1f, 0f), t)
        }
        assertEquals(0f, ReelGeometry.rotationDegrees(100f, 0f), 0f)
    }

    @Test fun nanDistance_noNaN() {
        val t = ReelGeometry.transform(Float.NaN, r)
        assertFalse(t.scale.isNaN() || t.alpha.isNaN() || t.translationXFraction.isNaN())
    }

    @Test fun rotation_signAndZero() {
        assertEquals(0f, ReelGeometry.rotationDegrees(0f, r), 0f)
        assertTrue(ReelGeometry.rotationDegrees(100f, r) > 0f)
        assertTrue(ReelGeometry.rotationDegrees(-100f, r) < 0f)
        assertEquals(Math.toDegrees(0.5), ReelGeometry.rotationDegrees(200f, r).toDouble(), 1e-3)
    }
}
