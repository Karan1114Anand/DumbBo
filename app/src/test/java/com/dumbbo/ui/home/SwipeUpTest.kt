package com.dumbbo.ui.home

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SwipeUpTest {
    @Test fun longUpwardDragAtBottom_opens() = assertTrue(isSwipeUp(10f, -200f, 100f, true))
    @Test fun midScroll_doesNot() = assertFalse(isSwipeUp(0f, -200f, 100f, false))
    @Test fun short_doesNot() = assertFalse(isSwipeUp(0f, -50f, 100f, true))
    @Test fun downwards_doesNot() = assertFalse(isSwipeUp(0f, 200f, 100f, true))
    @Test fun mostlySideways_isAPageSwipe() = assertFalse(isSwipeUp(200f, -120f, 100f, true))
}
