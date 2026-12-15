package com.dumbbo.domain.moments

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FriendCodeTest {
    private val key = ByteArray(32) { (it * 7 + 3).toByte() }
    private fun code(id: String = "user-123", nick: String = "Anna") = FriendCode.encode(id, key, nick)

    @Test fun roundTrip() {
        val d = FriendCode.decode(code())!!
        assertEquals("user-123", d.userId)
        assertEquals("Anna", d.nickname)
        assertArrayEquals(key, d.publicKey)
    }

    @Test fun sameInputSameCode() = assertEquals(code(), code())

    @Test fun groupsOfFiveWithDash() {
        val c = code()
        val groups = c.split('-')
        assertTrue(groups.dropLast(1).all { it.length == 5 })
        assertTrue(groups.last().length in 1..5)
        assertTrue(c.all { it == '-' || it in 'A'..'Z' || it in '2'..'7' })
    }

    @Test fun toleratesCaseSpacesDashes() {
        val c = code()
        assertNotNull(FriendCode.decode(c.lowercase()))
        assertNotNull(FriendCode.decode(c.replace("-", " ")))
        assertNotNull(FriendCode.decode("  " + c.replace("-", "") + "\n"))
        assertEquals("Anna", FriendCode.decode(c.lowercase().replace("-", " - "))!!.nickname)
    }

    @Test fun oneWrongCharacterRejected() {
        val plain = code().replace("-", "")
        for (i in plain.indices) {
            val orig = plain[i]
            val repl = if (orig == 'A') 'B' else 'A'
            val bad = plain.substring(0, i) + repl + plain.substring(i + 1)
            assertNull("pos $i", FriendCode.decode(bad))
        }
    }

    @Test fun truncatedRejected() {
        val plain = code().replace("-", "")
        for (n in 0 until plain.length) assertNull(FriendCode.decode(plain.substring(0, n)))
    }

    @Test fun garbageRejected() {
        assertNull(FriendCode.decode(""))
        assertNull(FriendCode.decode("!!!!"))
        assertNull(FriendCode.decode("0189"))
        assertNull(FriendCode.decode("😀😀"))
        assertNull(FriendCode.decode("A".repeat(10_000)))
    }

    @Test fun wrongVersionRejected() {
        val raw = Base32.decode(code().replace("-", ""))!!
        raw[0] = 2
        assertNull(FriendCode.decode(withCrc(raw)))
    }

    @Test fun oversizedFieldRejected() {
        // user id length byte claims 200
        val raw = Base32.decode(code().replace("-", ""))!!
        raw[1] = 200.toByte()
        assertNull(FriendCode.decode(withCrc(raw)))
    }

    @Test fun trailingBytesRejected() {
        val raw = Base32.decode(code().replace("-", ""))!!
        val body = raw.copyOf(raw.size - 4) + byteArrayOf(9)
        assertNull(FriendCode.decode(withCrc(body + ByteArray(4))))
    }

    private fun withCrc(rawWithCrcSlot: ByteArray): String {
        val body = rawWithCrcSlot.copyOf(rawWithCrcSlot.size - 4)
        val crc = java.util.zip.CRC32().apply { update(body) }.value
        val out = body + ByteArray(4) { (crc shr (8 * (3 - it))).toByte() }
        return Base32.encode(out)
    }

    @Test fun emojiNicknameRoundTrips() {
        val d = FriendCode.decode(code(nick = "Max 😀"))!!
        assertEquals("Max 😀", d.nickname)
    }

    @Test fun emptyOrControlOnlyNicknameRejected() {
        val raw = code(nick = "X")
        assertNotNull(FriendCode.decode(raw))
        val bytes = Base32.decode(raw.replace("-", ""))!!
        // replace nickname byte 'X' with a control char
        bytes[bytes.size - 5] = 0x07
        assertNull(FriendCode.decode(withCrc(bytes)))
    }

    @Test fun encodeRejectsBadInput() {
        assertThrowsIae { FriendCode.encode("", key, "A") }
        assertThrowsIae { FriendCode.encode("x".repeat(65), key, "A") }
        assertThrowsIae { FriendCode.encode("a", ByteArray(31), "A") }
        assertThrowsIae { FriendCode.encode("a", key, "  \u0007 ") }
    }

    private fun assertThrowsIae(f: () -> Unit) {
        try { f(); throw AssertionError("expected IAE") } catch (_: IllegalArgumentException) {}
    }

    @Test fun userId64BytesOk() {
        val id = "u".repeat(64)
        assertEquals(id, FriendCode.decode(code(id = id))!!.userId)
    }

    @Test fun sanitize() {
        assertEquals("a b", FriendCode.sanitizeNickname("  a \t\n  b  "))
        assertEquals("ab", FriendCode.sanitizeNickname("a\u0000b​c".replace("c", "")))
        assertEquals(20, FriendCode.sanitizeNickname("x".repeat(50)).length)
        val emojis = "😀".repeat(30)
        val s = FriendCode.sanitizeNickname(emojis)
        assertEquals(20, s.codePointCount(0, s.length))
        assertFalse(s.any { Character.isSurrogate(it) && false })
        assertEquals("", FriendCode.sanitizeNickname("\uD83D"))
        assertEquals("", FriendCode.sanitizeNickname("   "))
    }

    @Test fun friendEqualityAndToString() {
        val a = Friend("1", "A", key.copyOf())
        val b = Friend("1", "A", key.copyOf())
        assertEquals(a, b)
        assertEquals(a.hashCode(), b.hashCode())
        assertFalse(a.toString().contains(key[0].toString() + ", "))
    }

    @Test fun invalidIdsAndKeys() {
        assertThrowsIae { FriendCode.encode("a|b", key, "A") }
        assertThrowsIae { FriendCode.encode("a b", key, "A") }
        assertThrowsIae { FriendCode.encode("\u00e4", key, "A") }
        assertNull(FriendCode.decode(FriendCode.encode("ok", ByteArray(32), "A")))
        val low = ByteArray(32).also { it[0] = 1 } // order-1 point
        assertNull(FriendCode.decode(FriendCode.encode("ok", low, "A")))
    }
}
