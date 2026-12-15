package com.dumbbo.ui.settings

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalTime

class TimeStepperTest {
    @Test fun minutePlusWrapsPastMidnight() =
        assertEquals(LocalTime.of(0, 0), TimeStepper.minutes(LocalTime.of(23, 59), 1))

    @Test fun minuteMinusWrapsBackwards() =
        assertEquals(LocalTime.of(23, 59), TimeStepper.minutes(LocalTime.of(0, 0), -1))

    @Test fun hourMinusWrapsBackwards() =
        assertEquals(LocalTime.of(23, 0), TimeStepper.hours(LocalTime.of(0, 0), -1))

    @Test fun hourPlusWrapsForwards() =
        assertEquals(LocalTime.of(0, 30), TimeStepper.hours(LocalTime.of(23, 30), 1))

    @Test fun hourStepKeepsMinutes() =
        assertEquals(LocalTime.of(8, 45), TimeStepper.hours(LocalTime.of(7, 45), 1))
}
