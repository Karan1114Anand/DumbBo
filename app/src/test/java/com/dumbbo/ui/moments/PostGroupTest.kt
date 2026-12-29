package com.dumbbo.ui.moments

import com.dumbbo.domain.moments.Group
import com.dumbbo.domain.moments.GroupMember
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PostGroupTest {
    private fun member(id: String) = GroupMember(id, id, id, ByteArray(32))
    private val group = Group("g", "Trip", "me", listOf(member("me"), member("b")))

    @Test fun aGroupCountsEveryoneButMe() {
        val s = PostUiState(group = group, groupId = "g", myId = "me")
        assertEquals(1, s.check.count)
        assertTrue(s.check.canSend)
    }

    @Test fun aVanishedGroupBlocksSending() {
        val s = PostUiState(groupId = "g")
        assertTrue(s.groupGone)
        assertFalse(s.check.canSend)
    }
}
