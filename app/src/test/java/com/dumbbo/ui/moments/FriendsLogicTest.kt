package com.dumbbo.ui.moments

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FriendsLogicTest {
    @Test fun capText() {
        assertEquals("FRIENDS 7/25", FriendsLogic.capText(7))
        assertEquals("FRIENDS 0/25", FriendsLogic.capText(0))
        assertTrue(FriendsLogic.atCap(25))
        assertFalse(FriendsLogic.atCap(24))
    }

    @Test fun toggle() {
        assertEquals(setOf("a", "b"), FriendsLogic.toggle(setOf("a"), "b"))
        assertEquals(emptySet<String>(), FriendsLogic.toggle(setOf("a"), "a"))
    }
}
