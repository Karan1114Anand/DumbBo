package com.dumbbo.ui.apps

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MascotSizeTest {
    private val ASPECT = 239f / 256f

    @Test fun wideAndTallImagesEachKeepTheirOwnShape() {
        assertEquals(20f * 2f, MascotSize.widthDp(20f, 2f), 1e-3f)
        assertEquals(30f, MascotSize.heightDp(60f, 2f)!!, 1e-3f) // wide picture: width runs out first
        assertEquals(MascotSize.MAX_HEIGHT_DP, MascotSize.heightDp(40f, 0.5f)!!, 0f) // tall picture still fits
    }

    @Test fun fullHeightWhenThereIsRoom() {
        assertEquals(MascotSize.MAX_HEIGHT_DP, MascotSize.heightDp(300f, ASPECT)!!, 0f)
    }

    @Test fun shrinksToTheFreeWidthKeepingAspect() {
        val h = MascotSize.heightDp(40f, ASPECT)!!
        assertEquals(40f, h * ASPECT, 1e-3f) // fills the width exactly, never wider
    }

    @Test fun hiddenWhenTooNarrow() {
        assertNull(MascotSize.heightDp(MascotSize.MIN_HEIGHT_DP * ASPECT - 1f, ASPECT))
        assertNull(MascotSize.heightDp(0f, ASPECT))
        assertNull(MascotSize.heightDp(-10f, ASPECT))
        assertNull(MascotSize.heightDp(Float.NaN, ASPECT))
    }

    @Test fun neverWiderThanAvailable() {
        for (w in 0..400 step 7) {
            val h = MascotSize.heightDp(w.toFloat(), ASPECT) ?: continue
            assertEquals(true, h * ASPECT <= w + 1e-3f && h <= MascotSize.MAX_HEIGHT_DP)
        }
    }
}
