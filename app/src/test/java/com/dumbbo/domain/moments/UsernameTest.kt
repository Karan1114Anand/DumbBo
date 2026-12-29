package com.dumbbo.domain.moments

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class UsernameTest {
    @Test fun lowercasesAndTrims() = assertEquals("kl.aus_9", Username.normalize("  Kl.Aus_9 "))
    @Test fun lengthBounds() {
        assertNull(Username.normalize("ab"))
        assertEquals("abc", Username.normalize("abc"))
        assertEquals("a".repeat(20), Username.normalize("a".repeat(20)))
        assertNull(Username.normalize("a".repeat(21)))
    }
    @Test fun rejectsOtherCharacters() {
        for (bad in listOf("a b c", "ab-c", "abç", "@abc", "abc\nd", "")) assertNull(bad, Username.normalize(bad))
    }
    @Test fun phone() {
        assertEquals("+919876543210", Phone.normalize(" +91 98765-43210 "))
        assertEquals("0987654321", Phone.normalize("(098) 765.4321"))
        assertNull(Phone.normalize("12345"))
        assertNull(Phone.normalize("1".repeat(16)))
        assertNull(Phone.normalize("98a7654321"))
        assertNull(Phone.normalize("9876+54321"))
    }
    @Test fun password() {
        assertEquals(false, Password.isValid("1234567"))
        assertEquals(true, Password.isValid("12345678"))
        assertEquals(false, Password.isValid("x".repeat(73)))
    }
}
