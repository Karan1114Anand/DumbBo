package com.dumbbo.domain

import org.junit.Assert.assertEquals
import org.junit.Test

class StepDotsTest {
    @Test fun filledFloorsProgress() {
        assertEquals(0, StepDots.filled(0, 10000))
        assertEquals(5, StepDots.filled(4250, 10000))
        assertEquals(6, StepDots.filled(5000, 10000))
        assertEquals(11, StepDots.filled(9999, 10000))
        assertEquals(12, StepDots.filled(10000, 10000))
        assertEquals(12, StepDots.filled(25000, 10000))
    }

    @Test fun negativeStepsTreatedAsZero() = assertEquals(0, StepDots.filled(-5, 10000))

    @Test fun invalidGoalGivesZeroWithoutThrowing() {
        assertEquals(0, StepDots.filled(100, 0))
        assertEquals(0, StepDots.filled(100, -5))
    }

    @Test fun hugeStepsDoNotOverflow() = assertEquals(12, StepDots.filled(Long.MAX_VALUE, 10000))

    @Test fun labelFormatsWithEnglishGrouping() {
        assertEquals("STEPS: 4,250 / 10,000", StepDots.label(4250, 10000))
        assertEquals("STEPS: 0 / 8,000", StepDots.label(0, 8000))
        assertEquals("STEPS: 1,234,567 / 10,000", StepDots.label(1234567, 10000))
        assertEquals("STEPS: 0 / 10,000", StepDots.label(-3, 10000))
    }
}
