package com.dumbbo.app

import com.dumbbo.data.Pending
import com.dumbbo.domain.SleepSchedule
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

class MoodWaterSchedulerTest {
    private val sched = SleepSchedule(LocalTime.of(23, 0), LocalTime.of(6, 30))
    private val stale = Pending(moodPending = true, waterPending = true, waterSnoozeAtMillis = 5L, lastMoodMillis = 7L)
    private fun at(h: Int, m: Int) = ZonedDateTime.of(LocalDate.of(2026, 12, 15), LocalTime.of(h, m), ZoneId.of("UTC"))

    @Test fun clearsFlagsAndSnoozeWhenAsleepKeepsHistory() =
        assertEquals(Pending(lastMoodMillis = 7L), MoodWaterScheduler.clearedWhenAsleep(stale, sched, at(2, 0)))

    @Test fun keepsEverythingWhenAwake() =
        assertEquals(stale, MoodWaterScheduler.clearedWhenAsleep(stale, sched, at(12, 0)))
}
