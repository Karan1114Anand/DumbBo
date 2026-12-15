package com.dumbbo.domain

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters

/** One saved check-in: when, and the (multi-selected) word names. */
data class CheckIn(val epochMillis: Long, val words: List<String>)

enum class Trend { UP, FLAT, DOWN }

/** Pure mood math. Days are local days in the zone passed in (DST-safe: dates come from the instant, never from adding 24 h). */
object MoodMath {
    /** Changes smaller than this (on the -2..2 scale) read as FLAT. */
    const val TREND_DEAD_BAND = 0.25
    const val LOW_STREAK_DAYS = 3
    private val LOW_WORDS = setOf("low", "depressed")

    /** Mean mood of the known words in [words]; unknown names are ignored; null when none are known. */
    fun average(words: List<String>): Double? {
        val moods = words.mapNotNull { MoodWords.byName(it)?.mood }
        return if (moods.isEmpty()) null else moods.average()
    }

    /** The word whose mood is closest to [score] (ties go to the earlier word in the table). */
    fun nearestWord(score: Double): MoodWord {
        val s = if (score.isNaN()) 0.0 else score
        return MoodWords.all.minBy { Math.abs(it.mood - s) }
    }

    fun localDate(epochMillis: Long, zone: ZoneId): LocalDate =
        Instant.ofEpochMilli(epochMillis).atZone(zone).toLocalDate()

    /** Daily score = mean of that local day's check-in scores. Check-ins with no known word are ignored. Sorted by date. */
    fun dailyScores(checkIns: List<CheckIn>, zone: ZoneId): Map<LocalDate, Double> {
        val perDay = HashMap<LocalDate, MutableList<Double>>()
        for (c in checkIns) {
            val a = average(c.words) ?: continue
            perDay.getOrPut(localDate(c.epochMillis, zone)) { ArrayList() }.add(a)
        }
        return perDay.entries.sortedBy { it.key }.associate { it.key to it.value.average() }
    }

    /** Weekly score = mean of the DAILY scores in the ISO week; keyed by the Monday of the week. */
    fun weeklyScores(daily: Map<LocalDate, Double>): Map<LocalDate, Double> =
        meanBy(daily) { it.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)) }

    /** Monthly score = mean of the DAILY scores in the month (not the mean of weekly scores). */
    fun monthlyScores(daily: Map<LocalDate, Double>): Map<YearMonth, Double> =
        meanBy(daily) { YearMonth.from(it) }

    private fun <K : Comparable<K>> meanBy(daily: Map<LocalDate, Double>, key: (LocalDate) -> K): Map<K, Double> {
        val groups = HashMap<K, MutableList<Double>>()
        for ((d, v) in daily) groups.getOrPut(key(d)) { ArrayList() }.add(v)
        return groups.entries.sortedBy { it.key }.associate { it.key to it.value.average() }
    }

    /** Current vs previous period; FLAT when either is missing or the change is within the dead-band. */
    fun trend(current: Double?, previous: Double?): Trend {
        if (current == null || previous == null) return Trend.FLAT
        val d = current - previous
        return when {
            d > TREND_DEAD_BAND -> Trend.UP
            d < -TREND_DEAD_BAND -> Trend.DOWN
            else -> Trend.FLAT
        }
    }

    /**
     * True when each of the last [days] consecutive calendar days has a daily nearest word of low or depressed.
     * The run must end on [today] or yesterday (a longer silence ends the streak), and a missing day breaks it.
     */
    fun lowStreak(dailyWords: Map<LocalDate, String>, today: LocalDate, days: Int = LOW_STREAK_DAYS): Boolean {
        if (days <= 0) return false
        val last = dailyWords.keys.filter { !it.isAfter(today) }.maxOrNull() ?: return false
        if (last.isBefore(today.minusDays(1))) return false
        return (0 until days).all { dailyWords[last.minusDays(it.toLong())] in LOW_WORDS }
    }

    /** Daily nearest-word map from daily scores, ready for [lowStreak]. */
    fun dailyWords(daily: Map<LocalDate, Double>): Map<LocalDate, String> =
        daily.mapValues { nearestWord(it.value).name }
}
