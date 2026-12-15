package com.dumbbo.ui.moments

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.dumbbo.data.FriendStore
import com.dumbbo.data.SettingsRepository
import com.dumbbo.data.moments.AddOutcome
import com.dumbbo.data.moments.HttpResult
import com.dumbbo.data.moments.IncomingRequest
import com.dumbbo.data.moments.MomentRepository
import com.dumbbo.domain.moments.Friend
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class FriendsUiState(
    val friends: List<Friend> = emptyList(),
    val customIds: Set<String> = emptySet(),
    /** Null while loading or when no code can be made (see [codeMessage]). */
    val code: String? = null,
    val codeMessage: String? = null,
    val requests: List<IncomingRequest> = emptyList(),
    val requestsMessage: String? = null,
    /** Result of the last add / accept / remove action. */
    val message: String? = null,
    val busy: Boolean = false,
)

class FriendsViewModel(
    private val repo: MomentRepository,
    private val friendStore: FriendStore,
    private val settings: SettingsRepository,
) : ViewModel() {
    private data class Extra(
        val code: String? = null, val codeMessage: String? = null, val requests: List<IncomingRequest> = emptyList(),
        val requestsMessage: String? = null, val message: String? = null, val busy: Boolean = false,
    )

    private val extra = MutableStateFlow(Extra())

    val state: StateFlow<FriendsUiState> = combine(friendStore.friends, friendStore.customIds, extra) { f, c, e ->
        FriendsUiState(f, c, e.code, e.codeMessage, e.requests, e.requestsMessage, e.message, e.busy)
    }.stateIn(viewModelScope, SharingStarted.Eagerly, FriendsUiState())

    private suspend inline fun <T> safe(default: T, block: () -> T): T =
        try { block() } catch (e: CancellationException) { throw e } catch (_: Exception) { default }

    /** Loads my code and the pending requests. Safe to call again (RETRY). */
    fun load() {
        viewModelScope.launch {
            val name = FriendsLogic.codeNickname(settings.settings.first().name)
            val code = safe(null) { repo.myCode(name) }
            extra.value = extra.value.copy(code = code, codeMessage = if (code == null) "NO CODE YET - CHECK CONNECTION" else null)
            loadRequests()
        }
    }

    private suspend fun loadRequests() {
        val r = safe<HttpResult<List<IncomingRequest>>>(HttpResult.NetworkError) { repo.pendingRequests() }
        extra.value = when (r) {
            is HttpResult.Ok -> extra.value.copy(requests = r.value, requestsMessage = null)
            else -> extra.value.copy(requestsMessage = MomentsLogic.stateText(r))
        }
    }

    fun add(text: String) = act { FriendsLogic.outcomeMessage(safe(AddOutcome.RequestFailed(HttpResult.NetworkError)) { repo.addFromCode(text) }) }

    fun accept(userId: String) = act {
        val o = safe<AddOutcome>(AddOutcome.RequestFailed(HttpResult.NetworkError)) { repo.accept(userId) }
        loadRequests()
        if (o == AddOutcome.Added) "FRIEND ADDED" else FriendsLogic.outcomeMessage(o)
    }

    /** IGNORE only hides the request on this screen until the next load; nothing is sent. */
    fun ignore(userId: String) {
        extra.value = extra.value.copy(requests = extra.value.requests.filter { it.userId != userId })
    }

    fun remove(id: String) = act {
        val r = safe<HttpResult<Unit>>(HttpResult.NetworkError) { repo.remove(id) }
        if (r is HttpResult.Ok) "FRIEND REMOVED" else "REMOVED HERE - SERVER NOT UPDATED"
    }

    fun setClose(id: String, close: Boolean) {
        viewModelScope.launch { safe(false) { friendStore.setClose(id, close) } }
    }

    fun setCustom(ids: Set<String>) {
        viewModelScope.launch { safe(false) { friendStore.setCustom(ids) } }
    }

    private fun act(block: suspend () -> String) {
        if (extra.value.busy) return
        viewModelScope.launch {
            extra.value = extra.value.copy(busy = true, message = null)
            val m = block()
            extra.value = extra.value.copy(busy = false, message = m)
        }
    }
}
