package com.dumbbo.ui.moments

import com.dumbbo.data.moments.HttpResult
import com.dumbbo.data.moments.PostOutcome
import com.dumbbo.domain.moments.AudienceKind
import com.dumbbo.domain.moments.Friend
import org.junit.Assert.*
import org.junit.Test

class PostLogicTest {
    private fun f(id: String, close: Boolean = false) = Friend(id, id, ByteArray(32), close)
    private val friends = listOf(f("a", true), f("b"), f("c", true))

    @Test fun audienceCounts() {
        assertEquals(3, PostLogic.check(AudienceKind.ALL, friends, emptySet()).count)
        assertEquals(2, PostLogic.check(AudienceKind.CLOSE, friends, emptySet()).count)
        val c = PostLogic.check(AudienceKind.CUSTOM, friends, setOf("b", "gone"))
        assertEquals(1, c.count); assertTrue(c.canSend); assertNull(c.message)
    }

    @Test fun emptyAudienceBlocksWithMessage() {
        assertFalse(PostLogic.check(AudienceKind.CUSTOM, friends, emptySet()).canSend)
        assertEquals("PICK AT LEAST ONE FRIEND", PostLogic.check(AudienceKind.CUSTOM, friends, emptySet()).message)
        assertEquals("NO CLOSE FRIENDS YET - MARK SOME CLOSE", PostLogic.check(AudienceKind.CLOSE, listOf(f("x")), emptySet()).message)
        assertEquals("NO FRIENDS YET - ADD ONE FIRST", PostLogic.check(AudienceKind.ALL, emptyList(), emptySet()).message)
        // friend removed after selection: custom selection of a removed friend is empty
        assertFalse(PostLogic.check(AudienceKind.CUSTOM, friends, setOf("zzz")).canSend)
    }

    @Test fun summaryPlural() {
        assertEquals("SEND TO 1 FRIEND", PostLogic.summary(1))
        assertEquals("SEND TO 4 FRIENDS", PostLogic.summary(4))
    }

    @Test fun outcomeMessages() {
        assertNull(PostLogic.outcomeMessage(PostOutcome.Sent("x")))
        assertEquals("NO ONE TO SEND TO", PostLogic.outcomeMessage(PostOutcome.NoRecipients))
        assertEquals("PHOTO PROBLEM - RETAKE", PostLogic.outcomeMessage(PostOutcome.ImageError))
        assertEquals("NO CONNECTION", PostLogic.outcomeMessage(PostOutcome.Failed(HttpResult.NetworkError)))
        assertEquals("SIGN IN TO USE MOMENTS", PostLogic.outcomeMessage(PostOutcome.Failed(HttpResult.SessionLost)))
        assertEquals("COULD NOT SEND - TRY AGAIN", PostLogic.outcomeMessage(PostOutcome.Failed(null)))
        assertEquals("COULD NOT SEND - TRY AGAIN", PostLogic.outcomeMessage(PostOutcome.Failed(HttpResult.HttpError(500, "x"))))
        assertTrue(PostLogic.isSessionLost(PostOutcome.Failed(HttpResult.SessionLost)))
        assertFalse(PostLogic.isSessionLost(PostOutcome.ImageError))
    }

    @Test fun sleepGate() {
        assertEquals("SLEEP: POSTING OFF", PostLogic.postDisabledText(true))
        assertNull(PostLogic.postDisabledText(false))
    }

    @Test fun captureSteps() {
        assertEquals(CaptureStep.REAR, CaptureSteps.next(CaptureStep.SELFIE))
        assertEquals(CaptureStep.REVIEW, CaptureSteps.next(CaptureStep.REAR))
        assertEquals(CaptureStep.SELFIE, CaptureSteps.retake(CaptureStep.SELFIE))
        assertEquals(true, CaptureSteps.cameraFor(CaptureStep.SELFIE))
        assertEquals(false, CaptureSteps.cameraFor(CaptureStep.REAR))
        assertNull(CaptureSteps.cameraFor(CaptureStep.REVIEW))
    }

    @Test fun sendMachineGuardsDoubleTap() {
        val (s1, go1) = SendMachine.start(SendState())
        assertTrue(go1); assertEquals(SendPhase.SENDING, s1.phase)
        val (s2, go2) = SendMachine.start(s1)
        assertFalse(go2); assertEquals(s1, s2)
        val done = SendMachine.finish(s1, PostOutcome.Sent("m"))
        assertEquals(SendPhase.DONE, done.phase)
        assertFalse(SendMachine.start(done).second)
    }

    @Test fun sendMachineFailureAllowsRetry() {
        val (s1, _) = SendMachine.start(SendState())
        val failed = SendMachine.finish(s1, PostOutcome.Failed(HttpResult.NetworkError))
        assertEquals(SendPhase.FAILED, failed.phase); assertEquals("NO CONNECTION", failed.message)
        assertTrue(SendMachine.start(failed).second)
        assertTrue(SendMachine.finish(s1, PostOutcome.Failed(HttpResult.SessionLost)).sessionLost)
        assertEquals(SendPhase.FAILED, SendMachine.crashed(s1).phase)
        assertEquals(SendState(), SendMachine.finish(SendState(), PostOutcome.Sent("m")))
    }

    @Test fun unsendTargets() {
        val rec = listOf(f("a"), f("b"))
        assertEquals(UnsendTarget.Everyone, UnsendLogic.target(true, emptySet(), rec))
        assertEquals(UnsendTarget.Nothing, UnsendLogic.target(false, emptySet(), rec))
        assertEquals(UnsendTarget.Nothing, UnsendLogic.target(false, setOf("gone"), rec))
        assertEquals(UnsendTarget.Some(setOf("b")), UnsendLogic.target(false, setOf("b", "gone"), rec))
        assertNull(UnsendLogic.onlyFor(UnsendTarget.Everyone))
        assertEquals(setOf("b"), UnsendLogic.onlyFor(UnsendTarget.Some(setOf("b"))))
    }

    @Test fun flowGuardIgnoresStaleCompletion() {
        val g = FlowGuard()
        val t = g.current()
        assertTrue(g.isCurrent(t))
        g.reset()
        assertFalse(g.isCurrent(t))
        assertTrue(g.isCurrent(g.current()))
    }

    @Test fun idRenewedOnlyAfterFailure() {
        assertNull(PostIds.idAfterAudienceChange(SendPhase.FAILED, "x"))
        assertEquals("x", PostIds.idAfterAudienceChange(SendPhase.IDLE, "x"))
    }

    @Test fun recipientNamesAndLine() {
        val fs = listOf(Friend("a", "ana", ByteArray(32), true), Friend("b", "ben", ByteArray(32), false), Friend("c", "cy", ByteArray(32), true))
        assertEquals(listOf("ANA", "CY"), PostLogic.recipientNames(AudienceKind.CLOSE, fs, emptySet()))
        assertEquals(listOf("BEN"), PostLogic.recipientNames(AudienceKind.CUSTOM, fs, setOf("b", "x")))
        assertEquals("", PostLogic.namesLine(emptyList()))
        assertEquals("A, B", PostLogic.namesLine(listOf("A", "B")))
        assertEquals("A, B, C +2 MORE", PostLogic.namesLine(listOf("A", "B", "C", "D", "E")))
    }

    @Test fun stepAndSendLabels() {
        assertEquals("1/2 SELFIE", PostLogic.stepLabel(CaptureStep.SELFIE))
        assertEquals("2/2 REAR", PostLogic.stepLabel(CaptureStep.REAR))
        assertEquals(1, PostLogic.stepsDone(CaptureStep.SELFIE)); assertEquals(2, PostLogic.stepsDone(CaptureStep.REAR))
        assertEquals("SENDING...", PostLogic.sendButtonLabel(SendPhase.SENDING, true, 2))
        assertEquals("SENT", PostLogic.sendButtonLabel(SendPhase.DONE, true, 2))
        assertEquals("TRY AGAIN: SEND TO 2 FRIENDS", PostLogic.sendButtonLabel(SendPhase.FAILED, true, 2))
        assertEquals("SEND TO 1 FRIEND", PostLogic.sendButtonLabel(SendPhase.IDLE, true, 1))
        assertEquals("SEND", PostLogic.sendButtonLabel(SendPhase.IDLE, false, 0))
    }
}
