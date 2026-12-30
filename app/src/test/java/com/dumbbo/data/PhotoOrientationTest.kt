package com.dumbbo.data

import org.junit.Assert.assertEquals
import org.junit.Test

class PhotoOrientationTest {
    /** Where the stored pixel direction (x, y) ends up: clockwise turn (screen coordinates), then mirror. */
    private fun apply(value: Int, x: Int, y: Int): Pair<Int, Int> {
        val o = PhotoOrientation.fromExif(value)
        var p = x to y
        repeat(o.degrees / 90) { p = -p.second to p.first }
        return if (o.mirror) -p.first to p.second else p
    }

    @Test fun allEightExifValues_matchTheStandard() {
        val expected = mapOf(
            1 to (2 to 1), 2 to (-2 to 1), 3 to (-2 to -1), 4 to (2 to -1),
            5 to (1 to 2), 6 to (-1 to 2), 7 to (-1 to -2), 8 to (1 to -2),
        )
        expected.forEach { (value, out) -> assertEquals("EXIF $value", out, apply(value, 2, 1)) }
    }

    @Test fun unknownValues_areLeftAlone() {
        assertEquals(PhotoOrientation(0, false), PhotoOrientation.fromExif(0))
        assertEquals(PhotoOrientation(0, false), PhotoOrientation.fromExif(99))
    }
}
