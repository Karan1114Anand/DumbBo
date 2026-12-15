package com.dumbbo.ui.mood

import com.dumbbo.domain.CheckIn
import com.dumbbo.domain.MoodGroup
import com.dumbbo.domain.MoodMath
import com.dumbbo.domain.MoodWords
import com.dumbbo.domain.Trend
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.TemporalAdjusters
import java.util.Locale

/** Saved route of the mood screens: null = closed (Home), "checkin" or "history". */
enum class MoodRoute(val key: String) {
    CHECKIN("checkin"),
    HISTORY("history"),
    ;

    companion object {
        fun decode(key: String?): MoodRoute? = entries.firstOrNull { it.key == key }
    }
}

/** Back from a mood screen: history returns to the check-in, the check-in closes. */
fun MoodRoute.back(): MoodRoute? = if (this == MoodRoute.HISTORY) MoodRoute.CHECKIN else null

object MoodUiLogic {
    const val TITLE = "HOW ARE YOU FEELING?"
    const val PICK_ONE = "PICK AT LEAST ONE"
    const val COULD_NOT_SAVE = "COULD NOT SAVE"
    const val EMPTY = "NO CHECK-INS YET"

    fun groupLabel(g: MoodGroup): String = when (g) {
        MoodGroup.GOOD -> "GOOD"
        MoodGroup.NEUTRAL -> "OKAY"
        MoodGroup.BAD -> "LOW"
    }

    /** The three labelled groups in UI order, each with its word names. */
    fun groups(): List<Pair<String, List<String>>> =
        MoodGroup.entries.map { groupLabel(it) to MoodWords.group(it).map { w -> w.name } }

    /** Button text of a word (uppercase). */
    fun wordLabel(name: String): String = name.uppercase(Locale.ENGLISH)

    /** Selection kept as a comma string (saveable); toggling keeps table order and ignores unknown words. */
    fun toggle(selectedCsv: String, word: String): String {
        val set = decode(selectedCsv).toMutableSet()
        if (!set.add(word)) set.remove(word)
        return encode(set)
    }

    fun decode(csv: String): List<String> {
        val set = csv.split(',').filter { it.isNotEmpty() }.toSet()
        return MoodWords.all.map { it.name }.filter { it in set }
    }

    private fun encode(set: Set<String>): String =
        MoodWords.all.map { it.name }.filter { it in set }.joinToString(",")

    /** The message under SAVE after an attempt; null when it worked. */
    fun saveMessage(selectedCount: Int, ok: Boolean): String? = when {
        ok -> null
        selectedCount == 0 -> PICK_ONE
        else -> COULD_NOT_SAVE
    }

    fun nameOrThere(name: String): String = name.trim().ifEmpty { "there" }

    fun popupText(name: String): String = "Hey ${nameOrThere(name)}, drink some water"

    fun moodButtonLabel(prompt: Boolean): String = if (prompt) "MOOD ●" else "MOOD"
}

enum class HistoryPeriod(val label: String, val count: Int) {
    DAY("DAY", 14),
    WEEK("WEEK", 12),
    MONTH("MONTH", 12),
}

/** One list row; [score] and [word] are null for a period without check-ins. */
data class HistoryRow(
    val label: String,
    val word: String?,
    val score: Double?,
    val trend: Trend,
    val checkIns: Int,
)

object MoodHistoryLogic {
    private val DAY_FMT = DateTimeFormatter.ofPattern("EEE d MMM", Locale.ENGLISH)
    private val WEEK_FMT = DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH)
    private val MONTH_FMT = DateTimeFormatter.ofPattern("MMM yyyy", Locale.ENGLISH)

    /** Tab labels in order. */
    fun tabs(): List<String> = HistoryPeriod.entries.map { it.label }

    fun decodePeriod(name: String?): HistoryPeriod = HistoryPeriod.entries.firstOrNull { it.name == name } ?: HistoryPeriod.DAY

    /** Score in -2..2 as a 0..1 bar fraction; null (no data) is empty; out-of-range is clamped. */
    fun barFraction(score: Double?): Float {
        if (score == null || score.isNaN()) return 0f
        return ((score + 2.0) / 4.0).coerceIn(0.0, 1.0).toFloat()
    }

    fun trendGlyph(t: Trend): String = when (t) {
        Trend.UP -> "^"
        Trend.FLAT -> "-"
        Trend.DOWN -> "v"
    }

    fun dayLabel(d: LocalDate, today: LocalDate): String =
        if (d == today) "TODAY" else d.format(DAY_FMT).uppercase(Locale.ENGLISH)

    fun weekLabel(monday: LocalDate): String = "WK " + monday.format(WEEK_FMT).uppercase(Locale.ENGLISH)

    fun monthLabel(m: YearMonth): String = m.format(MONTH_FMT).uppercase(Locale.ENGLISH)

    /** True when there is at least one check-in with a known word (the empty state otherwise). */
    fun hasData(checkIns: List<CheckIn>): Boolean = checkIns.any { MoodMath.average(it.words) != null }

    /** Rows newest first for [period], ending at [today]'s day, week or month. */
    fun rows(period: HistoryPeriod, checkIns: List<CheckIn>, zone: ZoneId, today: LocalDate): List<HistoryRow> {
        val daily = MoodMath.dailyScores(checkIns, zone)
        val perDay = HashMap<LocalDate, Int>()
        for (c in checkIns) {
            if (MoodMath.average(c.words) == null) continue
            perDay.merge(MoodMath.localDate(c.epochMillis, zone), 1, Int::plus)
        }
        return when (period) {
            HistoryPeriod.DAY -> {
                val days = (0 until period.count).map { today.minusDays(it.toLong()) }
                days.map { d -> row(dayLabel(d, today), daily[d], daily[d.minusDays(1)], perDay[d] ?: 0) }
            }
            HistoryPeriod.WEEK -> {
                val weekly = MoodMath.weeklyScores(daily)
                val thisMonday = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
                (0 until period.count).map { thisMonday.minusWeeks(it.toLong()) }.map { m ->
                    val n = (0L..6L).sumOf { perDay[m.plusDays(it)] ?: 0 }
                    row(weekLabel(m), weekly[m], weekly[m.minusWeeks(1)], n)
                }
            }
            HistoryPeriod.MONTH -> {
                val monthly = MoodMath.monthlyScores(daily)
                val thisMonth = YearMonth.from(today)
                (0 until period.count).map { thisMonth.minusMonths(it.toLong()) }.map { m ->
                    val n = perDay.entries.filter { YearMonth.from(it.key) == m }.sumOf { it.value }
                    row(monthLabel(m), monthly[m], monthly[m.minusMonths(1)], n)
                }
            }
        }
    }

    private fun row(label: String, score: Double?, prev: Double?, n: Int) = HistoryRow(
        label = label,
        word = score?.let { MoodMath.nearestWord(it).name.uppercase(Locale.ENGLISH) },
        score = score,
        trend = MoodMath.trend(score, prev),
        checkIns = n,
    )
}
