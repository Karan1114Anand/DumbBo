package com.dumbbo.ui.habits

import com.dumbbo.domain.DotState
import com.dumbbo.domain.DotState.DONE
import com.dumbbo.domain.DotState.MISSED
import com.dumbbo.domain.DotState.OFF
import com.dumbbo.ui.home.HabitRow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HabitsSectionTest {
    private fun row(dots: List<DotState>, streak: Int = 0, name: String = "Study") = HabitRow("id", name, dots, streak)

    @Test fun streakLabel() {
        assertEquals("0d", habitStreakLabel(0))
        assertEquals("5d", habitStreakLabel(5))
        assertEquals("365d", habitStreakLabel(365))
        assertEquals("0d", habitStreakLabel(-3))
    }

    @Test fun dotsAtMinimumWidthKeepTenDpDots() {
        // 320dp screen minus 2 x 20dp padding = 280dp row.
        val l = habitDotsLayout(280f)
        assertTrue(l.dot >= 10f)
        assertTrue(l.cell >= l.dot)
        assertEquals(l.cell * 7, l.areaWidth, 0.001f)
        assertTrue("dots leave room for name + streak", l.areaWidth <= 280f * 0.5f)
    }

    @Test fun dotsNeverBelowTenDpEvenWhenTiny() {
        val l = habitDotsLayout(0f)
        assertEquals(MIN_DOT, l.dot, 0f)
        assertEquals(MIN_CELL, l.cell, 0f)
        val neg = habitDotsLayout(-50f)
        assertEquals(MIN_DOT, neg.dot, 0f)
    }

    @Test fun dotsCappedOnWideScreens() {
        val l = habitDotsLayout(2000f)
        assertEquals(MAX_DOT, l.dot, 0f)
        assertEquals(MAX_CELL * 7, l.areaWidth, 0f)
    }

    @Test fun dotsGrowMonotonically() {
        var prev = habitDotsLayout(200f)
        for (w in 210..800 step 10) {
            val l = habitDotsLayout(w.toFloat())
            assertTrue(l.areaWidth >= prev.areaWidth && l.dot >= prev.dot)
            prev = l
        }
    }

    @Test fun doneTodayIsTheLastDot() {
        assertTrue(habitDoneToday(row(listOf(MISSED, MISSED, MISSED, MISSED, MISSED, MISSED, DONE))))
        assertFalse(habitDoneToday(row(listOf(DONE, DONE, DONE, DONE, DONE, DONE, MISSED))))
        assertFalse(habitDoneToday(row(listOf(DONE, DONE, DONE, DONE, DONE, DONE, OFF))))
        assertFalse(habitDoneToday(row(emptyList())))
    }

    @Test fun rowDescriptionLeavesStateToTheToggle() {
        assertEquals(
            "Study, streak 5 days",
            habitRowDescription(row(listOf(MISSED, MISSED, DONE, DONE, DONE, DONE, DONE), streak = 5)),
        )
        assertEquals(
            "Read, streak 1 day",
            habitRowDescription(row(listOf(MISSED, MISSED, MISSED, MISSED, MISSED, DONE, MISSED), streak = 1, name = "Read")),
        )
        assertEquals("Gym, streak 0 days", habitRowDescription(row(List(7) { OFF }, streak = -2, name = "Gym")))
        assertFalse(habitRowDescription(row(List(7) { DONE }, streak = 7)).contains("today"))
    }

    @Test fun todayState() {
        assertEquals("done today", habitTodayState(true))
        assertEquals("not done today", habitTodayState(false))
    }

    @Test fun offDashIsLongerButInsideTheDot() {
        assertTrue(OFF_DASH_FRACTION > 0.6f && OFF_DASH_FRACTION < 1f)
    }

    @Test fun rowAndHeaderHeights() {
        assertEquals(44f, ROW_HEIGHT.value, 0f)
        assertEquals(40f, HEADER_HEIGHT.value, 0f)
    }

    @Test fun emptyText() {
        assertEquals("NO HABITS YET - TAP +", HABITS_EMPTY_TEXT)
    }
}
