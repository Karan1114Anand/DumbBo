package com.dumbbo.ui.moments

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.dumbbo.data.FriendStore
import com.dumbbo.data.moments.AccountState
import com.dumbbo.data.moments.MomentRepository
import com.dumbbo.data.moments.PostOutcome
import com.dumbbo.domain.moments.AudienceKind
import com.dumbbo.domain.moments.Friend
import com.dumbbo.domain.moments.Group
import com.dumbbo.domain.moments.GroupMember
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
    /** The front camera photo is the large picture. */
    val swapped: Boolean = false,
    val groups: List<Group> = emptyList(),
    /** Set when sending to a group instead of friends. */
    val group: Group? = null,
    val myId: String? = null,
    /** What was picked, even if that group no longer exists. */
    val groupId: String? = null,
) {
    /** The picked group was deleted or we were removed: nothing may be sent until another choice is made. */
    val groupGone: Boolean get() = groupId != null && group == null
    val groupOthers: List<GroupMember> get() = group?.members.orEmpty().filter { it.id != myId }
    val check: PostLogic.AudienceCheck get() =
        when {
            groupGone -> PostLogic.AudienceCheck(0, "THAT GROUP IS GONE - PICK AGAIN")
            group != null -> PostLogic.groupCheck(groupOthers.size)
            else -> PostLogic.check(audience, friends, customIds)
        }
}

/** Holds the two photos in memory only (written to disk only if the user taps SAVE) across rotation; cleared on [reset]. */
class PostViewModel(
    private val repo: MomentRepository,
    private val friendStore: FriendStore,
    /** Called once per successful send (even if the flow was left meanwhile): records the post day for the nudge. */
    private val onPosted: () -> Unit = {},
) : ViewModel() {
    private class Local(
        val step: CaptureStep = CaptureStep.SELFIE, val audience: AudienceKind = AudienceKind.ALL,
        val hasSelfie: Boolean = false, val hasRear: Boolean = false, val send: SendState = SendState(),
        val swapped: Boolean = false, val groupId: String? = null,
    )

    private var slots = PhotoSlots<ByteArray>()
    /** One id per flow so a retried SEND after a half-failure is idempotent on the server. */
    private var momentId: String? = null
    private val local = MutableStateFlow(Local())
    private val guard = FlowGuard()

    val state: StateFlow<PostUiState> = combine(
        local, friendStore.friends, friendStore.customIds, repo.groupList, repo.account,
    ) { l, f, c, groups, account ->
        PostUiState(
            l.step, l.hasSelfie, l.hasRear, l.audience, f, c, l.send, l.swapped,
            groups, groups.firstOrNull { it.id == l.groupId }, (account as? AccountState.Ready)?.profile?.userId, l.groupId,
        )
    }.stateIn(viewModelScope, SharingStarted.Eagerly, PostUiState())

    /** Read-only view of the held photos for the review preview (inset, large picture). */
    fun photos(): Pair<ByteArray?, ByteArray?> = slots.selfie to slots.rear

    /** So the review step can offer groups even right after a restart. */
    fun loadGroups() {
        viewModelScope.launch {
            try {
                repo.refreshAccount()
                repo.groups()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
            }
        }
    }

    fun reset() {
        guard.reset()
        slots = PhotoSlots(); momentId = null
        local.value = Local()
    }

    /** Ignored unless [step] is the current step (a late capture callback after RETAKE or leaving). */
    fun onCaptured(step: CaptureStep, jpeg: ByteArray) {
        val l = local.value
        if (l.step != step || l.send.phase == SendPhase.SENDING) return
        if (step == CaptureStep.REVIEW) return
        slots = slots.put(step, jpeg)
        local.value = next(CaptureSteps.next(step), l.audience, groupId = l.groupId)
    }

    fun retake(step: CaptureStep) {
        val l = local.value
        if (l.send.phase == SendPhase.SENDING) return
        momentId = null // new photos, new Moment id: a retry must never reuse blobs of an older attempt
        slots = slots.retake(step)
        local.value = next(CaptureSteps.retake(step), l.audience, groupId = l.groupId)
    }

    /** Exchanges the large picture and the inset. */
    fun swap() {
        val l = local.value
        if (!PostLogic.canSwap(l.step, l.send.phase)) return
        momentId = null // different photos per slot: a retry must not reuse blobs of the failed attempt
        slots = slots.swap()
        local.value = next(l.step, l.audience, l.send, l.groupId)
    }

    private fun next(step: CaptureStep, audience: AudienceKind, send: SendState = SendState(), groupId: String? = null) =
        Local(step, audience, slots.selfie != null, slots.rear != null, send, slots.swapped, groupId)

    /** From the review step: redo just the rear photo or everything. */
    fun retakeAll() = retake(CaptureStep.SELFIE)

    fun setGroup(groupId: String) {
        val l = local.value
        if (l.send.phase == SendPhase.SENDING) return
        momentId = null // a different group is a different Moment
        local.value = next(l.step, l.audience, groupId = groupId)
    }

    fun setAudience(kind: AudienceKind) {
        val l = local.value
        if (l.send.phase == SendPhase.SENDING) return
        momentId = PostIds.idAfterAudienceChange(l.send.phase, momentId)
        if (l.groupId != null) momentId = null
        local.value = next(l.step, kind, if (l.send.phase == SendPhase.FAILED) l.send else SendState())
    }

    fun setCustom(ids: Set<String>) { viewModelScope.launch { friendStore.setCustom(ids) } }

    /** [asleep] re-checked here so a SEND started right at bedtime is still refused. */
    fun send(asleep: Boolean) {
        val s = slots.selfie; val r = slots.rear
        if (s == null || r == null || asleep) return
        val l = local.value
        if (l.step != CaptureStep.REVIEW) return
        val (next, go) = SendMachine.start(l.send)
        if (!go) return
        local.value = next(l.step, l.audience, next, l.groupId) // set synchronously: the second tap sees SENDING
        val id = momentId ?: java.util.UUID.randomUUID().toString().also { momentId = it }
        val token = guard.current()
        viewModelScope.launch {
            val outcome = try {
                repo.post(s, r, l.audience, id, l.groupId)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
            if (outcome is PostOutcome.Sent) runCatching { onPosted() }
            if (!guard.isCurrent(token)) return@launch // the flow was left or restarted meanwhile
            val cur = local.value
            local.value = next(
                cur.step, cur.audience,
                if (outcome == null) SendMachine.crashed(cur.send) else SendMachine.finish(cur.send, outcome),
                cur.groupId,
            )
            if (outcome is PostOutcome.Sent) slots = PhotoSlots()
        }
    }
}
