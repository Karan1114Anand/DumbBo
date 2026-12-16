package com.dumbbo.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeLayoutMathTest {
    private val eps = 0.01f

    private fun assertFillsWidth(w: Float, l: HomeLayout) =
        assertEquals(w, l.rail + l.gutter + l.boxWidth, eps)

    @Test fun tall_boxesAreSquareAndFillWidth() {
        val l = HomeLayoutMath.compute(327f, 900f, 1f)
        assertFillsWidth(327f, l)
        assertEquals(l.boxWidth, l.boxHeight, eps)
        assertEquals(2 * l.boxHeight + l.boxGap, l.groupHeight, eps)
        assertEquals(0f, l.boxTop, eps)
        // rail icons spread evenly over the boxes' total height
        assertEquals(l.groupHeight, 4 * l.rail + 3 * l.railGap, eps)
    }

    @Test fun short_boxesShrinkAndRailSpreadsEvenly() {
        val l = HomeLayoutMath.compute(327f, 250f, 1f)
        assertFillsWidth(327f, l)
        assertEquals(120f, l.boxHeight, eps)
        assertEquals(250f, l.groupHeight, eps)
        assertEquals((250f - 4 * l.rail) / 3, l.railGap, eps)
    }

    @Test fun veryShort_railSetsHeightAndBoxesCentre() {
        val l = HomeLayoutMath.compute(327f, 100f, 1f)
        assertEquals(64f, l.boxHeight, eps)
        assertEquals(4 * l.rail + 3 * HomeLayoutMath.MIN_RAIL_GAP, l.groupHeight, eps)
        assertEquals(HomeLayoutMath.MIN_RAIL_GAP, l.railGap, eps)
        assertEquals((l.groupHeight - (2 * l.boxHeight + l.boxGap)) / 2, l.boxTop, eps)
        assertTrue(l.boxTop > 0f)
    }

    @Test fun narrow280_noDeadColumns() {
        val content = 280f - 2 * 24f
        val l = HomeLayoutMath.compute(content, 500f, 1f)
        assertFillsWidth(content, l)
        assertEquals(content - l.rail - l.gutter, l.boxWidth, eps)
        assertTrue(l.boxWidth >= 120f)
        assertTrue(l.railGap >= HomeLayoutMath.MIN_RAIL_GAP)
    }

    @Test fun fontScale2_biggerRailAndBoxMinimum() {
        val l = HomeLayoutMath.compute(232f, 100f, 2f)
        assertFillsWidth(232f, l)
        assertTrue(l.rail >= 48f)
        assertEquals(96f, l.boxHeight, eps)
        assertTrue(l.groupHeight >= 4 * l.rail + 3 * HomeLayoutMath.MIN_RAIL_GAP - eps)
        assertTrue(l.railGap >= HomeLayoutMath.MIN_RAIL_GAP - eps)
    }

    @Test fun railNeverBelowTapTarget() {
        for (fs in listOf(1f, 1.3f, 2f)) assertTrue(HomeLayoutMath.compute(300f, 400f, fs).rail >= 48f)
    }
}
