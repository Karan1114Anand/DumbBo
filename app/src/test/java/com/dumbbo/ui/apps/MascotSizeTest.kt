package com.dumbbo.ui.apps

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MascotSizeTest {
    @Test fun fullHeightWhenThereIsRoom() {
        assertEquals(MascotSize.MAX_HEIGHT_DP, MascotSize.heightDp(300f)!!, 0f)
    }

    @Test fun shrinksToTheFreeWidthKeepingAspect() {
        val h = MascotSize.heightDp(40f)!!
        assertEquals(40f, h * MascotSize.ASPECT, 1e-3f) // fills the width exactly, never wider
    }

    @Test fun hiddenWhenTooNarrow() {
        assertNull(MascotSize.heightDp(MascotSize.MIN_HEIGHT_DP * MascotSize.ASPECT - 1f))
        assertNull(MascotSize.heightDp(0f))
        assertNull(MascotSize.heightDp(-10f))
        assertNull(MascotSize.heightDp(Float.NaN))
    }

    @Test fun neverWiderThanAvailable() {
        for (w in 0..400 step 7) {
            val h = MascotSize.heightDp(w.toFloat()) ?: continue
            assertEquals(true, h * MascotSize.ASPECT <= w + 1e-3f && h <= MascotSize.MAX_HEIGHT_DP)
        }
    }
}
