package com.dumbbo.domain.moments

import org.junit.Assert.assertEquals
import org.junit.Test

class MomentVisibilityTest {
    private val H = 3_600_000L
    private val D = 24 * H
    private val now = 100 * D

    private fun m(id: String, sender: String, age: Long, seen: Boolean, recvAge: Long = age) =
        InboxMoment(id, sender, now - age, if (seen) now - age + 1 else null, now - recvAge)

    private fun ids(l: List<InboxMoment>) = l.map { it.id }

    @Test fun unseenFreshVisible() = assertEquals(listOf("a"), ids(MomentVisibility.visible(listOf(m("a", "s", 2 * D, false)), now)))

    @Test fun unseenExactly7DaysGone() {
        val l = listOf(m("a", "s", 7 * D, false))
        assertEquals(emptyList<String>(), ids(MomentVisibility.visible(l, now)))
        assertEquals(listOf("a"), MomentVisibility.expiredIds(l, now))
        assertEquals(listOf("a"), ids(MomentVisibility.visible(listOf(m("a", "s", 7 * D - 1, false)), now)))
    }

    @Test fun seenExactly24hGone() {
        assertEquals(emptyList<String>(), ids(MomentVisibility.visible(listOf(m("a", "s", D, true)), now)))
        assertEquals(listOf("a"), ids(MomentVisibility.visible(listOf(m("a", "s", D - 1, true)), now)))
    }

    @Test fun seenSupersededGone() {
        val l = listOf(m("old", "s", 5 * H, true), m("new", "s", 1 * H, true))
        assertEquals(listOf("new"), ids(MomentVisibility.visible(l, now)))
        assertEquals(listOf("old"), MomentVisibility.expiredIds(l, now))
    }

    @Test fun supersededByUnseenStillGoneIfSeen() {
        val l = listOf(m("old", "s", 5 * H, true), m("new", "s", 1 * H, false))
        assertEquals(listOf("new"), ids(MomentVisibility.visible(l, now)))
    }

    @Test fun unseenSupersededStillVisibleOldFirst() {
        val l = listOf(m("new", "s", 1 * H, false), m("old", "s", 30 * H, false))
        assertEquals(listOf("old", "new"), ids(MomentVisibility.visible(l, now)))
    }

    @Test fun twoUnseenSameSender() {
        val l = listOf(m("a", "s", 3 * D, false), m("b", "s", 2 * D, false))
        assertEquals(listOf("a", "b"), ids(MomentVisibility.visible(l, now)))
    }

    @Test fun otherSenderDoesNotSupersede() {
        val l = listOf(m("a", "s1", 5 * H, true), m("b", "s2", 1 * H, true))
        assertEquals(listOf("a", "b"), ids(MomentVisibility.visible(l, now)))
    }

    @Test fun orderUnseenThenSeenAcrossSenders() {
        val l = listOf(
            m("seenNew", "s1", 1 * H, true),
            m("unseenNew", "s2", 2 * H, false),
            m("seenOld", "s3", 10 * H, true),
            m("unseenOld", "s4", 3 * D, false),
        )
        assertEquals(listOf("unseenOld", "unseenNew", "seenOld", "seenNew"), ids(MomentVisibility.visible(l, now)))
    }

    @Test fun clockSkewTreatedAsAgeZero() {
        val future = InboxMoment("f", "s", now + 5 * H, null, now)
        val futureSeen = InboxMoment("g", "t", now + 5 * H, now, now)
        assertEquals(listOf("f", "g"), ids(MomentVisibility.visible(listOf(future, futureSeen), now)))
    }

    @Test fun emptyAndNoMoments() {
        assertEquals(emptyList<InboxMoment>(), MomentVisibility.visible(emptyList(), now))
        assertEquals(emptyList<String>(), MomentVisibility.expiredIds(emptyList(), now))
    }

    @Test fun notYetReceivedNewerDoesNotSupersede() {
        val l = listOf(m("old", "s", 5 * H, true), InboxMoment("new", "s", now - H, null, now + 1000))
        assertEquals(listOf("new", "old"), ids(MomentVisibility.visible(l, now)))
    }

    @Test fun allowedSenders() {
        val groups = mapOf("g" to setOf("me", "stranger"))
        fun ok(sender: String, group: String?) = MomentVisibility.allowedSender(sender, group, "me", setOf("pal"), groups)
        assertEquals(true, ok("me", null))
        assertEquals(true, ok("pal", null))
        assertEquals(false, ok("stranger", null))
        assertEquals(true, ok("stranger", "g")) // non-friend co-member
        assertEquals(false, ok("stranger", "other")) // group I am not in (removed)
        assertEquals(false, ok("gone", "g")) // sender no longer in the group
    }
}
