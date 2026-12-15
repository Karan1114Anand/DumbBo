package com.dumbbo.ui.apps

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ReelLayoutTest {
    private fun column(vararg sizes: Int, start: Int = 0): List<ReelSlot> {
        var off = start
        return sizes.mapIndexed { i, s -> ReelSlot(i, off, s).also { off += s } }
    }

    @Test fun distanceIsFromSlotCentre() {
        assertEquals(0f, ReelLayout.distance(ReelSlot(0, -32, 64), 0f), 0f)
        assertEquals(32f, ReelLayout.distance(ReelSlot(0, 0, 64), 0f), 0f)
        assertEquals(-32f, ReelLayout.distance(ReelSlot(0, -64, 64), 0f), 0f)
    }

    @Test fun emptyListHasNoHighlight() {
        assertNull(ReelLayout.highlightIndex(emptyList(), 0f))
        assertEquals(0f, ReelLayout.position(emptyList(), 0f), 0f)
    }

    @Test fun singleCentredItemIsHighlighted() {
        assertEquals(0, ReelLayout.highlightIndex(listOf(ReelSlot(0, -30, 60)), 0f))
    }

    @Test fun itemAwayFromCentreIsNotHighlighted() {
        assertNull(ReelLayout.highlightIndex(listOf(ReelSlot(0, 100, 60)), 0f))
    }

    @Test fun twoItemsPickTheOneUnderTheCentre() {
        val slots = column(60, 60, start = -90) // item 1 spans -30..30
        assertEquals(1, ReelLayout.highlightIndex(slots, 0f))
    }

    @Test fun seamBetweenItemsStillHighlightsOne() {
        val slots = column(60, 60, start = -60) // seam at 0
        assertEquals(0, ReelLayout.highlightIndex(slots, 0f))
    }

    @Test fun differentSizesPickTheContainingRow() {
        val slots = column(40, 120, 40, start = -100) // item 1 spans -60..60
        assertEquals(1, ReelLayout.highlightIndex(slots, 50f))
    }

    @Test fun positionIsIndexWhenCentred() {
        val slots = column(60, 60, 60, start = -90)
        assertEquals(1f, ReelLayout.position(slots, 0f), 1e-4f)
    }

    @Test fun positionIsHalfOnSeamAndContinuousAcrossSizes() {
        val slots = column(40, 120, start = -40) // seam between 0 and 1 at 0
        assertEquals(0.5f, ReelLayout.position(slots, -0.01f), 1e-3f)
        assertEquals(0.5f, ReelLayout.position(slots, 0.01f), 1e-3f)
        // Inside the big row, past the midpoint of the two centres: still inside row 1.
        assertEquals(1f - 40f / 120f, ReelLayout.position(slots, 20f), 1e-3f)
    }

    @Test fun positionGrowsAsContentScrollsUp() {
        val a = ReelLayout.position(column(60, 60, 60, start = -30), 0f)
        val b = ReelLayout.position(column(60, 60, 60, start = -50), 0f)
        assertEquals(true, b > a)
    }

    @Test fun backdropRadiusMatchesRowCurvatureAndIsSafe() {
        // Circle x-sag d^2 / (2r) equals the rows' sag R(1 - cos(d/R * PI/2)) for small d.
        val wheel = 1000f
        val r = ReelLayout.backdropRadius(wheel)
        val d = 20f
        val rowSag = wheel * (1 - kotlin.math.cos(d / wheel * Math.PI / 2)).toFloat()
        assertEquals(rowSag, d * d / (2 * r), 1e-3f)
        assertEquals(0f, ReelLayout.backdropRadius(0f), 0f)
        assertEquals(0f, ReelLayout.backdropRadius(-5f), 0f)
        assertEquals(0f, ReelLayout.backdropRadius(Float.NaN), 0f)
    }

    @Test fun softShiftKeepsSmallShiftsAndNeverPassesTheLimit() {
        assertEquals(0f, ReelLayout.softShift(0f, 100f), 0f)
        assertEquals(-5f, ReelLayout.softShift(-5f, 100f), 0.01f)
        val far = ReelLayout.softShift(-10_000f, 100f)
        assertEquals(true, far >= -100f && far < -99f)
        // Monotonic: further rows shift at least as far.
        var prev = 0f
        for (raw in 0 downTo -400 step 20) {
            val s = ReelLayout.softShift(raw.toFloat(), 100f)
            assertEquals(true, s <= prev && s >= -100f)
            prev = s
        }
    }

    @Test fun softShiftIsZeroForBadInput() {
        assertEquals(0f, ReelLayout.softShift(-50f, 0f), 0f)
        assertEquals(0f, ReelLayout.softShift(-50f, -3f), 0f)
        assertEquals(0f, ReelLayout.softShift(Float.NaN, 10f), 0f)
        assertEquals(0f, ReelLayout.softShift(30f, 10f), 0f)
    }

    @Test fun outermostVisibleRowStaysOnScreen() {
        // Any width (rim 36..72dp), any viewport height, any density: the farthest visible row (d = H/2,
        // and beyond, up to the clamp) keeps its left edge at least the 4dp margin from x = 0.
        for (density in listOf(1f, 2.75f, 4f)) for (rimDp in listOf(36f, 42f, 60f, 72f)) for (hDp in listOf(120f, 300f, 620f, 900f)) {
            val h = hDp * density
            val wheel = h * 0.55f
            val rim = rimDp * density
            for (d in listOf(h / 4, h / 2, h, 10 * h)) {
                val t = com.dumbbo.domain.ReelGeometry.transform(d, wheel)
                val left = rim + ReelLayout.rowShift(t.translationXFraction, wheel, rim, 4f * density)
                assertEquals("rim=$rimDp h=$hDp d=$d", true, left >= 4f * density - 1e-3f)
            }
        }
    }

    @Test fun rowShiftFollowsTheWheelNearTheCentre() {
        val wheel = 330f * 3
        val t = com.dumbbo.domain.ReelGeometry.transform(56f * 3, wheel)
        val raw = t.translationXFraction * wheel
        assertEquals(raw, ReelLayout.rowShift(t.translationXFraction, wheel, 60f * 3, 12f), -raw * 0.05f)
        assertEquals(0f, ReelLayout.rowShift(0f, wheel, 60f, 4f), 0f)
    }

    @Test fun cassetteFrameHoldsTheReelAndFitsTheViewport() {
        val rim = 100f
        val f = ReelLayout.cassetteFrame(reelX = 0f, reelY = 500f, rimR = rim)
        assertEquals(1.7f, f.width / f.height, 1e-4f)
        assertEquals(500f, f.top + f.height / 2f, 1e-3f) // centred on the reel
        assertEquals(true, f.left < -rim && rim < f.left + f.width)
        assertEquals(true, f.top < 500f - rim && 500f + rim < f.top + f.height)
        // With the app reel's sizes (rim = backdropRadius(0.55 H), centre H/2), top and bottom edges are on screen.
        val h = 1000f
        val r = ReelLayout.backdropRadius(0.55f * h)
        val g = ReelLayout.cassetteFrame(-50f, h / 2f, r)
        assertEquals(true, g.top > 0f && g.top + g.height < h)
    }

    @Test fun placeholderLetterSkipsSymbolsAndUppercases() {
        assertEquals("M", ReelLayout.placeholderLetter("maps"))
        assertEquals("C", ReelLayout.placeholderLetter("  @camera"))
        assertEquals("4", ReelLayout.placeholderLetter("4pda"))
        assertEquals("Ä", ReelLayout.placeholderLetter("äpfel"))
    }

    @Test fun placeholderLetterFallsBackForNoLetters() {
        assertEquals("?", ReelLayout.placeholderLetter(""))
        assertEquals("?", ReelLayout.placeholderLetter("  ...  "))
    }

    @Test fun placeholderLetterKeepsSurrogatePairsWhole() {
        val gothic = String(Character.toChars(0x10330)) // GOTHIC LETTER AHSA, a supplementary letter
        assertEquals(gothic, ReelLayout.placeholderLetter("-$gothic"))
    }
}
