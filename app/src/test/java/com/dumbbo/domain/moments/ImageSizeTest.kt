package com.dumbbo.domain.moments

import org.junit.Assert.assertEquals
import org.junit.Test

class ImageSizeTest {
    @Test fun landscape() = assertEquals(1280 to 720, ImageSize.fit(4000, 2250))
    @Test fun portrait() = assertEquals(720 to 1280, ImageSize.fit(2250, 4000))
    @Test fun square() = assertEquals(1280 to 1280, ImageSize.fit(3000, 3000))
    @Test fun smallerUnchanged() = assertEquals(800 to 600, ImageSize.fit(800, 600))
    @Test fun exactlyMax() = assertEquals(1280 to 1000, ImageSize.fit(1280, 1000))
    @Test fun oneByOne() = assertEquals(1 to 1, ImageSize.fit(1, 1))
    @Test fun extremeAspectMinOne() = assertEquals(1280 to 1, ImageSize.fit(100_000, 10))
    @Test fun huge() = assertEquals(1280 to 960, ImageSize.fit(Int.MAX_VALUE, (Int.MAX_VALUE / 4) * 3))
    @Test fun zeroNegative() {
        assertEquals(1 to 1, ImageSize.fit(0, 100))
        assertEquals(1 to 1, ImageSize.fit(-5, 10))
        assertEquals(1 to 1, ImageSize.fit(10, 0))
    }
    @Test fun customMax() = assertEquals(100 to 50, ImageSize.fit(400, 200, 100))
}
