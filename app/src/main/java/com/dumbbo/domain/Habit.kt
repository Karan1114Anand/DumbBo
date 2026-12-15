package com.dumbbo.domain

/**
 * A habit with the set of epoch days (LocalDate.toEpochDay) on which it was done.
 * [weekdays] is the schedule bitmask: bit 0 = Monday .. bit 6 = Sunday ([java.time.DayOfWeek.ordinal]).
 * [reminderMinute] is an optional reminder time in minutes since local midnight (0..1439).
 */
data class Habit(
    val id: String,
    val name: String,
    val doneDays: Set<Long>,
    val weekdays: Int = ALL_DAYS,
    val reminderMinute: Int? = null,
) {
    companion object {
        const val ALL_DAYS = 0b1111111
    }
}

/** Dot for one day: done, missed (scheduled, not done) or off (unscheduled, not done). */
enum class DotState { DONE, MISSED, OFF }

data class MonthCell(val dayOfMonth: Int, val done: Boolean, val isFuture: Boolean, val scheduled: Boolean = true)
