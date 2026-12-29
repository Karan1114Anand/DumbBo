package com.dumbbo.domain.moments

import org.junit.Assert.*
import org.junit.Test

class GroupTest {
    private fun m(id: String) = GroupMember(id, id, id, ByteArray(32))
    private val g = Group("g", "Trip", "a", listOf(m("a"), m("b"), m("c")))

    @Test fun audienceIsMembersMinusMe() = assertEquals(listOf("a", "c"), Audience.group(g, "b"))
    @Test fun audienceOfLonelyGroupIsEmpty() = assertEquals(emptyList<String>(), Audience.group(Group("g", "n", "a", listOf(m("a"))), "a"))
    @Test fun admin() { assertTrue(g.isAdmin("a")); assertFalse(g.isAdmin("b")) }
    @Test fun nameSanitised() {
        assertEquals("Road trip", Group.sanitizeName("  Road \n trip "))
        assertEquals("", Group.sanitizeName("   "))
        assertEquals(30, Group.sanitizeName("x".repeat(99)).length)
    }
    @Test fun memberCap() = assertEquals(25, Group.MAX_MEMBERS)
}
