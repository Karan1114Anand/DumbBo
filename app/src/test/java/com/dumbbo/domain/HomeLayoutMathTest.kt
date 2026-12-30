package com.dumbbo.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeLayoutMathTest {
    private val pad = 2 * HomeLayoutMath.PHOTO_PAD
    private fun pictureAspect(f: FrameSize) = (f.width - pad) / (f.height - pad)

    @Test fun portraitPhoto_isTall_andFillsTheRow() {
        val f = HomeLayoutMath.photoFrame(312f, 144f, 3f / 4f)
        assertEquals(144f, f.height, 0.01f)
        assertTrue(f.width < f.height)
        assertEquals(0.75f, pictureAspect(f), 0.001f)
    }

    @Test fun landscapePhoto_isWide() {
        val f = HomeLayoutMath.photoFrame(312f, 144f, 4f / 3f)
        assertTrue(f.width > f.height)
        assertEquals(4f / 3f, pictureAspect(f), 0.001f)
    }

    @Test fun veryWidePhoto_leavesTheMoodBoxItsMinimum_andKeepsShape() {
        val f = HomeLayoutMath.photoFrame(312f, 144f, 3f)
        assertEquals(312f - HomeLayoutMath.BOX_GAP - HomeLayoutMath.MIN_MOOD, f.width, 0.01f)
        assertTrue(f.height < 144f)
        assertEquals(3f, pictureAspect(f), 0.001f)
    }

    @Test fun noPhoto_getsAPortraitFrame() {
        val f = HomeLayoutMath.photoFrame(312f, 144f, null)
        assertTrue(f.width < f.height)
    }

    @Test fun rowGrowsWithFontScale_upToACap() {
        assertEquals(144f, HomeLayoutMath.rowHeight(0.85f), 0.01f)
        assertEquals(144f * 1.4f, HomeLayoutMath.rowHeight(2f), 0.01f)
    }
}
