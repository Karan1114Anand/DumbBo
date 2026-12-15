package com.dumbbo.ui.mood

import com.dumbbo.domain.CheckIn
import com.dumbbo.domain.MoodGroup
import com.dumbbo.domain.Trend
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class MoodUiLogicTest {
    private val zone = ZoneId.of("Europe/Berlin")
    private val today = LocalDate.of(2026, 12, 15) // a Tuesday

    private fun ci(d: LocalDate, vararg w: String, hour: Int = 12) =
        CheckIn(d.atTime(hour, 0).atZone(zone).toInstant().toEpochMilli(), w.toList())

    @Test fun groupsHaveLabelsAndAll13Words() {
        val g = MoodUiLogic.groups()
        assertEquals(listOf("GOOD", "OKAY", "LOW"), g.map { it.first })
        assertEquals(listOf(4, 3, 6), g.map { it.second.size })
        assertEquals(13, g.sumOf { it.second.size })
        assertEquals("GOOD", MoodUiLogic.groupLabel(MoodGroup.GOOD))
    }

    @Test fun toggleAddsRemovesAndKeepsTableOrder() {
        var s = ""
        s = MoodUiLogic.toggle(s, "calm")
        s = MoodUiLogic.toggle(s, "happy")
        assertEquals(listOf("happy", "calm"), MoodUiLogic.decode(s))
        s = MoodUiLogic.toggle(s, "calm")
        assertEquals(listOf("happy"), MoodUiLogic.decode(s))
        assertEquals(emptyList<String>(), MoodUiLogic.decode(MoodUiLogic.toggle(s, "happy")))
        assertEquals(emptyList<String>(), MoodUiLogic.decode(MoodUiLogic.toggle("", "nonsense")))
    }

    @Test fun saveMessages() {
        assertNull(MoodUiLogic.saveMessage(2, true))
        assertEquals("PICK AT LEAST ONE", MoodUiLogic.saveMessage(0, false))
        assertEquals("COULD NOT SAVE", MoodUiLogic.saveMessage(2, false))
    }

    @Test fun popupTextAndNameFallback() {
        assertEquals("Hey Ana, drink some water", MoodUiLogic.popupText("Ana"))
        assertEquals("Hey there, drink some water", MoodUiLogic.popupText(""))
        assertEquals("Hey there, drink some water", MoodUiLogic.popupText("   "))
        assertEquals("there", MoodUiLogic.nameOrThere(" "))
    }

    @Test fun moodButtonLabel() {
        assertEquals("MOOD", MoodUiLogic.moodButtonLabel(false))
        assertEquals("MOOD ●", MoodUiLogic.moodButtonLabel(true))
    }

    @Test fun routes() {
        assertEquals(MoodRoute.CHECKIN, MoodRoute.decode("checkin"))
        assertEquals(MoodRoute.HISTORY, MoodRoute.decode("history"))
        assertNull(MoodRoute.decode(null))
        assertNull(MoodRoute.decode("x"))
        assertEquals(MoodRoute.CHECKIN, MoodRoute.HISTORY.back())
        assertNull(MoodRoute.CHECKIN.back())
    }

    @Test fun barFractionMapsMinus2ToPlus2() {
        assertEquals(0f, MoodHistoryLogic.barFraction(-2.0), 1e-6f)
        assertEquals(0.5f, MoodHistoryLogic.barFraction(0.0), 1e-6f)
        assertEquals(1f, MoodHistoryLogic.barFraction(2.0), 1e-6f)
        assertEquals(1f, MoodHistoryLogic.barFraction(5.0), 1e-6f)
        assertEquals(0f, MoodHistoryLogic.barFraction(-9.0), 1e-6f)
        assertEquals(0f, MoodHistoryLogic.barFraction(null), 1e-6f)
        assertEquals(0f, MoodHistoryLogic.barFraction(Double.NaN), 1e-6f)
    }

    @Test fun tabsAndGlyphs() {
        assertEquals(listOf("DAY", "WEEK", "MONTH"), MoodHistoryLogic.tabs())
        assertEquals(HistoryPeriod.WEEK, MoodHistoryLogic.decodePeriod("WEEK"))
        assertEquals(HistoryPeriod.DAY, MoodHistoryLogic.decodePeriod("bogus"))
        assertEquals("^", MoodHistoryLogic.trendGlyph(Trend.UP))
        assertEquals("-", MoodHistoryLogic.trendGlyph(Trend.FLAT))
        assertEquals("v", MoodHistoryLogic.trendGlyph(Trend.DOWN))
    }

    @Test fun periodLabels() {
        assertEquals("TODAY", MoodHistoryLogic.dayLabel(today, today))
        assertEquals("MON 14 DEC", MoodHistoryLogic.dayLabel(today.minusDays(1), today))
        assertEquals("WK 14 DEC", MoodHistoryLogic.weekLabel(LocalDate.of(2026, 12, 14)))
        assertEquals("DEC 2026", MoodHistoryLogic.monthLabel(java.time.YearMonth.of(2026, 12)))
    }

    @Test fun emptyHasNoData() {
        assertFalse(MoodHistoryLogic.hasData(emptyList()))
        assertFalse(MoodHistoryLogic.hasData(listOf(ci(today, "nonsense"))))
        assertTrue(MoodHistoryLogic.hasData(listOf(ci(today, "happy"))))
    }

    @Test fun dayRowsCoverFourteenDaysNewestFirst() {
        val rows = MoodHistoryLogic.rows(HistoryPeriod.DAY, listOf(ci(today, "happy"), ci(today, "pumped", hour = 15), ci(today.minusDays(1), "sad")), zone, today)
        assertEquals(14, rows.size)
        assertEquals("TODAY", rows[0].label)
        assertEquals(2, rows[0].checkIns)
        assertTrue(rows[0].word == "HAPPY" || rows[0].word == "PUMPED") // mean 1.85 sits between the two
        assertEquals(Trend.UP, rows[0].trend)
        assertEquals("SAD", rows[1].word)
        assertEquals(1, rows[1].checkIns)
        assertNull(rows[2].word)
        assertEquals(0, rows[2].checkIns)
        assertEquals(Trend.FLAT, rows[2].trend)
    }

    @Test fun weekRowsUseMondayAndCountAllDays() {
        val c = listOf(ci(today, "happy"), ci(today.minusDays(1), "happy"), ci(today.minusDays(8), "sad"))
        val rows = MoodHistoryLogic.rows(HistoryPeriod.WEEK, c, zone, today)
        assertEquals(12, rows.size)
        assertEquals("WK 14 DEC", rows[0].label)
        assertEquals(2, rows[0].checkIns)
        assertEquals("WK 7 DEC", rows[1].label)
        assertEquals(1, rows[1].checkIns)
        assertEquals(Trend.UP, rows[0].trend)
    }

    @Test fun monthRowsTwelveAndTrendDown() {
        val c = listOf(ci(today, "sad"), ci(LocalDate.of(2026, 11, 5), "happy"))
        val rows = MoodHistoryLogic.rows(HistoryPeriod.MONTH, c, zone, today)
        assertEquals(12, rows.size)
        assertEquals("DEC 2026", rows[0].label)
        assertEquals("NOV 2026", rows[1].label)
        assertEquals(Trend.DOWN, rows[0].trend)
        assertEquals(1, rows[0].checkIns)
        assertEquals("JAN 2026", rows[11].label)
    }
}
