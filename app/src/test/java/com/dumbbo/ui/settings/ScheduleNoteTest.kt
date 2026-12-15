package com.dumbbo.ui.settings

import com.dumbbo.domain.SleepSchedule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalTime

class ScheduleNoteTest {
    @Test fun equalTimes_warns() =
        assertEquals(
            "EQUAL TIMES: NEVER SLEEPS",
            ScheduleNote.forSchedule(SleepSchedule(LocalTime.of(7, 0), LocalTime.of(7, 0))),
        )

    @Test fun unequalTimes_noNote() =
        assertNull(ScheduleNote.forSchedule(SleepSchedule(LocalTime.of(23, 0), LocalTime.of(6, 30))))
}
