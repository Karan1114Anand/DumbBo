package com.dumbbo.ui.moments.widget

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WidgetLogicTest {
    private val hour = 3_600_000L
    private val now = 1_000_000_000_000L
    private fun m(id: String, ageH: Long, seen: Boolean = false, nick: String = "anu") = WidgetMoment(id, nick, now - ageH * hour, seen)

    @Test fun choosesNewestUnseen() {
        assertEquals("b", WidgetLogic.choose(listOf(m("a", 5), m("b", 2), m("c", 1, seen = true)))!!.id)
    }

    @Test fun fallsBackToNewestSeen() {
        assertEquals("c", WidgetLogic.choose(listOf(m("a", 5, true), m("c", 1, true)))!!.id)
    }

    @Test fun nothingWhenEmpty() = assertNull(WidgetLogic.choose(emptyList()))

    @Test fun expiryMatchesVisibilityLifetimes() {
        assertFalse(WidgetLogic.isExpired(m("a", 23, seen = true), now))
        assertTrue(WidgetLogic.isExpired(m("a", 24, seen = true), now))
        assertFalse(WidgetLogic.isExpired(m("a", 24 * 7 - 1), now))
        assertTrue(WidgetLogic.isExpired(m("a", 24 * 7), now))
    }

    @Test fun stateOffWhenMomentsOffEvenWithMoment() {
        assertEquals(WidgetState.Off, WidgetLogic.stateFor(false, m("a", 1), true, now))
    }

    @Test fun staleSnapshotBecomesEmpty() {
        assertEquals(WidgetState.Empty, WidgetLogic.stateFor(true, m("a", 30, seen = true), true, now))
        assertEquals(WidgetState.Empty, WidgetLogic.stateFor(true, null, true, now))
    }

    @Test fun photoShownOnlyWhenAllowed() {
        val mm = m("a", 1)
        assertEquals(WidgetState.Photo(mm), WidgetLogic.stateFor(true, mm, true, now))
        assertEquals(WidgetState.Hidden(mm), WidgetLogic.stateFor(true, mm, false, now))
    }

    @Test fun missingFilesDegradeToTextFrame() {
        val mm = m("a", 1)
        assertEquals(WidgetState.Hidden(mm), WidgetLogic.withFiles(WidgetState.Photo(mm), false))
        assertEquals(WidgetState.Photo(mm), WidgetLogic.withFiles(WidgetState.Photo(mm), true))
        assertEquals(WidgetState.Empty, WidgetLogic.withFiles(WidgetState.Empty, false))
    }

    @Test fun hiddenTextIsNicknameOnly() {
        assertEquals("ANU · NEW", WidgetLogic.hiddenText(m("a", 1)))
        assertEquals("ANU", WidgetLogic.hiddenText(m("a", 1, seen = true)))
        assertEquals("FRIEND · NEW", WidgetLogic.hiddenText(m("a", 1, nick = " ")))
    }

    @Test fun captionUsesAge() {
        assertEquals("ANU · 2H", WidgetLogic.caption(m("a", 2), now))
        assertEquals("ANU · JUST NOW", WidgetLogic.caption(m("a", 0), now))
    }

    @Test fun clampKeepsSmallSizes() = assertEquals(300 to 200, WidgetLogic.clampSize(300, 200))

    @Test fun clampScalesLongSideToLimit() {
        assertEquals(450 to 225, WidgetLogic.clampSize(1800, 900))
        assertEquals(225 to 450, WidgetLogic.clampSize(900, 1800))
        val (w, h) = WidgetLogic.clampSize(4000, 7)
        assertEquals(450, w); assertTrue(h >= 1)
    }

    @Test fun clampHandlesZeroAndNegative() {
        assertEquals(300 to 300, WidgetLogic.clampSize(0, 0))
        assertEquals(300 to 300, WidgetLogic.clampSize(-5, 100))
    }

    @Test fun bitmapStaysUnderOneMegabyte() {
        val (w, h) = WidgetLogic.clampSize(5000, 5000)
        assertTrue(WidgetLogic.bitmapBytes(w, h) < 1_000_000L)
    }
}
