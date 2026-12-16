package com.dumbbo.ui.home

import com.dumbbo.domain.DotState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HabitsLineTest {
    private fun row(last: DotState, streak: Int) = HabitRow("i", "n", listOf(DotState.MISSED, last), streak)

    @Test fun empty_hidden() = assertNull(habitsLine(emptyList()))
    @Test fun allOff_hidden() = assertNull(habitsLine(listOf(row(DotState.OFF, 0))))
    @Test fun countsDoneOverScheduledAndBestStreak() {
        val rows = listOf(row(DotState.DONE, 6), row(DotState.MISSED, 2), row(DotState.DONE, 1), row(DotState.OFF, 9))
        assertEquals("HABITS: 2 / 3   STREAK: 9", habitsLine(rows))
    }
}
