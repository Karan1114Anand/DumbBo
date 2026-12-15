package com.dumbbo.ui.home

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CassetteFitTest {
    @Test fun shortPageIsAlwaysCompact() {
        assertTrue(useCompactCassette(pageHeight = 400f, contentHeight = 0f, fullSlotHeight = 146f, fontScale = 1f))
        assertTrue(useCompactCassette(pageHeight = 460f, contentHeight = 0f, fullSlotHeight = 176f, fontScale = 2f))
    }

    @Test fun contentThatFitsKeepsFullCassette() {
        // 360x798 phone: page ~553dp, full slot ~146dp -> 407dp for content.
        assertFalse(useCompactCassette(553f, 400f, 146f, 1f))
        assertFalse(useCompactCassette(553f, 407f, 146f, 1f))
    }

    @Test fun overflowingContentSwitchesToCompact() {
        assertTrue(useCompactCassette(553f, 408f, 146f, 1f))
        assertTrue(useCompactCassette(553f, 900f, 146f, 1f))
    }

    @Test fun unmeasuredContentNeverForcesCompact() {
        assertFalse(useCompactCassette(553f, 0f, 146f, 1f))
    }

    @Test fun decisionDependsOnHeightsNotHabitCount() {
        // Same content height -> same answer, regardless of what produced it.
        assertEquals(useCompactCassette(600f, 450f, 146f, 1f), useCompactCassette(600f, 450f, 146f, 1f))
        assertFalse(useCompactCassette(600f, 450f, 146f, 1f))
    }

    @Test fun defaultSlotGrowsWithLargeFonts() {
        assertEquals(146f, defaultFullSlot(1f), 0f)
        assertEquals(176f, defaultFullSlot(2f), 0f)
    }

    @Test fun threeHabitsKeepFullCassetteOnOwnersPhoneByBudget() {
        // Revision-2 budget at 360x798, 1.0x: 220dp above the habits + 8 + 40 header + 3 x 44 rows = 400dp.
        val content = 220f + 8f + 40f + 3 * 44f
        assertFalse(useCompactCassette(pageHeight = 553f, contentHeight = content, fullSlotHeight = 146f, fontScale = 1f))
    }
}
