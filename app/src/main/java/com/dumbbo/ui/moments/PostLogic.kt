package com.dumbbo.ui.moments

import com.dumbbo.data.moments.HttpResult
import com.dumbbo.data.moments.PostOutcome
import com.dumbbo.domain.moments.Audience
import com.dumbbo.domain.moments.AudienceKind
import com.dumbbo.domain.moments.Friend
import kotlin.math.roundToInt

/** Pure helpers for the post flow and the unsend picker. */
object PostLogic {
    class AudienceCheck(val count: Int, val message: String?) {
        val canSend: Boolean get() = count > 0
    }

    /** Who would get the Moment; [AudienceCheck.message] explains an empty audience. */
    fun check(kind: AudienceKind, friends: List<Friend>, customIds: Set<String>): AudienceCheck {
        val n = Audience.resolve(kind, friends, customIds).size
        val msg = when {
            n > 0 -> null
            friends.isEmpty() -> "NO FRIENDS YET - ADD ONE FIRST"
            kind == AudienceKind.CLOSE -> "NO CLOSE FRIENDS YET - MARK SOME CLOSE"
            kind == AudienceKind.CUSTOM -> "PICK AT LEAST ONE FRIEND"
            else -> "NO FRIENDS YET - ADD ONE FIRST"
        }
        return AudienceCheck(n, msg)
    }

    /** [others] = group members besides the sender. */
    fun groupCheck(others: Int): AudienceCheck =
        AudienceCheck(others, if (others > 0) null else "NOBODY ELSE IN THIS GROUP YET")

    /** Upper-case nicknames of the resolved audience, in friends order. */
    fun recipientNames(kind: AudienceKind, friends: List<Friend>, customIds: Set<String>): List<String> {
        val ids = Audience.resolve(kind, friends, customIds).toSet()
        return friends.filter { it.id in ids }.map { it.nickname.uppercase() }
    }

    /** "ANA, BEN +2 MORE": at most [max] names then a remainder count; "" for none. */
    fun namesLine(names: List<String>, max: Int = 3): String = when {
        names.isEmpty() -> ""
        names.size <= max -> names.joinToString(", ")
        else -> names.take(max).joinToString(", ") + " +${names.size - max} MORE"
    }

    /** Step indicator text for the capture screens. */
    fun stepLabel(s: CaptureStep): String = when (s) {
        CaptureStep.SELFIE -> "1/2 SELFIE"
        CaptureStep.REAR -> "2/2 REAR"
        CaptureStep.REVIEW -> "REVIEW"
    }

    /** Filled marks of the 2-step indicator (0..2); the current capture step counts as filled. */
    fun stepsDone(s: CaptureStep): Int = when (s) { CaptureStep.SELFIE -> 1; else -> 2 }

    fun sendButtonLabel(phase: SendPhase, canSend: Boolean, count: Int): String = when {
        phase == SendPhase.SENDING -> "SENDING..."
        phase == SendPhase.DONE -> "SENT"
        phase == SendPhase.FAILED && canSend -> "TRY AGAIN: " + summary(count)
        canSend -> summary(count)
        else -> "SEND"
    }

    /** SWAP is only for the review step, never once a SEND is running or done. */
    fun canSwap(step: CaptureStep, phase: SendPhase): Boolean =
        step == CaptureStep.REVIEW && (phase == SendPhase.IDLE || phase == SendPhase.FAILED)

    /** Inset width as a fraction of the 3:4 picture window (preview and saved picture alike). */
    const val INSET_WIDTH = 0.21f

    /** Where the small picture goes, bottom right on a [width] x [height] large picture. */
    fun insetGeometry(width: Int, height: Int): InsetGeometry {
        val unit = minOf(width, height * 3 / 4) // a landscape picture is limited by its height
        val w = (unit * INSET_WIDTH).roundToInt()
        val h = w * 4 / 3
        val margin = (unit * 0.018f).roundToInt()
        return InsetGeometry(
            left = width - margin - w, top = height - margin - h, width = w, height = h,
            padding = (unit * 0.009f).roundToInt(), stroke = maxOf(1, (unit * 0.003f).roundToInt()),
        )
    }

    /** The largest rectangle of a [width] x [height] picture's shape, centred in [box]: nothing is cropped. */
    fun fitInside(width: Int, height: Int, box: PixelRect): PixelRect {
        val scale = minOf(box.width.toFloat() / width, box.height.toFloat() / height)
        val w = (width * scale).roundToInt()
        val h = (height * scale).roundToInt()
        return PixelRect(box.left + (box.width - w) / 2, box.top + (box.height - h) / 2, w, h)
    }

    fun summary(count: Int): String = "SEND TO $count ${if (count == 1) "FRIEND" else "FRIENDS"}"

    /** Null for a sent Moment. */
    fun outcomeMessage(o: PostOutcome): String? = when (o) {
        is PostOutcome.Sent -> null
        PostOutcome.NoRecipients -> "NO ONE TO SEND TO"
        PostOutcome.ImageError -> "PHOTO PROBLEM - RETAKE"
        is PostOutcome.Failed -> when (val r = o.reason) {
            null -> "COULD NOT SEND - TRY AGAIN"
            HttpResult.NetworkError, HttpResult.NotConfigured, HttpResult.SessionLost -> MomentsLogic.stateText(r)
            else -> "COULD NOT SEND - TRY AGAIN"
        }
    }

    fun isSessionLost(o: PostOutcome): Boolean = o is PostOutcome.Failed && o.reason === HttpResult.SessionLost

    /** Posting is off while asleep. */
    const val SLEEP_TEXT = "SLEEP: POSTING OFF"
    fun postDisabledText(asleep: Boolean): String? = if (asleep) SLEEP_TEXT else null
}

data class PixelRect(val left: Int, val top: Int, val width: Int, val height: Int)

data class InsetGeometry(val left: Int, val top: Int, val width: Int, val height: Int, val padding: Int, val stroke: Int)

/**
 * The two photos of a flow. [rear] is always the large picture and [selfie] the inset (what gets sent);
 * [swapped] means the front camera photo is currently the large one.
 */
data class PhotoSlots<T : Any>(val selfie: T? = null, val rear: T? = null, val swapped: Boolean = false) {
    fun put(step: CaptureStep, photo: T): PhotoSlots<T> = when (step) {
        CaptureStep.SELFIE -> copy(selfie = photo)
        CaptureStep.REAR -> copy(rear = photo)
        CaptureStep.REVIEW -> this
    }

    fun swap(): PhotoSlots<T> = if (selfie == null || rear == null) this else PhotoSlots(rear, selfie, !swapped)

    /** Undoes any swap, then drops the photo of [step] (retaking the selfie drops both). */
    fun retake(step: CaptureStep): PhotoSlots<T> {
        val original = if (swapped) swap() else this
        return if (step == CaptureStep.SELFIE) PhotoSlots() else original.copy(rear = null)
    }
}

enum class CaptureStep { SELFIE, REAR, REVIEW }

/** Order of the photo steps: selfie, then rear (auto-advance), then audience review. */
object CaptureSteps {
    const val AUTO_ADVANCE_MS = 1_000L
    fun next(s: CaptureStep): CaptureStep = when (s) { CaptureStep.SELFIE -> CaptureStep.REAR; else -> CaptureStep.REVIEW }
    /** RETAKE: the step the retake button on [s] goes to (the photo of that step is discarded). */
    fun retake(s: CaptureStep): CaptureStep = s
    fun cameraFor(s: CaptureStep): Boolean? = when (s) { CaptureStep.SELFIE -> true; CaptureStep.REAR -> false; CaptureStep.REVIEW -> null }
}

enum class SendPhase { IDLE, SENDING, DONE, FAILED }

data class SendState(val phase: SendPhase = SendPhase.IDLE, val message: String? = null, val sessionLost: Boolean = false)

/** Send state machine; [start] is the double-tap guard (only one SEND runs, and a finished one never re-sends). */
object SendMachine {
    fun start(s: SendState): Pair<SendState, Boolean> =
        if (s.phase == SendPhase.IDLE || s.phase == SendPhase.FAILED) SendState(SendPhase.SENDING) to true else s to false

    fun finish(s: SendState, o: PostOutcome): SendState {
        if (s.phase != SendPhase.SENDING) return s
        val msg = PostLogic.outcomeMessage(o)
        return if (msg == null) SendState(SendPhase.DONE) else SendState(SendPhase.FAILED, msg, PostLogic.isSessionLost(o))
    }

    fun crashed(s: SendState): SendState =
        if (s.phase == SendPhase.SENDING) SendState(SendPhase.FAILED, "COULD NOT SEND - TRY AGAIN") else s
}

sealed interface UnsendTarget {
    data object Everyone : UnsendTarget
    data class Some(val ids: Set<String>) : UnsendTarget
    data object Nothing : UnsendTarget
}

object UnsendLogic {
    /** [everyone] = ALL FRIENDS; else PICK FRIENDS limited to current [recipients] (a removed friend is dropped). */
    fun target(everyone: Boolean, picked: Set<String>, recipients: List<Friend>): UnsendTarget {
        if (everyone) return UnsendTarget.Everyone
        val ids = recipients.map { it.id }.filter { it in picked }.toSet()
        return if (ids.isEmpty()) UnsendTarget.Nothing else UnsendTarget.Some(ids)
    }

    /** The `onlyFor` argument for MomentRepository.unsend; null = everyone. */
    fun onlyFor(t: UnsendTarget): Set<String>? = (t as? UnsendTarget.Some)?.ids
}

/** Identifies one post flow: a completion that belongs to an older flow (after reset) must be ignored. */
class FlowGuard {
    private var epoch = 0
    fun current(): Int = epoch
    fun reset() { epoch++ }
    fun isCurrent(token: Int): Boolean = token == epoch
}

object PostIds {
    /** A failed attempt may have left partial data under its id, so a changed audience gets a new id. */
    fun idAfterAudienceChange(phase: SendPhase, id: String?): String? = if (phase == SendPhase.FAILED) null else id
}
