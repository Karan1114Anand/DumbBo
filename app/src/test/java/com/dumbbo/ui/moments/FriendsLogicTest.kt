package com.dumbbo.ui.moments

import com.dumbbo.data.moments.AddOutcome
import com.dumbbo.data.moments.HttpResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FriendsLogicTest {
    @Test fun groupCode_byFiveWithSpaces_ignoresExistingSeparators() {
        assertEquals("ABCDE FGHIJ KL", FriendsLogic.groupCode("ABCDEFGHIJKL"))
        assertEquals("ABCDE FGHIJ KL", FriendsLogic.groupCode("abcde-fghij kl"))
        assertEquals("", FriendsLogic.groupCode("  "))
    }

    @Test fun outcomeMessages() {
        assertEquals("REQUEST SENT", FriendsLogic.outcomeMessage(AddOutcome.Added))
        assertEquals("NOT A VALID CODE", FriendsLogic.outcomeMessage(AddOutcome.InvalidCode))
        assertEquals("THAT IS YOUR OWN CODE", FriendsLogic.outcomeMessage(AddOutcome.IsMe))
        assertEquals("FRIEND LIMIT REACHED (10)", FriendsLogic.outcomeMessage(AddOutcome.CapReached))
        assertEquals("NO CONNECTION", FriendsLogic.outcomeMessage(AddOutcome.RequestFailed(HttpResult.NetworkError)))
        assertEquals("SESSION LOST - RESET", FriendsLogic.outcomeMessage(AddOutcome.RequestFailed(HttpResult.SessionLost)))
        assertEquals("COULD NOT SEND - TRY AGAIN", FriendsLogic.outcomeMessage(AddOutcome.RequestFailed(HttpResult.HttpError(500, ""))))
    }

    @Test fun capText() {
        assertEquals("FRIENDS 7/10", FriendsLogic.capText(7))
        assertEquals("FRIENDS 0/10", FriendsLogic.capText(0))
        assertTrue(FriendsLogic.atCap(10))
        assertFalse(FriendsLogic.atCap(9))
    }

    @Test fun nicknameFallback() {
        assertEquals("ME", FriendsLogic.codeNickname(""))
        assertEquals("ME", FriendsLogic.codeNickname("   "))
        assertEquals("Klaus", FriendsLogic.codeNickname(" Klaus "))
    }

    @Test fun toggle() {
        assertEquals(setOf("a", "b"), FriendsLogic.toggle(setOf("a"), "b"))
        assertEquals(emptySet<String>(), FriendsLogic.toggle(setOf("a"), "a"))
    }
}
