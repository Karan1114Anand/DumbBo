package com.dumbbo.domain

import java.time.LocalTime
import java.time.ZonedDateTime

enum class FocusMode { SIMPLE, NORMAL }

enum class Presence { AWAKE, SLEEP }

data class SleepSchedule(val bedtime: LocalTime, val wake: LocalTime)

data class ManualPresence(val presence: Presence, val setAt: ZonedDateTime)
