package com.dumbbo.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.YearMonth
import java.time.ZoneId

class MoodMathTest {
    private val utc = ZoneId.of("UTC")
    private fun at(zone: ZoneId, y: Int, m: Int, d: Int, h: Int = 12, min: Int = 0) =
        LocalDateTime.of(y, m, d, h, min).atZone(zone).toInstant().toEpochMilli()

    private fun ci(t: Long, vararg w: String) = CheckIn(t, w.toList())
    private fun d(y: Int, m: Int, day: Int) = LocalDate.of(y, m, day)

    @Test fun wordTableIsComplete() {
        assertEquals(13, MoodWords.all.size)
        assertEquals(listOf("happy", "pumped", "calm", "content"), MoodWords.group(MoodGroup.GOOD).map { it.name })
        assertEquals(listOf("okay", "bored", "tired"), MoodWords.group(MoodGroup.NEUTRAL).map { it.name })
        assertEquals(
            listOf("tense", "anxious", "angry", "sad", "low", "depressed"),
            MoodWords.group(MoodGroup.BAD).map { it.name },
        )
        assertEquals(13, MoodWords.all.map { it.name }.toSet().size)
        for (w in MoodWords.all) {
            assertTrue(w.name, w.mood in -2.0..2.0 && w.energy in -2.0..2.0)
            when (w.group) {
                MoodGroup.GOOD -> assertTrue(w.name, w.mood in 1.0..2.0)
                MoodGroup.NEUTRAL -> assertEquals(w.name, 0.0, w.mood, 0.0)
                MoodGroup.BAD -> assertTrue(w.name, w.mood in -2.0..-1.0)
            }
        }
        assertEquals("sad", MoodWords.byName("sad")?.name)
        assertNull(MoodWords.byName("ecstatic"))
    }

    @Test fun averageOfSelection() {
        assertNull(MoodMath.average(emptyList()))
        assertNull(MoodMath.average(listOf("nope")))
        assertEquals(2.0, MoodMath.average(listOf("pumped"))!!, 1e-9)
        assertEquals(0.0, MoodMath.average(listOf("pumped", "depressed"))!!, 1e-9)
        assertEquals(2.0, MoodMath.average(listOf("pumped", "nope"))!!, 1e-9)
    }

    @Test fun nearestWordMapsEveryWordToItself() {
        for (w in MoodWords.group(MoodGroup.GOOD) + MoodWords.group(MoodGroup.BAD)) {
            assertEquals(w.name, MoodMath.nearestWord(w.mood).name)
        }
        assertEquals("okay", MoodMath.nearestWord(0.0).name)
        assertEquals("depressed", MoodMath.nearestWord(-50.0).name)
        assertEquals("pumped", MoodMath.nearestWord(9.0).name)
        assertEquals("okay", MoodMath.nearestWord(Double.NaN).name)
    }

    @Test fun emptyInputs() {
        assertTrue(MoodMath.dailyScores(emptyList(), utc).isEmpty())
        assertTrue(MoodMath.weeklyScores(emptyMap()).isEmpty())
        assertTrue(MoodMath.monthlyScores(emptyMap()).isEmpty())
        assertFalse(MoodMath.lowStreak(emptyMap(), d(2026, 12, 15)))
        assertEquals(Trend.FLAT, MoodMath.trend(null, null))
        assertEquals(Trend.FLAT, MoodMath.trend(1.0, null))
        assertEquals(Trend.FLAT, MoodMath.trend(null, 1.0))
    }

    @Test fun oneCheckInGivesOneDayWeekMonth() {
        val daily = MoodMath.dailyScores(listOf(ci(at(utc, 2026, 12, 15), "happy")), utc)
        assertEquals(mapOf(d(2026, 12, 15) to 1.7), daily)
        assertEquals(mapOf(d(2026, 12, 14) to 1.7), MoodMath.weeklyScores(daily))
        assertEquals(mapOf(YearMonth.of(2026, 12) to 1.7), MoodMath.monthlyScores(daily))
    }

    @Test fun dailyIsMeanOfThatDaysCheckIns() {
        val daily = MoodMath.dailyScores(
            listOf(
                ci(at(utc, 2026, 12, 15, 9), "pumped"),
                ci(at(utc, 2026, 12, 15, 15), "okay"),
                ci(at(utc, 2026, 12, 15, 18), "nope"), // ignored
                ci(at(utc, 2026, 12, 16, 9), "sad"),
            ),
            utc,
        )
        assertEquals(1.0, daily[d(2026, 12, 15)]!!, 1e-9)
        assertEquals(-1.5, daily[d(2026, 12, 16)]!!, 1e-9)
    }

    @Test fun weekIsMeanOfDailyNotOfCheckIns() {
        // Monday has 3 check-ins (pumped), Tuesday has 1 (depressed): mean of daily = 0, mean of check-ins would be 1.
        val c = listOf(
            ci(at(utc, 2026, 12, 14, 8), "pumped"),
            ci(at(utc, 2026, 12, 14, 12), "pumped"),
            ci(at(utc, 2026, 12, 14, 16), "pumped"),
            ci(at(utc, 2026, 12, 15, 12), "depressed"),
        )
        val weekly = MoodMath.weeklyScores(MoodMath.dailyScores(c, utc))
        assertEquals(mapOf(d(2026, 12, 14) to 0.0), weekly)
    }

    @Test fun isoWeekBoundarySundayVsMonday() {
        val daily = mapOf(d(2026, 12, 13) to 1.0, d(2026, 12, 14) to -1.0) // Sunday, Monday
        val weekly = MoodMath.weeklyScores(daily)
        assertEquals(mapOf(d(2026, 12, 7) to 1.0, d(2026, 12, 14) to -1.0), weekly)
    }

    @Test fun isoWeekAcrossYearEnd() {
        // 2026-12-31 (Thu) and 2027-01-01 (Fri) share the week starting Monday 2026-12-28.
        val weekly = MoodMath.weeklyScores(mapOf(d(2026, 12, 31) to 2.0, d(2027, 1, 1) to 0.0))
        assertEquals(mapOf(d(2026, 12, 28) to 1.0), weekly)
    }

    @Test fun monthIsMeanOfDailyNotOfWeekly() {
        // Week 1 has one day (2.0); week 2 has three days (0.0 each). Mean of weekly = 1.0, mean of daily = 0.5.
        val daily = mapOf(
            d(2026, 12, 6) to 2.0, // Sunday, own week
            d(2026, 12, 7) to 0.0, d(2026, 12, 8) to 0.0, d(2026, 12, 9) to 0.0,
        )
        assertEquals(0.5, MoodMath.monthlyScores(daily)[YearMonth.of(2026, 12)]!!, 1e-9)
        assertEquals(1.0, MoodMath.weeklyScores(daily).values.average(), 1e-9)
    }

    @Test fun monthBoundariesSplit() {
        val daily = mapOf(d(2026, 11, 30) to -2.0, d(2026, 12, 1) to 2.0)
        val m = MoodMath.monthlyScores(daily)
        assertEquals(-2.0, m[YearMonth.of(2026, 11)]!!, 1e-9)
        assertEquals(2.0, m[YearMonth.of(2026, 12)]!!, 1e-9)
        assertEquals(listOf(YearMonth.of(2026, 11), YearMonth.of(2026, 12)), m.keys.toList())
    }

    @Test fun missingDaysAreSimplyAbsent() {
        val daily = mapOf(d(2026, 12, 1) to 2.0, d(2026, 12, 20) to 0.0)
        assertEquals(1.0, MoodMath.monthlyScores(daily)[YearMonth.of(2026, 12)]!!, 1e-9)
    }

    @Test fun midnightBoundaryUsesLocalZone() {
        val ist = ZoneId.of("Asia/Kolkata")
        val t = at(ist, 2026, 12, 15, 0, 30) // 19:00 UTC on the 14th
        assertEquals(d(2026, 12, 15), MoodMath.dailyScores(listOf(ci(t, "calm")), ist).keys.single())
        assertEquals(d(2026, 12, 14), MoodMath.dailyScores(listOf(ci(t, "calm")), utc).keys.single())
    }

    @Test fun springForwardDayIsOneDay() {
        val ny = ZoneId.of("America/New_York") // 2026-03-08 has 23 hours
        val c = listOf(
            ci(at(ny, 2026, 3, 7, 23, 30), "sad"),
            ci(at(ny, 2026, 3, 8, 0, 30), "happy"),
            ci(at(ny, 2026, 3, 8, 23, 30), "happy"),
            ci(at(ny, 2026, 3, 9, 0, 30), "sad"),
        )
        val daily = MoodMath.dailyScores(c, ny)
        assertEquals(listOf(d(2026, 3, 7), d(2026, 3, 8), d(2026, 3, 9)), daily.keys.toList())
        assertEquals(1.7, daily[d(2026, 3, 8)]!!, 1e-9)
    }

    @Test fun fallBackDayHoldsBothRepeatedHours() {
        val ny = ZoneId.of("America/New_York") // 2026-11-01 has 25 hours; 01:30 happens twice
        val first = LocalDateTime.of(2026, 11, 1, 1, 30).atZone(ny).withEarlierOffsetAtOverlap().toInstant().toEpochMilli()
        val second = LocalDateTime.of(2026, 11, 1, 1, 30).atZone(ny).withLaterOffsetAtOverlap().toInstant().toEpochMilli()
        assertEquals(3_600_000L, second - first)
        val daily = MoodMath.dailyScores(listOf(ci(first, "pumped"), ci(second, "okay")), ny)
        assertEquals(mapOf(d(2026, 11, 1) to 1.0), daily)
    }

    @Test fun trendDeadBand() {
        assertEquals(Trend.UP, MoodMath.trend(1.0, 0.5))
        assertEquals(Trend.DOWN, MoodMath.trend(0.0, 0.5))
        assertEquals(Trend.FLAT, MoodMath.trend(0.6, 0.5))
        assertEquals(Trend.FLAT, MoodMath.trend(0.75, 0.5)) // exactly the band: flat
        assertEquals(Trend.FLAT, MoodMath.trend(0.25, 0.5))
    }

    private val today = d(2026, 12, 15)
    private fun words(vararg p: Pair<LocalDate, String>) = mapOf(*p)

    @Test fun lowStreakThreeLowDays() {
        assertTrue(
            MoodMath.lowStreak(
                words(today.minusDays(2) to "low", today.minusDays(1) to "depressed", today to "low"),
                today,
            ),
        )
    }

    @Test fun lowStreakNeedsThreeDays() {
        assertFalse(MoodMath.lowStreak(words(today.minusDays(1) to "low", today to "low"), today))
        assertFalse(MoodMath.lowStreak(words(today.minusDays(2) to "okay", today.minusDays(1) to "low", today to "low"), today))
        assertFalse(MoodMath.lowStreak(words(today.minusDays(2) to "low", today.minusDays(1) to "sad", today to "low"), today))
    }

    @Test fun lowStreakGapBreaksIt() {
        assertFalse(MoodMath.lowStreak(words(today.minusDays(3) to "low", today.minusDays(1) to "low", today to "low"), today))
    }

    @Test fun lowStreakMayEndYesterdayButNotEarlier() {
        val y = today.minusDays(1)
        assertTrue(MoodMath.lowStreak(words(y.minusDays(2) to "low", y.minusDays(1) to "low", y to "depressed"), today))
        val old = today.minusDays(2)
        assertFalse(MoodMath.lowStreak(words(old.minusDays(2) to "low", old.minusDays(1) to "low", old to "low"), today))
    }

    @Test fun lowStreakIgnoresFutureDaysAndHonoursDaysParam() {
        val m = words(today.minusDays(1) to "low", today to "low", today.plusDays(1) to "happy")
        assertTrue(MoodMath.lowStreak(m, today, days = 2))
        assertFalse(MoodMath.lowStreak(m, today, days = 3))
        assertFalse(MoodMath.lowStreak(m, today, days = 0))
    }

    @Test fun dailyWordsFeedsStreak() {
        val daily = mapOf(today.minusDays(2) to -1.8, today.minusDays(1) to -2.0, today to -1.9)
        assertNotNull(MoodMath.dailyWords(daily)[today])
        assertTrue(MoodMath.lowStreak(MoodMath.dailyWords(daily), today))
    }
}
