package com.dumbbo.ui.moments

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.dumbbo.data.FriendStore
import com.dumbbo.data.moments.AccountState
import com.dumbbo.data.moments.AuthOutcome
import com.dumbbo.data.moments.HttpResult
import com.dumbbo.data.moments.MomentRepository
import com.dumbbo.data.moments.UserSummary
import com.dumbbo.domain.moments.Friend
import com.dumbbo.domain.moments.Group
import com.dumbbo.domain.moments.Username
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class AuthStep { SIGN_IN, SIGN_UP, VERIFY, FORGOT, RESET }

/** Everything on the screen that is not held by the repository or the friend store. */
data class FriendsExtra(
    val step: AuthStep = AuthStep.SIGN_IN,
    /** The address a code was sent to. */
    val email: String = "",
    val usernameHint: String? = null,
    val incoming: List<UserSummary> = emptyList(),
    val outgoing: List<UserSummary> = emptyList(),
    /** Null before the first search. */
    val results: List<UserSummary>? = null,
    /** Result of the last action. */
    val message: String? = null,
    val busy: Boolean = false,
)

data class FriendsUiState(
    val account: AccountState = AccountState.Loading,
    val friends: List<Friend> = emptyList(),
    val customIds: Set<String> = emptySet(),
    val groups: List<Group> = emptyList(),
    val extra: FriendsExtra = FriendsExtra(),
)

class FriendsViewModel(
    private val repo: MomentRepository,
    private val friendStore: FriendStore,
) : ViewModel() {
    private val extra = MutableStateFlow(FriendsExtra())
    private var usernameCheck: Job? = null

    val state: StateFlow<FriendsUiState> =
        combine(repo.account, friendStore.friends, friendStore.customIds, repo.groupList, extra) { a, f, c, g, e ->
            FriendsUiState(a, f, c, g, e)
        }.stateIn(viewModelScope, SharingStarted.Eagerly, FriendsUiState())

    private suspend inline fun <T> safe(default: T, block: () -> T): T =
        try { block() } catch (e: CancellationException) { throw e } catch (_: Exception) { default }

    /** Loads the account and, when signed in, friends, requests and groups. Safe to call again (RETRY). */
    fun load() {
        viewModelScope.launch {
            val a = safe<AccountState>(AccountState.Unreachable) { repo.refreshAccount() }
            if (a is AccountState.Ready) reload()
        }
    }

    private suspend fun reload() {
        safe<HttpResult<*>>(HttpResult.NetworkError) { repo.syncFriends() }
        safe<HttpResult<*>>(HttpResult.NetworkError) { repo.groups() }
        val incoming = safe<HttpResult<List<UserSummary>>>(HttpResult.NetworkError) { repo.incoming() }
        val outgoing = safe<HttpResult<List<UserSummary>>>(HttpResult.NetworkError) { repo.outgoing() }
        if (incoming is HttpResult.Ok) extra.update { it.copy(incoming = incoming.value) }
        if (outgoing is HttpResult.Ok) extra.update { it.copy(outgoing = outgoing.value) }
        if (incoming !is HttpResult.Ok) extra.update { it.copy(message = FriendsLogic.errorMessage(incoming)) }
    }

    fun showStep(step: AuthStep) = extra.update { it.copy(step = step, message = null) }

    // ------------------------------------------------------------------ account

    private fun auth(email: String, next: AuthStep?, block: suspend () -> AuthOutcome) = act {
        val o = safe<AuthOutcome>(AuthOutcome.Failed(HttpResult.NetworkError)) { block() }
        when {
            o == AuthOutcome.SignedIn -> {
                extra.update { FriendsExtra(busy = true) }
                reload()
            }
            o == AuthOutcome.CodeSent && next != null -> extra.update { it.copy(step = next, email = email.trim()) }
            o == AuthOutcome.EmailNotConfirmed -> extra.update { it.copy(step = AuthStep.VERIFY, email = email.trim()) }
        }
        FriendsLogic.authMessage(o)
    }

    fun signIn(email: String, password: String) = auth(email, AuthStep.VERIFY) { repo.signInEmail(email, password) }
    fun signUp(email: String, password: String) = auth(email, AuthStep.VERIFY) { repo.signUpEmail(email, password) }
    fun verify(code: String) = auth(extra.value.email, null) { repo.verifyEmailCode(extra.value.email, code) }
    fun forgot(email: String) = auth(email, AuthStep.RESET) { repo.requestPasswordReset(email) }
    fun reset(code: String, password: String) = auth(extra.value.email, null) { repo.resetPassword(extra.value.email, code, password) }
    fun google(idToken: String, nonce: String) = auth("", null) { repo.signInGoogle(idToken, nonce) }
    fun showMessage(message: String) = extra.update { it.copy(message = message) }

    fun signOut() = act {
        safe(Unit) { repo.signOut() }
        extra.update { FriendsExtra(busy = true) }
        null
    }

    /** Debounced availability check while typing; [current] is the name already held. */
    fun checkUsername(raw: String, current: String) {
        usernameCheck?.cancel()
        val name = Username.normalize(raw)
        extra.update { it.copy(usernameHint = if (raw.isNotEmpty() && name == null) "3-20 OF A-Z 0-9 _ ." else null) }
        if (name == null || name == current) return
        usernameCheck = viewModelScope.launch {
            delay(USERNAME_DEBOUNCE_MS)
            val r = safe<HttpResult<Boolean>>(HttpResult.NetworkError) { repo.usernameAvailable(name) }
            val hint = if (r is HttpResult.Ok) if (r.value) "AVAILABLE" else "TAKEN" else null
            extra.update { it.copy(usernameHint = hint) }
        }
    }

    fun saveProfile(username: String, name: String, phone: String, searchable: Boolean, onSaved: () -> Unit) = act {
        val r = safe<HttpResult<Unit>>(HttpResult.NetworkError) { repo.saveProfile(username, name, phone, searchable) }
        if (r is HttpResult.Ok) {
            onSaved()
            reload()
            "PROFILE SAVED"
        } else if (r is HttpResult.HttpError && r.code == 400) {
            "CHECK USERNAME, NAME AND PHONE"
        } else {
            FriendsLogic.errorMessage(r)
        }
    }

    // ------------------------------------------------------------------ friends

    fun search(query: String) = act {
        val r = safe<HttpResult<List<UserSummary>>>(HttpResult.NetworkError) { repo.search(query) }
        extra.update { it.copy(results = (r as? HttpResult.Ok)?.value) }
        FriendsLogic.errorMessage(r)
    }

    fun sendRequest(userId: String) = act {
        val m = FriendsLogic.requestMessage(safe(HttpResult.NetworkError) { repo.sendRequest(userId) })
        extra.update { it.copy(results = null) }
        reload()
        m
    }

    fun accept(userId: String) = change("FRIEND ADDED") { repo.accept(userId) }
    fun decline(userId: String) = change(null) { repo.decline(userId) }
    fun cancel(userId: String) = change(null) { repo.cancelRequest(userId) }
    fun remove(userId: String) = change("FRIEND REMOVED") { repo.remove(userId) }

    fun setClose(id: String, close: Boolean) {
        viewModelScope.launch { safe(false) { friendStore.setClose(id, close) } }
    }

    fun setCustom(ids: Set<String>) {
        viewModelScope.launch { safe(false) { friendStore.setCustom(ids) } }
    }

    // ------------------------------------------------------------------ groups

    /** [onCreated] runs only on success, so a failed try keeps what was typed. */
    fun createGroup(name: String, members: Set<String>, onCreated: () -> Unit) = change("GROUP CREATED") {
        repo.createGroup(name, members.toList()).also { if (it is HttpResult.Ok) onCreated() }
    }
    fun addMember(groupId: String, userId: String) = change(null) { repo.addMembers(groupId, listOf(userId)) }
    fun removeMember(groupId: String, userId: String) = change(null) { repo.removeMember(groupId, userId) }
    fun leaveGroup(groupId: String) = change("YOU LEFT THE GROUP") { repo.leaveGroup(groupId) }
    fun renameGroup(groupId: String, name: String) = change("RENAMED") { repo.renameGroup(groupId, name) }
    fun deleteGroup(groupId: String) = change("GROUP DELETED") { repo.deleteGroup(groupId) }

    private fun change(done: String?, block: suspend () -> HttpResult<*>) = act {
        val r = safe<HttpResult<*>>(HttpResult.NetworkError) { block() }
        reload()
        FriendsLogic.errorMessage(r) ?: done
    }

    private fun act(block: suspend () -> String?) {
        if (extra.value.busy) return
        extra.update { it.copy(busy = true, message = null) }
        viewModelScope.launch {
            val m = block()
            extra.update { it.copy(busy = false, message = m) }
        }
    }

    private companion object { const val USERNAME_DEBOUNCE_MS = 400L }
}
