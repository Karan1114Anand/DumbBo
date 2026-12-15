package com.dumbbo.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MoodCodecTest {
    private fun ci(t: Long, vararg w: String) = CheckIn(t, w.toList())

    @Test fun roundTrip() {
        val l = listOf(ci(1000, "happy", "calm"), ci(2000, "sad"))
        assertEquals(l.map { CheckIn(it.epochMillis, MoodCodec.sanitizeWords(it.words)) }, MoodCodec.decode(MoodCodec.encode(l)))
        assertTrue(MoodCodec.encode(l).startsWith("v1\n"))
    }

    @Test fun emptyAndBlank() {
        assertEquals(emptyList<CheckIn>(), MoodCodec.decode(null))
        assertEquals(emptyList<CheckIn>(), MoodCodec.decode(""))
        assertEquals(emptyList<CheckIn>(), MoodCodec.decode("  \n"))
        assertEquals("v1", MoodCodec.encode(emptyList()))
        assertEquals(emptyList<CheckIn>(), MoodCodec.decode("v1"))
    }

    @Test fun corruptLinesSkipped() {
        val s = "v1\ngarbage\n1000|happy\nabc|happy\n|happy\n2000|\n3000|happy|extra\n4000|%ZZ\n5000|sad\n6000|ha%"
        assertEquals(listOf(ci(1000, "happy"), ci(5000, "sad")), MoodCodec.decode(s))
    }

    @Test fun unknownWordsDroppedAndLineWithNoneSkipped() {
        val s = "v1\n1000|happy,wat,calm\n2000|wat\n3000|%7C"
        assertEquals(listOf(ci(1000, "happy", "calm")), MoodCodec.decode(s))
    }

    @Test fun wordsDedupAndOrderStable() {
        assertEquals(listOf(ci(1, "happy", "calm")), MoodCodec.decode("1|calm,happy,calm"))
    }

    @Test fun duplicateTimestampFirstWinsAndSorted() {
        assertEquals(listOf(ci(1, "sad"), ci(5, "happy")), MoodCodec.decode("v1\n5|happy\n1|sad\n5|calm"))
    }

    @Test fun negativeTimeRejected() {
        assertEquals(emptyList<CheckIn>(), MoodCodec.decode("-5|happy"))
    }

    @Test fun crlfAndMissingHeader() {
        assertEquals(listOf(ci(1, "happy"), ci(2, "sad")), MoodCodec.decode("1|happy\r\n2|sad\r\n"))
    }

    @Test fun encodeSanitizesToo() {
        val enc = MoodCodec.encode(listOf(ci(1, "happy", "a|b,c\n"), ci(2, "zzz")))
        assertEquals("v1\n1|happy", enc)
    }

    @Test fun neverThrowsOnNoise() {
        val rnd = java.util.Random(7)
        repeat(200) {
            val s = String(CharArray(rnd.nextInt(200)) { "|,%\n\r0aZ9v1 ".random(kotlin.random.Random(rnd.nextLong())) })
            MoodCodec.decode(s)
        }
    }

    @Test fun fiveThousandEntriesRoundTrip() {
        val names = MoodWords.all.map { it.name }
        val l = (0 until 5000).map { ci(1_700_000_000_000L + it * 3_600_000L, names[it % 13], names[(it * 3 + 1) % 13]) }
        val back = MoodCodec.decode(MoodCodec.encode(l))
        assertEquals(5000, back.size)
        assertEquals(MoodCodec.normalize(l), back)
    }

    @Test fun limitKeepsNewest() {
        val l = (1..MoodCodec.MAX_CHECKINS + 10).map { ci(it.toLong(), "okay") }
        val back = MoodCodec.decode(MoodCodec.encode(l))
        assertEquals(MoodCodec.MAX_CHECKINS, back.size)
        assertEquals(11L, back.first().epochMillis)
        assertEquals((MoodCodec.MAX_CHECKINS + 10).toLong(), back.last().epochMillis)
    }
}
