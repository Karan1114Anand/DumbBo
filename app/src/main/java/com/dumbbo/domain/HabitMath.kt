package com.dumbbo.domain

import java.time.LocalDate
import java.time.YearMonth

object HabitMath {
    const val MAX_NAME = 30
    private const val DOTS = 7

    /** True if [day] (epoch day) falls on a weekday the habit is scheduled for. */
    fun isScheduled(h: Habit, day: Long): Boolean =
        (h.weekdays shr LocalDate.ofEpochDay(day).dayOfWeek.ordinal) and 1 == 1

    /**
     * Consecutive done days, counting scheduled days only. Unscheduled days that are not done are
     * skipped (they neither add nor break the run); an unscheduled day that IS done counts as a bonus
     * day (+1). The run ends at today if today is done. If today is scheduled but not done it is
     * skipped, so the run ending at the previous day still counts (not broken until a scheduled day
     * is fully missed). A scheduled day that is not done ends the run. 0 if nothing qualifies.
     */
    fun streak(h: Habit, today: Long): Int {
        val oldest = h.doneDays.minOrNull() ?: return 0
        var day = today
        var n = 0
        while (day >= oldest) {
            when {
                day in h.doneDays -> n++
                day == today -> Unit
                isScheduled(h, day) -> break
            }
            day--
        }
        return n
    }

    /** Seven states, oldest first, last one is today. */
    fun lastSevenDots(h: Habit, today: Long): List<DotState> =
        (DOTS - 1 downTo 0).map {
            val d = today - it
            when {
                d in h.doneDays -> DotState.DONE
                isScheduled(h, d) -> DotState.MISSED
                else -> DotState.OFF
            }
        }

    /** Flips [day]; days after [today] are ignored. */
    fun toggle(h: Habit, day: Long, today: Long): Habit {
        if (day > today) return h
        val days = if (day in h.doneDays) h.doneDays - day else h.doneDays + day
        return h.copy(doneDays = days)
    }

    /** One cell per day of the month; [month] is 1..12. */
    fun monthGrid(h: Habit, year: Int, month: Int, today: Long): List<MonthCell> {
        val first = LocalDate.of(year, month, 1).toEpochDay()
        val length = YearMonth.of(year, month).lengthOfMonth()
        return (1..length).map { d ->
            val epoch = first + d - 1
            MonthCell(d, epoch in h.doneDays, epoch > today, isScheduled(h, epoch))
        }
    }

    private fun Char.isFormatOrSeparator(): Boolean =
        when (Character.getType(this).toByte()) {
            Character.FORMAT, Character.LINE_SEPARATOR, Character.PARAGRAPH_SEPARATOR -> true
            else -> false
        }

    private fun Char.isJoiner() = this == '\u200D' || this == '\u200C'

    private fun Char?.isJoinable(): Boolean =
        this != null && !isISOControl() && !isFormatOrSeparator() && !isWhitespace()

    /**
     * Trim, drop control, format (zero-width, bidi overrides) and line/paragraph separator characters,
     * null if empty, cut to [MAX_NAME] chars (no split surrogate). ZWJ/ZWNJ survive only between two
     * ordinary characters (emoji sequences), never at an edge or next to whitespace or another format char.
     */
    fun sanitizeName(raw: String): String? {
        val t = raw.trim()
        val sb = StringBuilder(t.length)
        for (i in t.indices) {
            val c = t[i]
            val keep = when {
                c.isISOControl() -> false
                c.isJoiner() -> t.getOrNull(i - 1).isJoinable() && t.getOrNull(i + 1).isJoinable()
                else -> !c.isFormatOrSeparator()
            }
            if (keep) sb.append(c)
        }
        val cleaned = sb.toString().trim()
        if (cleaned.isEmpty()) return null
        if (cleaned.length <= MAX_NAME) return cleaned
        var end = MAX_NAME
        if (cleaned[end - 1].isHighSurrogate() && cleaned[end].isLowSurrogate()) end--
        return cleaned.substring(0, end).trimEnd().ifEmpty { null }
    }
}
