package com.dumbbo.domain.moments

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FriendCodeTest {
    @Test fun sanitize() {
        assertEquals("a b", FriendCode.sanitizeNickname("  a \t\n  b  "))
        assertEquals("ab", FriendCode.sanitizeNickname("a\u0000b\u200B"))
        assertEquals(20, FriendCode.sanitizeNickname("x".repeat(50)).length)
        assertEquals("", FriendCode.sanitizeNickname("\uD83D"))
        assertEquals("", FriendCode.sanitizeNickname("   "))
    }

    @Test fun ids() {
        assertTrue(FriendCode.isValidId("a-b_C9"))
        for (bad in listOf("", "a|b", "a b", "\u00e4", "x".repeat(65))) assertFalse(bad, FriendCode.isValidId(bad))
    }
}
