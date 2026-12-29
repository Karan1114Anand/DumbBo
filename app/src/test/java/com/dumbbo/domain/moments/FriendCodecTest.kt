package com.dumbbo.domain.moments

import org.junit.Assert.assertEquals
import org.junit.Test

class FriendCodecTest {
    private fun key(b: Int) = ByteArray(32) { (b + it).toByte() }
    private fun f(id: String, nick: String, close: Boolean = false, k: Int = 1) = Friend(id, nick, key(k), close)

    @Test fun roundTripHostile() {
        val fs = listOf(
            f("a-b_c", "x|y%z,😀", true),
            f("id2", "Normal"),
        )
        val (outF, outC) = FriendCodec.decode(FriendCodec.encode(fs, setOf("id2", "a-b_c")))
        assertEquals(fs, outF)
        assertEquals(setOf("id2", "a-b_c"), outC)
    }

    @Test fun newlineInNicknameSanitizedAway() {
        val (fs, _) = FriendCodec.decode(FriendCodec.encode(listOf(f("a", "x\ny")), emptySet()))
        assertEquals("x y", fs.single().nickname)
    }

    @Test fun emptyAndNull() {
        assertEquals(emptyList<Friend>() to emptySet<String>(), FriendCodec.decode(null))
        assertEquals(emptyList<Friend>() to emptySet<String>(), FriendCodec.decode(""))
        assertEquals(emptyList<Friend>() to emptySet<String>(), FriendCodec.decode("garbage\n\u0000\nF|"))
    }

    @Test fun corruptLinesSkipped() {
        val good = FriendCodec.encode(listOf(f("a", "A"), f("b", "B")), emptySet())
        val lines = good.split("\n").toMutableList()
        lines.add(2, "F|c|C|nothex|0")
        lines.add(2, "F|d|D|" + "00".repeat(31) + "|0")
        lines.add(2, "F|%zz|E|" + "00".repeat(32) + "|0")
        lines.add(2, "F||E|" + "00".repeat(32) + "|0")
        val (fs, _) = FriendCodec.decode(lines.joinToString("\n"))
        assertEquals(listOf("a", "b"), fs.map { it.id })
    }

    @Test fun capAtLimit() {
        val fs = (1..30).map { f("id$it", "N$it") }
        val (out, _) = FriendCodec.decode(FriendCodec.encode(fs, emptySet()))
        assertEquals((1..25).map { "id$it" }, out.map { it.id })
    }

    @Test fun duplicateKeepsFirst() {
        val (out, _) = FriendCodec.decode(FriendCodec.encode(listOf(f("a", "First"), f("a", "Second"), f("b", "B")), emptySet()))
        assertEquals(listOf("First", "B"), out.map { it.nickname })
    }

    @Test fun customIdsOnlyKnownFriends() {
        val (_, c) = FriendCodec.decode(FriendCodec.encode(listOf(f("a", "A")), setOf("a", "ghost")))
        assertEquals(setOf("a"), c)
    }

    @Test fun invalidIdOrKeyDropped() {
        val bad = listOf(f("a|b", "A"), f("", "B"), Friend("z", "Z", ByteArray(32)), f("ok", "O"))
        assertEquals(listOf("ok"), FriendCodec.decode(FriendCodec.encode(bad, emptySet())).first.map { it.id })
    }

    @Test fun usernameRoundTripsAndOldLinesStillDecode() {
        val withName = Friend("a", "A", key(1), true, "a.user")
        assertEquals(withName, FriendCodec.decode(FriendCodec.encode(listOf(withName), emptySet())).first.single())
        val old = FriendCodec.encode(listOf(f("b", "B")), emptySet())
        assertEquals("", FriendCodec.decode(old).first.single().username)
    }
}
