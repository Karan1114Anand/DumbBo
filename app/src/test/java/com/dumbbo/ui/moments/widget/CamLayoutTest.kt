package com.dumbbo.ui.moments.widget

import org.junit.Assert.assertTrue
import org.junit.Test

class CamLayoutTest {
    private val sizes = listOf(100 to 100, 150 to 150, 300 to 300, 450 to 150, 150 to 450, 320 to 110, 60 to 60)

    @Test fun polaroidAndPhotoStayInsideBody() {
        for ((w, h) in sizes) {
            val l = WidgetLogic.camLayout(w, h)
            assertTrue("pol $w x $h", l.polL >= l.bodyL && l.polR <= l.bodyR && l.polB <= l.bodyB && l.polT >= l.slitT)
            assertTrue("photo $w x $h", l.photoL >= l.polL && l.photoR <= l.polR && l.photoT >= l.polT && l.photoB <= l.polB)
        }
    }

    @Test fun shutterAndLensInsideBody() {
        for ((w, h) in sizes) {
            val l = WidgetLogic.camLayout(w, h)
            assertTrue(l.shutterCx + l.shutterR <= l.bodyR && l.shutterCy + l.shutterR <= l.bodyB)
            assertTrue(l.lensCx + l.lensR <= l.bodyR && l.lensCy - l.lensR >= l.bodyT)
        }
    }
}
