package com.dumbbo.ui.moments

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.dumbbo.data.FriendStore
import com.dumbbo.data.SettingsRepository
import com.dumbbo.data.moments.HttpResult
import com.dumbbo.data.moments.MomentRepository
import com.dumbbo.data.moments.RefreshOutcome
import com.dumbbo.data.moments.VisibleMoment
import com.dumbbo.domain.moments.Friend
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class MomentsUiState(
    /** False when no Supabase project is configured at build time. */
    val configured: Boolean = false,
    val enabled: Boolean = false,
    val loaded: Boolean = false,
    val friends: List<Friend> = emptyList(),
    /** Friends' Moments in display order (own posts excluded). */
    val moments: List<VisibleMoment> = emptyList(),
    /** The newest Moment this phone posted that is still in the inbox. */
    val ownLast: VisibleMoment? = null,
    val unseenByFriend: Map<String, Boolean> = emptyMap(),
    /** Any unseen friend Moment; false while Moments is off. */
    val unseen: Boolean = false,
    val refreshing: Boolean = false,
    /** Short state text (NO CONNECTION ...) or null. */
    val status: String? = null,
    val sessionLost: Boolean = false,
    /** Owner's nickname for friend codes (Task 2). */
    val name: String = "",
)

/** Who still holds our Moment, for the UNSEND picker. */
sealed interface RecipientsUi {
    data object Idle : RecipientsUi
    data object Loading : RecipientsUi
    data class Loaded(val friends: List<Friend>) : RecipientsUi
    data class Failed(val message: String) : RecipientsUi
}

class MomentsViewModel(
    private val repo: MomentRepository,
    private val settings: SettingsRepository,
    private val friendStore: FriendStore,
    private val configured: Boolean,
) : ViewModel() {
    private val status = MutableStateFlow<Pair<String?, Boolean>>(null to false)
    private val refreshing = MutableStateFlow(false)
    private val seenRequested = mutableSetOf<String>()
    private val _recipients = MutableStateFlow<RecipientsUi>(RecipientsUi.Idle)
    val recipients: StateFlow<RecipientsUi> = _recipients

    val state: StateFlow<MomentsUiState> = combine(
        repo.visibleMoments.map { v -> v to repo.ownMomentIds() },
        friendStore.friends,
        settings.settings,
        status,
        refreshing,
    ) { (visible, ownIds), friends, s, st, busy ->
        val inbox = visible.map { it.moment }
        val others = MomentsLogic.displayOrder(inbox).map { it.id }.let { order ->
            val byId = visible.filter { it.moment.id !in ownIds }.associateBy { it.moment.id }
            order.mapNotNull { byId[it] }
        }
        val lastOwnId = MomentsLogic.lastOwn(inbox, ownIds)?.id
        MomentsUiState(
            configured = configured,
            enabled = s.momentsEnabled,
            loaded = true,
            friends = friends,
            moments = others,
            ownLast = visible.firstOrNull { it.moment.id == lastOwnId },
            unseenByFriend = MomentsLogic.unseenByFriend(friends.map { it.id }, inbox, ownIds),
            unseen = configured && s.momentsEnabled && MomentsLogic.anyUnseen(inbox, ownIds),
            refreshing = busy,
            status = st.first,
            sessionLost = st.second,
            name = s.name,
        )
    }.stateIn(viewModelScope, SharingStarted.Eagerly, MomentsUiState(configured = configured))

    fun refresh() {
        val s = state.value
        if (!s.configured || !s.enabled || refreshing.value) return
        viewModelScope.launch {
            refreshing.value = true
            try {
                val r = repo.refresh()
                status.value = if (r is RefreshOutcome.Failed) MomentsLogic.stateText(r.reason) to MomentsLogic.isSessionLost(r.reason) else null to false
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                status.value = "COULD NOT LOAD - TRY AGAIN" to false
            } finally {
                refreshing.value = false
            }
        }
    }

    /** Called once the Moment has been on screen long enough; idempotent per id. */
    fun markSeen(id: String) {
        if (!seenRequested.add(id)) return
        viewModelScope.launch {
            val r = try { repo.markSeen(id) } catch (e: CancellationException) { throw e } catch (_: Exception) { null }
            if (r !is HttpResult.Ok) seenRequested.remove(id) // retried the next time it is shown
        }
    }

    fun turnOn() {
        viewModelScope.launch { settings.setMomentsEnabled(true); refresh() }
    }

    fun loadRecipients(id: String) {
        _recipients.value = RecipientsUi.Loading
        viewModelScope.launch {
            val r = try { repo.recipientFriends(id) } catch (e: CancellationException) { throw e } catch (_: Exception) { HttpResult.NetworkError }
            _recipients.value = if (r is HttpResult.Ok) RecipientsUi.Loaded(r.value) else RecipientsUi.Failed(MomentsLogic.stateText(r))
        }
    }

    fun closeRecipients() { _recipients.value = RecipientsUi.Idle }

    /** [target] comes from [UnsendLogic.target]; Nothing is ignored. */
    fun unsend(id: String, target: UnsendTarget) {
        if (target == UnsendTarget.Nothing) return
        viewModelScope.launch {
            val r = try { repo.unsend(id, UnsendLogic.onlyFor(target)) } catch (e: CancellationException) { throw e } catch (_: Exception) { HttpResult.NetworkError }
            status.value = if (r is HttpResult.Ok) null to false else "COULD NOT UNSEND - TRY AGAIN" to false
            _recipients.value = RecipientsUi.Idle
        }
    }

    fun resetIdentity() {
        viewModelScope.launch {
            try { repo.resetIdentity() } catch (e: CancellationException) { throw e } catch (_: Exception) { }
            status.value = null to false
            seenRequested.clear()
        }
    }
}
