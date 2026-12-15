package com.dumbbo.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HabitCodecTest {
    private fun rt(l: List<Habit>) = HabitCodec.decode(HabitCodec.encode(l))

    @Test fun roundTripSimple() {
        val l = listOf(Habit("a1", "Read", setOf(1L, 2L, 3L)), Habit("b2", "Run", emptySet()))
        assertEquals(l, rt(l))
    }

    @Test fun roundTripSpecialCharacters() {
        val l = listOf(
            Habit("id|1", "a|b,c d%41%", setOf(5L)),
            Habit("i,d", "ünï ☕ 日本語 😀👍🏽", setOf(-3L, 0L, 19000L)),
        )
        assertEquals(l, rt(l))
    }

    @Test fun nameOnlySeparators() {
        val l = listOf(Habit("x", "|,%|", setOf(1L)))
        assertEquals(l, rt(l))
    }

    @Test fun emptyList() {
        assertEquals(emptyList<Habit>(), rt(emptyList<Habit>()))
    }

    @Test fun nullAndBlank() {
        assertEquals(emptyList<Habit>(), HabitCodec.decode(null))
        assertEquals(emptyList<Habit>(), HabitCodec.decode(""))
        assertEquals(emptyList<Habit>(), HabitCodec.decode("\n\n  \n"))
    }

    @Test fun garbageNeverThrows() {
        for (g in listOf("garbage", "|||", "v1\n%%%|%zz|1,x", "v9\nfoo", "\u0000￿", "v1\na|b", "v1\n|n|1")) {
            HabitCodec.decode(g) // must not throw
        }
        assertEquals(emptyList<Habit>(), HabitCodec.decode("garbage"))
    }

    @Test fun partialLinesSkippedGoodKept() {
        val s = "v1\na|Read|1,2\nbroken|only\nc|Run|3\nd|Bad|1,xx\n"
        assertEquals(listOf(Habit("a", "Read", setOf(1L, 2L)), Habit("c", "Run", setOf(3L))), HabitCodec.decode(s))
    }

    @Test fun missingHeaderDecodesAsV1() {
        assertEquals(listOf(Habit("a", "Read", setOf(1L))), HabitCodec.decode("a|Read|1"))
    }

    @Test fun encodeStartsWithVersion() = assertTrue(HabitCodec.encode(listOf(Habit("a", "n", emptySet()))).startsWith("v1\n"))

    @Test fun twelveHabits() {
        val l = (1..12).map { Habit("id$it", "Habit $it", setOf(it.toLong())) }
        assertEquals(l, rt(l))
    }

    @Test fun thousandDays() {
        val l = listOf(Habit("a", "Big", (19000L until 20000L).toSet()))
        assertEquals(l, rt(l))
    }

    @Test fun duplicateIdsKeepFirst() {
        assertEquals(listOf(Habit("a", "First", setOf(1L))), HabitCodec.decode("v1\na|First|1\na|Second|2"))
    }

    @Test fun blankIdRejected() {
        assertEquals(emptyList<Habit>(), HabitCodec.decode("v1\n|Name|1\n  |Name|1"))
    }

    @Test fun emptyNameSkipped() {
        assertEquals(emptyList<Habit>(), HabitCodec.decode("v1\na||1"))
    }

    @Test fun encodedLinesNeverContainRawNewlineInsideFields() {
        val enc = HabitCodec.encode(listOf(Habit("a", "x\ny\rz", setOf(1L))))
        assertEquals(2, enc.split('\n').size)
        assertTrue(!enc.contains('\r'))
    }

    @Test fun decodeSanitizesNames() {
        assertEquals(listOf(Habit("a", "xyz", setOf(1L))), HabitCodec.decode("v1\na|x%0Ay%0Dz|1"))
        assertEquals(emptyList<Habit>(), HabitCodec.decode("v1\na|%0A%0D|1"))
        assertEquals(emptyList<Habit>(), HabitCodec.decode("v1\na|\u200B|1"))
        assertEquals(30, HabitCodec.decode("v1\na|${"x".repeat(80)}|1").single().name.length)
    }

    @Test fun decodeCapsAtTwelve() {
        val s = "v1\n" + (1..20).joinToString("\n") { "id$it|N$it|1" }
        val out = HabitCodec.decode(s)
        assertEquals(12, out.size)
        assertEquals("id1", out.first().id)
    }

    @Test fun truncatedEscapeSkipsLine() {
        assertEquals(listOf(Habit("c", "C", setOf(1L))), HabitCodec.decode("v1\na|b%|1\nd|e%7|1\nc|C|1"))
    }

    @Test fun lowercaseHexAccepted() {
        assertEquals(listOf(Habit("a", "x|y", setOf(1L))), HabitCodec.decode("v1\na|x%7cy|1"))
    }

    @Test fun unknownEscapeSkipsLine() {
        assertEquals(emptyList<Habit>(), HabitCodec.decode("v1\na|x%41y|1"))
    }

    @Test fun crlfInput() {
        assertEquals(
            listOf(Habit("a", "A", setOf(1L)), Habit("b", "B", setOf(2L, 3L))),
            HabitCodec.decode("v1\r\na|A|1\r\nb|B|2,3\r\n"),
        )
    }

    @Test fun weekdaysRoundTrip() {
        val l = listOf(Habit("a", "Read", setOf(1L), 0b0100101), Habit("b", "Run", emptySet(), 0b1111111))
        assertEquals(l, HabitCodec.decode(HabitCodec.encode(l)))
        assertTrue(HabitCodec.encode(l).contains("a|Read|1|37"))
    }

    @Test fun encodeAlwaysWritesFourFields() =
        assertEquals("v1\na|n||127", HabitCodec.encode(listOf(Habit("a", "n", emptySet()))))

    @Test fun oldThreeFieldLineDecodesAllDays() =
        assertEquals(127, HabitCodec.decode("v1\na|Read|1,2").single().weekdays)

    @Test fun garbageWeekdaysDecodeAllDays() {
        for (bad in listOf("x", "", "0", "128", "-1", "99999999999", "1.5")) {
            assertEquals(bad, 127, HabitCodec.decode("v1\na|Read|1|$bad").single().weekdays)
        }
    }

    @Test fun boundaryWeekdaysKept() {
        assertEquals(1, HabitCodec.decode("v1\na|Read|1|1").single().weekdays)
        assertEquals(127, HabitCodec.decode("v1\na|Read|1|127").single().weekdays)
    }

    @Test fun sixFieldLineSkipped() = assertTrue(HabitCodec.decode("v1\na|Read|1|3|60|x").isEmpty())

    @Test fun reminderRoundTrip() {
        val l = listOf(Habit("a", "Read", setOf(1L), 5, 0), Habit("b", "Run", emptySet(), 127, 1439), Habit("c", "X", emptySet()))
        assertEquals(l, rt(l))
        assertEquals("v1\na|n||127|450", HabitCodec.encode(listOf(Habit("a", "n", emptySet(), 127, 450))))
    }

    @Test fun oldLinesHaveNoReminder() {
        assertEquals(null, HabitCodec.decode("v1\na|Read|1").single().reminderMinute)
        assertEquals(null, HabitCodec.decode("v1\na|Read|1|3").single().reminderMinute)
    }

    @Test fun invalidReminderReadsNull() {
        for (bad in listOf("x", "", "-1", "1440", "99999999999", "1.5")) {
            val h = HabitCodec.decode("v1\na|Read|1|3|$bad").single()
            assertEquals(bad, null, h.reminderMinute)
            assertEquals(3, h.weekdays)
        }
    }
}
