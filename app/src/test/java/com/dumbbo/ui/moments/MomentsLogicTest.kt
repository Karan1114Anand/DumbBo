package com.dumbbo.ui.moments

import com.dumbbo.data.moments.HttpResult
import com.dumbbo.domain.moments.InboxMoment
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MomentsLogicTest {
    private val min = 60_000L
    private val hour = 60 * min
    private fun m(id: String, sender: String, created: Long, seen: Long? = null) = InboxMoment(id, sender, created, seen, created)

    @Test fun ageText() {
        assertEquals("JUST NOW", MomentsLogic.ageText(0))
        assertEquals("JUST NOW", MomentsLogic.ageText(-5 * hour))
        assertEquals("JUST NOW", MomentsLogic.ageText(59_000))
        assertEquals("1M", MomentsLogic.ageText(min))
        assertEquals("59M", MomentsLogic.ageText(59 * min))
        assertEquals("1H", MomentsLogic.ageText(hour))
        assertEquals("2H", MomentsLogic.ageText(2 * hour + 30 * min))
        assertEquals("23H", MomentsLogic.ageText(23 * hour + 59 * min))
        assertEquals("1D", MomentsLogic.ageText(24 * hour))
        assertEquals("6D", MomentsLogic.ageText(6 * 24 * hour + 5 * hour))
    }

    @Test fun caption() {
        assertEquals("ANU · 2H", MomentsLogic.caption("anu", 2 * hour))
        assertEquals("ANU · JUST NOW", MomentsLogic.caption("Anu", 5_000))
        assertEquals("FRIEND · 1D", MomentsLogic.caption("", 30 * hour))
    }

    @Test fun yourLast() {
        assertEquals("YOUR LAST: 3H AGO", MomentsLogic.yourLastText(3 * hour))
        assertEquals("YOUR LAST: JUST NOW", MomentsLogic.yourLastText(1000))
    }

    @Test fun othersExcludeOwn_andLastOwnIsNewest() {
        val all = listOf(m("a", "f1", 10), m("o1", "me", 20), m("o2", "me", 30), m("b", "f2", 40))
        val own = setOf("o1", "o2")
        assertEquals(listOf("a", "b"), MomentsLogic.others(all, own).map { it.id })
        assertEquals("o2", MomentsLogic.lastOwn(all, own)?.id)
        assertNull(MomentsLogic.lastOwn(all, emptySet()))
    }

    @Test fun displayOrder_unseenOldestFirst_thenSeenOldestToLatest() {
        val all = listOf(m("s2", "f", 50, seen = 1), m("u2", "g", 40), m("s1", "f", 5, seen = 1), m("u1", "h", 10))
        assertEquals(listOf("u1", "u2", "s1", "s2"), MomentsLogic.displayOrder(all).map { it.id })
    }

    @Test fun startIndex_firstUnseenElseLatest() {
        val unseenFirst = listOf(m("u", "a", 1), m("s", "b", 2, seen = 1))
        assertEquals(0, MomentsLogic.startIndex(unseenFirst))
        val allSeen = listOf(m("s1", "a", 1, seen = 1), m("s2", "b", 2, seen = 1))
        assertEquals(1, MomentsLogic.startIndex(allSeen))
        assertEquals(0, MomentsLogic.startIndex(emptyList()))
    }

    @Test fun unseenFlagAndFriendMap() {
        val all = listOf(m("a", "f1", 1), m("b", "f2", 2, seen = 5), m("c", "me", 3))
        assertTrue(MomentsLogic.anyUnseen(all, setOf("c")))
        assertFalse(MomentsLogic.anyUnseen(listOf(m("b", "f2", 2, seen = 5), m("c", "me", 3)), setOf("c")))
        assertEquals(mapOf("f1" to true, "f2" to false), MomentsLogic.unseenByFriend(listOf("f1", "f2", "f3"), all, setOf("c")).filterKeys { it != "f3" })
        assertEquals(false, MomentsLogic.unseenByFriend(listOf("f3"), all, setOf("c"))["f3"])
    }

    @Test fun indexOfClamps() {
        val l = listOf(m("a", "x", 1), m("b", "x", 2))
        assertEquals(1, MomentsLogic.indexOfOrClamp(l, "b", 0))
        assertEquals(1, MomentsLogic.indexOfOrClamp(l, "gone", 5))
        assertEquals(0, MomentsLogic.indexOfOrClamp(emptyList(), "a", 3))
    }

    @Test fun stableOrder_keepsPrevious_dropsGone_appendsNew() {
        assertEquals(listOf("b", "a", "c"), MomentsLogic.stableOrder(listOf("b", "x", "a"), listOf("a", "b", "c")))
        assertEquals(listOf("a", "b"), MomentsLogic.stableOrder(emptyList(), listOf("a", "b")))
        assertEquals(emptyList<String>(), MomentsLogic.stableOrder(listOf("a"), emptyList()))
    }

    @Test fun counter() {
        assertEquals("1/3", MomentsLogic.counter(0, 3))
        assertEquals("", MomentsLogic.counter(0, 0))
    }

    @Test fun stateTexts() {
        assertEquals("NO CONNECTION", MomentsLogic.stateText(HttpResult.NetworkError))
        assertEquals("NOT SIGNED IN", MomentsLogic.stateText(HttpResult.NotConfigured))
        assertEquals("SIGN IN TO USE MOMENTS", MomentsLogic.stateText(HttpResult.SessionLost))
        assertEquals("COULD NOT LOAD - TRY AGAIN", MomentsLogic.stateText(HttpResult.HttpError(500, "")))
        assertTrue(MomentsLogic.isSessionLost(HttpResult.SessionLost))
        assertFalse(MomentsLogic.isSessionLost(HttpResult.NetworkError))
    }
}
