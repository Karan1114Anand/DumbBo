package com.dumbbo.domain.moments

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AudienceTest {
    private fun f(id: String, close: Boolean = false) = Friend(id, id.uppercase(), ByteArray(32), close)
    private val friends = listOf(f("a", true), f("b"), f("c", true), f("d"))

    @Test fun all() = assertEquals(listOf("a", "b", "c", "d"), Audience.resolve(AudienceKind.ALL, friends, emptySet()))

    @Test fun close() = assertEquals(listOf("a", "c"), Audience.resolve(AudienceKind.CLOSE, friends, setOf("b")))

    @Test fun closeEmpty() =
        assertEquals(emptyList<String>(), Audience.resolve(AudienceKind.CLOSE, listOf(f("x"), f("y")), emptySet()))

    @Test fun customDropsUnknownKeepsFriendOrder() =
        assertEquals(listOf("b", "d"), Audience.resolve(AudienceKind.CUSTOM, friends, setOf("d", "ghost", "b")))

    @Test fun customEmpty() = assertEquals(emptyList<String>(), Audience.resolve(AudienceKind.CUSTOM, friends, setOf("zzz")))

    @Test fun removedFriendNotResolved() {
        val rest = friends.filter { it.id != "a" }
        assertEquals(listOf("c"), Audience.resolve(AudienceKind.CLOSE, rest, emptySet()))
        assertEquals(listOf("b"), Audience.resolve(AudienceKind.CUSTOM, rest, setOf("a", "b")))
    }

    @Test fun noFriends() = assertEquals(emptyList<String>(), Audience.resolve(AudienceKind.ALL, emptyList(), emptySet()))

    @Test fun cap() {
        assertEquals(25, Audience.MAX_FRIENDS)
        assertTrue(Audience.canAdd(24))
        assertFalse(Audience.canAdd(25))
        assertFalse(Audience.canAdd(26))
        assertTrue(Audience.canAdd(0))
    }
}
