package com.dumbbo.ui.moments

import org.junit.Assert.*
import org.junit.Test

class PhotoOptionsTest {
    private val taken = PhotoSlots<String>().put(CaptureStep.SELFIE, "front").put(CaptureStep.REAR, "back")

    @Test fun capturedPhotosFillTheirSlots() {
        assertEquals("front", taken.selfie)
        assertEquals("back", taken.rear)
        assertFalse(taken.swapped)
    }

    @Test fun swapExchangesLargeAndInsetAndBack() {
        val s = taken.swap()
        assertEquals("back", s.selfie)
        assertEquals("front", s.rear)
        assertTrue(s.swapped)
        val again = s.swap()
        assertEquals("front", again.selfie)
        assertEquals("back", again.rear)
        assertFalse(again.swapped)
    }

    @Test fun swapNeedsBothPhotos() {
        val one = PhotoSlots<String>().put(CaptureStep.SELFIE, "front")
        assertSame(one, one.swap())
    }

    @Test fun retakeResetsTheSwap() {
        val all = taken.swap().retake(CaptureStep.SELFIE)
        assertNull(all.selfie); assertNull(all.rear); assertFalse(all.swapped)
        // only the rear camera photo is redone: the front one goes back to the inset slot
        val rear = taken.swap().retake(CaptureStep.REAR)
        assertEquals("front", rear.selfie); assertNull(rear.rear); assertFalse(rear.swapped)
    }

    @Test fun swapOnlyOnReviewAndNotWhileSendingOrSent() {
        assertTrue(PostLogic.canSwap(CaptureStep.REVIEW, SendPhase.IDLE))
        assertTrue(PostLogic.canSwap(CaptureStep.REVIEW, SendPhase.FAILED))
        assertFalse(PostLogic.canSwap(CaptureStep.REVIEW, SendPhase.SENDING))
        assertFalse(PostLogic.canSwap(CaptureStep.REVIEW, SendPhase.DONE))
        assertFalse(PostLogic.canSwap(CaptureStep.REAR, SendPhase.IDLE))
    }

    @Test fun insetSitsBottomRightInsideThePicture() {
        val g = PostLogic.insetGeometry(1000, 1333)
        assertEquals(210, g.width)
        assertEquals(280, g.height)
        assertEquals(1000 - 18, g.left + g.width)
        assertEquals(1333 - 18, g.top + g.height)
        assertEquals(9, g.padding)
        assertEquals(3, g.stroke)
    }

    @Test fun insetScalesFromHeightOnLandscapeAndStaysInside() {
        val g = PostLogic.insetGeometry(1600, 900)
        assertEquals(142, g.width) // 0.21 of the 675 wide 3:4 window of that height
        assertEquals(189, g.height)
        assertTrue(g.left >= 0 && g.top >= 0 && g.left + g.width <= 1600 && g.top + g.height <= 900)
        val tiny = PostLogic.insetGeometry(10, 10)
        assertTrue(tiny.stroke >= 1 && tiny.left >= 0 && tiny.top >= 0)
    }

    @Test fun fitCentresWithoutCropping() {
        assertEquals(PixelRect(0, 25, 100, 50), PostLogic.fitInside(200, 100, PixelRect(0, 0, 100, 100)))
        assertEquals(PixelRect(35, 20, 50, 100), PostLogic.fitInside(100, 200, PixelRect(10, 20, 100, 100)))
    }
}
