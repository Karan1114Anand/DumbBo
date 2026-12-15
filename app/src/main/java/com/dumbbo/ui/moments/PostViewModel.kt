package com.dumbbo.ui.moments

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.dumbbo.data.FriendStore
import com.dumbbo.data.moments.MomentRepository
import com.dumbbo.data.moments.PostOutcome
import com.dumbbo.domain.moments.AudienceKind
import com.dumbbo.domain.moments.Friend
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class PostUiState(
    val step: CaptureStep = CaptureStep.SELFIE,
    val hasSelfie: Boolean = false,
    val hasRear: Boolean = false,
    val audience: AudienceKind = AudienceKind.ALL,
    val friends: List<Friend> = emptyList(),
    val customIds: Set<String> = emptySet(),
    val send: SendState = SendState(),
) {
    val check: PostLogic.AudienceCheck get() = PostLogic.check(audience, friends, customIds)
}

/** Holds the two photos in memory only (never written to disk) across rotation; cleared on [reset]. */
class PostViewModel(
    private val repo: MomentRepository,
    private val friendStore: FriendStore,
    /** Called once per successful send (even if the flow was left meanwhile): records the post day for the nudge. */
    private val onPosted: () -> Unit = {},
) : ViewModel() {
    private class Local(
        val step: CaptureStep = CaptureStep.SELFIE, val audience: AudienceKind = AudienceKind.ALL,
        val hasSelfie: Boolean = false, val hasRear: Boolean = false, val send: SendState = SendState(),
    )

    private var selfie: ByteArray? = null
    private var rear: ByteArray? = null
    /** One id per flow so a retried SEND after a half-failure is idempotent on the server. */
    private var momentId: String? = null
    private val local = MutableStateFlow(Local())
    private val guard = FlowGuard()

    val state: StateFlow<PostUiState> = combine(local, friendStore.friends, friendStore.customIds) { l, f, c ->
        PostUiState(l.step, l.hasSelfie, l.hasRear, l.audience, f, c, l.send)
    }.stateIn(viewModelScope, SharingStarted.Eagerly, PostUiState())

    /** Read-only view of the held photos for the review preview (selfie, rear). */
    fun photos(): Pair<ByteArray?, ByteArray?> = selfie to rear

    fun reset() {
        guard.reset()
        selfie = null; rear = null; momentId = null
        local.value = Local()
    }

    /** Ignored unless [step] is the current step (a late capture callback after RETAKE or leaving). */
    fun onCaptured(step: CaptureStep, jpeg: ByteArray) {
        val l = local.value
        if (l.step != step || l.send.phase == SendPhase.SENDING) return
        when (step) {
            CaptureStep.SELFIE -> selfie = jpeg
            CaptureStep.REAR -> rear = jpeg
            CaptureStep.REVIEW -> return
        }
        local.value = Local(
            CaptureSteps.next(step), l.audience, selfie != null, rear != null, SendState(),
        )
    }

    fun retake(step: CaptureStep) {
        val l = local.value
        if (l.send.phase == SendPhase.SENDING) return
        momentId = null // new photos, new Moment id: a retry must never reuse blobs of an older attempt
        when (step) {
            CaptureStep.SELFIE -> { selfie = null; rear = null }
            else -> { rear = null }
        }
        local.value = Local(CaptureSteps.retake(step), l.audience, selfie != null, rear != null, SendState())
    }

    /** From the review step: redo just the rear photo or everything. */
    fun retakeAll() = retake(CaptureStep.SELFIE)

    fun setAudience(kind: AudienceKind) {
        val l = local.value
        if (l.send.phase == SendPhase.SENDING) return
        momentId = PostIds.idAfterAudienceChange(l.send.phase, momentId)
        local.value = Local(l.step, kind, l.hasSelfie, l.hasRear, if (l.send.phase == SendPhase.FAILED) l.send else SendState())
    }

    fun setCustom(ids: Set<String>) { viewModelScope.launch { friendStore.setCustom(ids) } }

    /** [asleep] re-checked here so a SEND started right at bedtime is still refused. */
    fun send(asleep: Boolean) {
        val s = selfie; val r = rear
        if (s == null || r == null || asleep) return
        val l = local.value
        if (l.step != CaptureStep.REVIEW) return
        val (next, go) = SendMachine.start(l.send)
        if (!go) return
        local.value = Local(l.step, l.audience, true, true, next) // set synchronously: the second tap sees SENDING
        val id = momentId ?: java.util.UUID.randomUUID().toString().also { momentId = it }
        val token = guard.current()
        viewModelScope.launch {
            val outcome = try {
                repo.post(s, r, l.audience, id)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
            if (outcome is PostOutcome.Sent) runCatching { onPosted() }
            if (!guard.isCurrent(token)) return@launch // the flow was left or restarted meanwhile
            val cur = local.value
            local.value = Local(
                cur.step, cur.audience, selfie != null, rear != null,
                if (outcome == null) SendMachine.crashed(cur.send) else SendMachine.finish(cur.send, outcome),
            )
            if (outcome is PostOutcome.Sent) { selfie = null; rear = null }
        }
    }
}
