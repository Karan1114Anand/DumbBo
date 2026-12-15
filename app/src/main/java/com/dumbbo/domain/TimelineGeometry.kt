package com.dumbbo.domain

import java.time.Duration
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

enum class SegmentKind { SLEEP, ELAPSED, REMAINING }

/** Fractions of the day in 0f..1f, start < end. */
data class Segment(val kind: SegmentKind, val start: Float, val end: Float)

/** How the elapsed-time fill of the day bar is drawn: solid while Awake, dashed while Asleep. */
enum class FillStyle { SOLID, DASHED }

data class Timeline(val segments: List<Segment>, val now: Float)

object TimelineGeometry {
    /** The fill follows the CURRENT mode (resolved presence, manual choice included), never the schedule position. */
    fun fillStyle(presence: Presence): FillStyle = if (presence == Presence.AWAKE) FillStyle.SOLID else FillStyle.DASHED

    /**
     * The day runs from local midnight to the next local midnight, measured in real elapsed time
     * (a 23 h or 25 h DST day is the full bar). Sleep is [bedtime, wake), crossing midnight when
     * bedtime > wake; bedtime == wake means no sleep (matches PresenceResolver).
     */
    fun build(schedule: SleepSchedule, now: ZonedDateTime): Timeline {
        val zone = now.zone
        val date = now.toLocalDate()
        val start = date.atStartOfDay(zone)
        val end = date.plusDays(1).atStartOfDay(zone)
        val totalMs = Duration.between(start, end).toMillis().toDouble()

        fun clamp(t: ZonedDateTime) = when {
            t.isBefore(start) -> start
            t.isAfter(end) -> end
            else -> t
        }
        fun frac(t: ZonedDateTime): Float =
            (Duration.between(start, clamp(t)).toMillis() / totalMs).toFloat().coerceIn(0f, 1f)

        val bed = clamp(ZonedDateTime.of(date, schedule.bedtime, zone))
        val wake = clamp(ZonedDateTime.of(date, schedule.wake, zone))
        val nowC = clamp(now)

        val sleep: List<Pair<ZonedDateTime, ZonedDateTime>> = when {
            schedule.bedtime == schedule.wake -> emptyList()
            schedule.bedtime < schedule.wake -> listOf(bed to wake)
            else -> listOf(start to wake, bed to end)
        }

        // Ordered intervals tagged by kind; waking gaps are split at now.
        val raw = mutableListOf<Triple<SegmentKind, ZonedDateTime, ZonedDateTime>>()
        fun addWaking(a: ZonedDateTime, b: ZonedDateTime) {
            if (!a.isBefore(b)) return
            when {
                !nowC.isAfter(a) -> raw += Triple(SegmentKind.REMAINING, a, b)
                !nowC.isBefore(b) -> raw += Triple(SegmentKind.ELAPSED, a, b)
                else -> {
                    raw += Triple(SegmentKind.ELAPSED, a, nowC)
                    raw += Triple(SegmentKind.REMAINING, nowC, b)
                }
            }
        }
        var cursor = start
        for ((s, e) in sleep) {
            addWaking(cursor, s)
            raw += Triple(SegmentKind.SLEEP, s, e)
            cursor = e
        }
        addWaking(cursor, end)

        val segments = raw.map { (k, a, b) -> Segment(k, frac(a), frac(b)) }
            .filter { it.start < it.end }
        return Timeline(segments, frac(nowC))
    }

    /**
     * Fractions (0..1) of the real day [day] at which habits scheduled that weekday have a reminder,
     * sorted and de-duplicated. Real elapsed time, so a DST day still spans the full bar.
     */
    fun reminderDots(habits: List<Habit>, day: LocalDate, zone: ZoneId): List<Float> {
        val start = day.atStartOfDay(zone)
        val totalMs = Duration.between(start, day.plusDays(1).atStartOfDay(zone)).toMillis().toDouble()
        return habits
            .filter { HabitMath.isScheduled(it, day.toEpochDay()) }
            .mapNotNull { h ->
                val m = h.reminderMinute?.takeIf { it in 0..1439 } ?: return@mapNotNull null
                val t = ZonedDateTime.of(day, LocalTime.of(m / 60, m % 60), zone)
                (Duration.between(start, t).toMillis() / totalMs).toFloat().coerceIn(0f, 1f)
            }
            .distinct()
            .sorted()
    }
}
