package com.dumbbo.ui.widgets

import com.dumbbo.domain.MoodMath
import com.dumbbo.ui.home.moodLevel

/** The launcher elements that can be placed on the home screen. */
enum class WidgetKind(val tapPage: Int, val opensMood: Boolean = false) {
    CLOCK(0),
    STEPS(0),
    MOOD(0, opensMood = true),
    WALKMAN(1),
    PHOTO(0),
}

/** Pure decisions for the widgets (sizes, labels, geometry mapping, placeholders). No Android types. */
object WidgetMath {
    /** RemoteViews travel through a binder (about 1 MB per transaction): stay well below it. */
    const val MAX_BYTES = 1_000_000L
    const val DEFAULT_SIDE = 300

    /** Added to the next-minute alarm so the clock never fires just before the minute turns. */
    const val TICK_SLACK_MS = 1_000L

    fun bytes(w: Int, h: Int): Long = w.toLong() * h * 4

    /** Scales [wPx] x [hPx] down (keeping the aspect) until the ARGB bitmap fits [maxBytes]; bad input gives a square. */
    fun fit(wPx: Int, hPx: Int, maxBytes: Long = MAX_BYTES): Pair<Int, Int> {
        if (wPx <= 0 || hPx <= 0) return DEFAULT_SIDE to DEFAULT_SIDE
        if (bytes(wPx, hPx) <= maxBytes) return wPx to hPx
        val f = Math.sqrt(maxBytes.toDouble() / bytes(wPx, hPx))
        return maxOf(1, (wPx * f).toInt()) to maxOf(1, (hPx * f).toInt())
    }

    /** Pixels per "dp" of the launcher layout: the design is [refWDp] x [refHDp] dp and is scaled to fit the bitmap. */
    fun unit(wPx: Int, hPx: Int, refWDp: Float, refHDp: Float): Float =
        maxOf(0.05f, minOf(wPx / refWDp, hPx / refHDp))

    /** Milliseconds until the next minute boundary (plus slack), for the inexact clock refresh. */
    fun msToNextMinute(nowMs: Long): Long = 60_000L - Math.floorMod(nowMs, 60_000L) + TICK_SLACK_MS

    /** A fresh live read wins when it has a count; a failed or missing read falls back to a same-day cached count. */
    fun mergeSteps(fresh: com.dumbbo.domain.StepsResult?, cached: com.dumbbo.domain.StepsResult?): com.dumbbo.domain.StepsResult? = when {
        fresh is com.dumbbo.domain.StepsResult.Count -> fresh
        fresh == null || fresh == com.dumbbo.domain.StepsResult.Failed ->
            if (cached is com.dumbbo.domain.StepsResult.Count) cached else fresh ?: cached
        else -> fresh
    }

    /** Which stored photo to show; the widget cannot tick, so it moves on once an hour. */
    fun photoIndex(nowMs: Long, count: Int): Int =
        if (count <= 0) 0 else Math.floorMod(Math.floorDiv(nowMs, 3_600_000L), count.toLong()).toInt()

    /** A stored step count only counts for the day it was read. */
    fun stepsFresh(storedDay: Long, today: Long): Boolean = storedDay == today

    fun moodLabel(score: Double?, prompt: Boolean): String =
        (if (score == null) "MOOD" else MoodMath.nearestWord(score).name.uppercase()) + (if (prompt) " ●" else "")

    // Same tables as the Home MoodWidget: one picture, mood shows as colour.
    private val SATURATION = floatArrayOf(0.15f, 0.5f, 0.8f, 1f, 1f)
    private val ALPHA = floatArrayOf(0.6f, 0.75f, 0.9f, 1f, 1f)
    fun moodSaturation(level: Int): Float = SATURATION[if (level in 0..4) level else 2]
    fun moodAlpha(level: Int): Float = ALPHA[if (level in 0..4) level else 2]
    fun moodLevelOf(score: Double?): Int = moodLevel(score)

    /** Left edge (any unit) of the NOW pill: centred under the tick, kept inside the bar. Same as the Home timeline. */
    fun pillLeft(now: Float, width: Float, pill: Float): Float =
        (width * now.coerceIn(0f, 1f) - pill / 2).coerceIn(0f, maxOf(0f, width - pill))

    /** Tape-head strip width: 84 percent of the cassette, at least 212 (four 48 slots + slants), never wider than it. */
    fun stripWidth(cassetteWidth: Float): Float = minOf(cassetteWidth, maxOf(0.84f * cassetteWidth, 212f))

    enum class WalkKind { NO_ACCESS, IDLE, ACTIVE }

    /** Text lines inside the cassette label; same rules as the mini cassette. */
    fun walkmanLines(kind: WalkKind, title: String, artist: String): List<String> = when (kind) {
        WalkKind.NO_ACCESS -> listOf("WALKMAN", "TAP TO SET UP")
        WalkKind.IDLE -> listOf("WALKMAN", "NOTHING PLAYING")
        WalkKind.ACTIVE -> {
            val t = title.trim().ifEmpty { "UNKNOWN" }.uppercase()
            val a = artist.trim().uppercase()
            listOf(if (a.isEmpty()) t else "$t - $a")
        }
    }
}
