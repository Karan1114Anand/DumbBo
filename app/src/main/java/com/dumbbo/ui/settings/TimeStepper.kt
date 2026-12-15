package com.dumbbo.ui.settings

import java.time.LocalTime

/** Pure 24h wrap-around stepping for the sleep-schedule steppers. */
object TimeStepper {
    /** Moves by whole minutes, carrying into the hour and wrapping at midnight. */
    fun minutes(t: LocalTime, delta: Int): LocalTime = t.plusMinutes(delta.toLong())

    /** Moves by whole hours, keeping the minutes and wrapping at midnight. */
    fun hours(t: LocalTime, delta: Int): LocalTime = t.plusHours(delta.toLong())
}

object ScheduleNote {
    /** A warning line when the schedule can never sleep, else null. */
    fun forSchedule(s: com.dumbbo.domain.SleepSchedule): String? =
        if (s.bedtime == s.wake) "EQUAL TIMES: NEVER SLEEPS" else null
}
