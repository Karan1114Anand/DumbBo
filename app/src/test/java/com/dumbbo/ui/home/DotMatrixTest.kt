package com.dumbbo.ui.home

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DotMatrixTest {
    private fun assertShape(g: List<String>) {
        assertEquals(DotFont.H, g.size)
        g.forEach {
            assertEquals(DotFont.W, it.length)
            assertTrue(it.all { c -> c == '#' || c == '.' })
        }
    }

    @Test fun everyDigitGlyphIs7x5() {
        for (c in '0'..'9') assertShape(DotFont.glyph(c))
    }

    @Test fun colonGlyphIs7x5() {
        assertShape(DotFont.glyph(':'))
    }

    @Test fun unknownCharIsBlank() {
        assertEquals(List(7) { "....." }, DotFont.glyph('x'))
    }

    @Test fun zeroIsPlainClosedRing_noDotsInside() {
        val g = DotFont.glyph('0')
        assertEquals(".###.", g.first())
        assertEquals(".###.", g.last())
        for (row in 1 until DotFont.H - 1) assertEquals("row $row", "#...#", g[row])
    }

    @Test fun zeroIsNotEight() {
        assertNotEquals(DotFont.glyph('8'), DotFont.glyph('0'))
    }

    @Test fun digitsAreDistinct() {
        assertEquals(10, ('0'..'9').map { DotFont.glyph(it) }.toSet().size)
    }
}
