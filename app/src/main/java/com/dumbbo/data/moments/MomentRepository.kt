package com.dumbbo.data.moments

import com.dumbbo.data.FriendStore
import com.dumbbo.domain.moments.Audience
import com.dumbbo.domain.moments.AudienceKind
import com.dumbbo.domain.moments.Friend
import com.dumbbo.domain.moments.FriendCode
import com.dumbbo.domain.moments.InboxMoment
import com.dumbbo.domain.moments.MomentCrypto
import com.dumbbo.domain.moments.MomentVisibility
import com.dumbbo.domain.moments.Group
import com.dumbbo.domain.moments.GroupMember
import com.dumbbo.domain.moments.Password
import com.dumbbo.domain.moments.Phone
import com.dumbbo.domain.moments.Username
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.time.OffsetDateTime
import java.util.Base64
import java.util.UUID

/** A Moment ready to show: decrypted JPEGs live in the app-private cache. */
class VisibleMoment(
    val moment: InboxMoment, val senderNickname: String, val selfie: File, val rear: File, val groupName: String? = null,
)

sealed interface PostOutcome {
    data class Sent(val momentId: String) : PostOutcome
    data object NoRecipients : PostOutcome
    data object ImageError : PostOutcome
    data class Failed(val reason: HttpResult<*>?) : PostOutcome
}

sealed interface RefreshOutcome {
    /** [newlyReceived]: unseen Moments from friends fetched for the first time in this refresh (own posts excluded). */
    data class Refreshed(val newlyReceived: List<VisibleMoment>) : RefreshOutcome
    data class Failed(val reason: HttpResult<*>) : RefreshOutcome
}

sealed interface AccountState {
    /** Not checked yet. */
    data object Loading : AccountState
    /** Signed in, but the profile could not be fetched (offline). */
    data object Unreachable : AccountState
    data object SignedOut : AccountState
    data object NeedsProfile : AccountState
    class Ready(val profile: RemoteProfile) : AccountState
}

sealed interface AuthOutcome {
    data object SignedIn : AuthOutcome
    data object CodeSent : AuthOutcome
    data object InvalidInput : AuthOutcome
    data object WeakPassword : AuthOutcome
    data object WrongCredentials : AuthOutcome
    data object EmailNotConfirmed : AuthOutcome
    data object EmailTaken : AuthOutcome
    data object BadCode : AuthOutcome
    data object RateLimited : AuthOutcome
    data class Failed(val reason: HttpResult<*>) : AuthOutcome
}

enum class RequestResult { SENT, ACCEPTED, FRIENDS }

/** Refusals the server names, so the UI can say why. */
enum class SocialError { FRIEND_LIMIT, GROUP_FULL, GROUP_LIMIT, NOT_FRIEND, RATE_LIMITED, USERNAME_TAKEN }

fun HttpResult<*>.socialError(): SocialError? {
    if (this !is HttpResult.HttpError) return null
    return when {
        "friend_limit" in bodySnippet -> SocialError.FRIEND_LIMIT
        "group_full" in bodySnippet -> SocialError.GROUP_FULL
        "group_limit" in bodySnippet -> SocialError.GROUP_LIMIT
        "not_friend" in bodySnippet -> SocialError.NOT_FRIEND
        code == 429 -> SocialError.RATE_LIMITED
        code == 409 -> SocialError.USERNAME_TAKEN
        else -> null
    }
}

/**
 * Orchestrates identity, friends, crypto and the [MomentBackend]. All mutating calls are serialized.
 * [prepareImage] is [com.dumbbo.data.ImagePrep.prepare] in production.
 */
class MomentRepository(
    private val backend: MomentBackend,
    private val auth: AccountAuth,
    private val friends: FriendStore,
    private val identity: IdentityStore,
    private val meta: MomentMetaStore,
    private val cacheRoot: File,
    private val prepareImage: (ByteArray) -> ByteArray?,
    private val nowMs: () -> Long = System::currentTimeMillis,
    /** How many Moments from others arrived in a refresh. */
    private val onReceived: (Int) -> Unit = {},
) {
    private val lock = Mutex()

    /** Bumped by every wipe, so work started for the previous account is thrown away. */
    @Volatile private var generation = 0
    private val _inbox = MutableStateFlow<List<InboxMoment>>(emptyList())

    /** Every write bumps [revisions], even when the list is equal, so observers (the widget) learn "a refresh finished". */
    private val inbox: InboxHolder = InboxHolder()
    private inner class InboxHolder {
        var value: List<InboxMoment>
            get() = _inbox.value
            set(v) { _inbox.value = v; rev.value = rev.value + 1 }
    }
    private val rev = MutableStateFlow(0L)

    /** 0 until the first inbox write in this process; then +1 per refresh, seen mark, unsend, clear and reset. */
    val revisions: kotlinx.coroutines.flow.StateFlow<Long> get() = rev

    /** Moments being posted right now: their rows may not exist yet, so refresh must not clean their blobs. */
    private val posting: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet()

    /** Local "seen" marks, so a refresh whose server snapshot predates markSeen does not undo them. */
    private val localSeen = java.util.concurrent.ConcurrentHashMap<String, Long>()

    /** Ids unsent while a refresh may be running; the refresh result must not resurrect them. */
    private val unsent: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet()

    private val _account = MutableStateFlow<AccountState>(AccountState.Loading)
    val account: StateFlow<AccountState> = _account

    /** My groups as last fetched. */
    private val _groups = MutableStateFlow<List<Group>>(emptyList())
    val groupList: StateFlow<List<Group>> = _groups

    init {
        auth.onSessionLost = { _account.value = AccountState.SignedOut }
    }

    companion object {
        private val EMAIL = Regex("[^@\\s]+@[^@\\s]+\\.[^@\\s]+")

        /** Server blob limit is 1 MiB. */
        const val MAX_BLOB = 1_000_000
    }

    val visibleMoments: Flow<List<VisibleMoment>> = combine(_inbox, friends.friends, _groups) { all, fs, gs ->
        MomentVisibility.visible(all, nowMs()).map { toVisible(it, fs, gs) }
    }

    private fun dir(id: String) = File(cacheRoot, id)
    private fun toVisible(m: InboxMoment, fs: List<Friend>, gs: List<Group>): VisibleMoment {
        val group = m.groupId?.let { id -> gs.firstOrNull { it.id == id } }
        val name = fs.firstOrNull { it.id == m.senderId }?.nickname
            ?: group?.members?.firstOrNull { it.id == m.senderId }?.name
        return VisibleMoment(m, name.orEmpty(), File(dir(m.id), "selfie.jpg"), File(dir(m.id), "rear.jpg"), group?.name)
    }

    private fun b64(b: ByteArray) = Base64.getEncoder().encodeToString(b)
    private fun unb64(s: String): ByteArray? = try { Base64.getDecoder().decode(s) } catch (_: IllegalArgumentException) { null }
    private fun ctx(momentId: String, senderId: String) = (momentId + senderId).toByteArray(Charsets.UTF_8)

    private suspend fun meId(): HttpResult<String> = backend.myUserId()

    // ------------------------------------------------------------------ account

    private suspend fun publicKey(): String? = identity.keyPairOrNull()?.let { b64(it.publicKey) }

    /** Fetches the profile and publishes this phone's key when it differs (new phone, or a reset). */
    suspend fun refreshAccount(): AccountState {
        val session = auth.current()
        if (session != null && !session.anonymous) claim(session.userId)
        val started = generation
        val next = if (session == null || session.anonymous) {
            AccountState.SignedOut
        } else {
            when (val r = backend.profile()) {
                is HttpResult.Ok -> r.value?.let { p ->
                    val mine = publicKey()
                    if (mine != null && mine != p.publicKey) backend.setPublicKey(mine)
                    AccountState.Ready(p)
                } ?: AccountState.NeedsProfile
                HttpResult.SessionLost -> AccountState.SignedOut
                else -> (_account.value as? AccountState.Ready) ?: AccountState.Unreachable
            }
        }
        if (started != generation) return _account.value
        _account.value = next
        return next
    }

    private fun email(raw: String): String? = raw.trim().lowercase().takeIf { EMAIL.matches(it) }

    private fun authError(r: HttpResult<*>): AuthOutcome {
        if (r !is HttpResult.HttpError) return AuthOutcome.Failed(r)
        val body = r.bodySnippet
        return when {
            r.code == 429 -> AuthOutcome.RateLimited
            "weak_password" in body -> AuthOutcome.WeakPassword
            "email_not_confirmed" in body -> AuthOutcome.EmailNotConfirmed
            "email_exists" in body || "user_already_exists" in body -> AuthOutcome.EmailTaken
            "otp_expired" in body -> AuthOutcome.BadCode
            "invalid_credentials" in body -> AuthOutcome.WrongCredentials
            else -> AuthOutcome.Failed(r)
        }
    }

    private suspend fun signedIn(r: HttpResult<Unit>): AuthOutcome {
        if (r !is HttpResult.Ok) return authError(r)
        refreshAccount()
        return AuthOutcome.SignedIn
    }

    suspend fun signUpEmail(email: String, password: String): AuthOutcome {
        val e = email(email) ?: return AuthOutcome.InvalidInput
        if (!Password.isValid(password)) return AuthOutcome.WeakPassword
        return when (val r = auth.signUpEmail(e, password)) {
            is HttpResult.Ok -> if (r.value) AuthOutcome.CodeSent else signedIn(HttpResult.Ok(Unit))
            else -> authError(r)
        }
    }

    suspend fun verifyEmailCode(email: String, code: String): AuthOutcome {
        val e = email(email) ?: return AuthOutcome.InvalidInput
        return signedIn(auth.verifyEmailCode(e, code.trim()))
    }

    suspend fun signInEmail(email: String, password: String): AuthOutcome {
        val e = email(email) ?: return AuthOutcome.InvalidInput
        val outcome = signedIn(auth.signInEmail(e, password))
        // The code from sign-up may be long expired: send another to the address that still needs one.
        if (outcome == AuthOutcome.EmailNotConfirmed) auth.resendSignUpCode(e)
        return outcome
    }

    suspend fun requestPasswordReset(email: String): AuthOutcome {
        val e = email(email) ?: return AuthOutcome.InvalidInput
        val r = auth.requestPasswordReset(e)
        return if (r is HttpResult.Ok) AuthOutcome.CodeSent else authError(r)
    }

    suspend fun resetPassword(email: String, code: String, newPassword: String): AuthOutcome {
        val e = email(email) ?: return AuthOutcome.InvalidInput
        if (!Password.isValid(newPassword)) return AuthOutcome.WeakPassword
        return signedIn(auth.resetPassword(e, code.trim(), newPassword))
    }

    suspend fun signInGoogle(idToken: String, nonce: String? = null): AuthOutcome =
        signedIn(auth.signInGoogle(idToken, nonce))

    /** Signs out and removes everything that belonged to the account from this phone. */
    suspend fun signOut() {
        auth.signOut()
        lock.withLock { wipeLocal() }
        _account.value = AccountState.SignedOut
    }

    /** Data left by another account (its session expired, then someone else signed in) is removed first. */
    private suspend fun claim(userId: String) = lock.withLock {
        val owner = meta.owner()
        if (owner == userId) return@withLock
        if (owner != null) wipeLocal()
        meta.setOwner(userId)
    }

    private suspend fun wipeLocal() {
        generation++
        localSeen.clear()
        friends.replaceAll(emptyList())
        withContext(Dispatchers.IO) { cacheRoot.deleteRecursively() }
        meta.clear()
        _groups.value = emptyList()
        inbox.value = emptyList()
    }

    suspend fun usernameAvailable(raw: String): HttpResult<Boolean> =
        Username.normalize(raw)?.let { backend.usernameAvailable(it) } ?: HttpResult.Ok(false)

    /** [phone] blank or null = none. */
    suspend fun saveProfile(username: String, name: String, phone: String?, searchable: Boolean): HttpResult<Unit> {
        val user = Username.normalize(username) ?: return httpError(400, "invalid username")
        val nick = FriendCode.sanitizeNickname(name)
        if (nick.isEmpty()) return httpError(400, "empty name")
        val number = phone?.takeIf { it.isNotBlank() }?.let { Phone.normalize(it) ?: return httpError(400, "invalid phone") }
        val key = publicKey() ?: return HttpResult.NotConfigured
        val r = backend.saveProfile(user, nick, number, searchable, key)
        if (r is HttpResult.Ok) {
            val me = (meId() as? HttpResult.Ok)?.value.orEmpty()
            val mail = (_account.value as? AccountState.Ready)?.profile?.email.orEmpty()
            _account.value = AccountState.Ready(RemoteProfile(me, user, nick, number, mail, searchable, key))
            refreshAccount()
        }
        return r
    }

    // ------------------------------------------------------------------ friends

    suspend fun search(query: String): HttpResult<List<UserSummary>> {
        val q = query.trim().removePrefix("@")
        // Phone numbers are stored without separators; usernames and emails in lowercase.
        val normalized = Phone.normalize(q) ?: q.lowercase()
        return if (normalized.isEmpty()) HttpResult.Ok(emptyList()) else backend.search(normalized)
    }

    suspend fun sendRequest(userId: String): HttpResult<RequestResult> {
        val r = backend.sendRequest(userId).map {
            when (it) {
                "accepted" -> RequestResult.ACCEPTED
                "friends" -> RequestResult.FRIENDS
                else -> RequestResult.SENT
            }
        }
        if (r is HttpResult.Ok && r.value != RequestResult.SENT) syncFriends()
        return r
    }

    suspend fun cancelRequest(userId: String): HttpResult<Unit> = backend.cancelRequest(userId)
    suspend fun decline(userId: String): HttpResult<Unit> = backend.declineRequest(userId)

    suspend fun accept(userId: String): HttpResult<Unit> {
        val r = backend.acceptRequest(userId)
        if (r is HttpResult.Ok) syncFriends()
        return r
    }

    suspend fun incoming(): HttpResult<List<UserSummary>> = pending(incoming = true)
    suspend fun outgoing(): HttpResult<List<UserSummary>> = pending(incoming = false)

    private suspend fun pending(incoming: Boolean): HttpResult<List<UserSummary>> =
        backend.requests().map { all -> all.filter { it.incoming == incoming }.map { it.user } }

    /** Replaces the cached friend list with the server's, keeping local CLOSE marks. */
    suspend fun syncFriends(): HttpResult<Unit> = lock.withLock {
        when (val r = backend.friends()) {
            is HttpResult.Ok -> {
                friends.replaceAll(
                    r.value.mapNotNull { u ->
                        val key = unb64(u.publicKey) ?: return@mapNotNull null
                        val nick = FriendCode.sanitizeNickname(u.name).ifEmpty { u.username }
                        Friend(u.userId, nick, key, username = u.username)
                    },
                )
                HttpResult.Ok(Unit)
            }
            else -> r.map { }
        }
    }

    /** Removes locally first (no more fetching from them), then on the server. Their cached Moments go on next refresh. */
    suspend fun remove(userId: String): HttpResult<Unit> = lock.withLock {
        friends.remove(userId)
        backend.removeFriend(userId)
    }

    // ------------------------------------------------------------------ groups

    suspend fun groups(): HttpResult<List<Group>> {
        val started = generation
        return backend.groups().map { list ->
            list.map { g ->
            Group(
                g.id, g.name, g.adminId,
                g.members.mapNotNull { m ->
                    val key = unb64(m.publicKey)?.takeIf { MomentCrypto.isValidPublicKey(it) } ?: return@mapNotNull null
                    GroupMember(m.userId, m.username, FriendCode.sanitizeNickname(m.name).ifEmpty { m.username }, key)
                },
            )
        }.also { if (started == generation) _groups.value = it }
        }
    }

    private suspend fun <T> thenReload(r: HttpResult<T>): HttpResult<T> {
        if (r is HttpResult.Ok) groups()
        return r
    }

    suspend fun createGroup(name: String, memberIds: List<String>): HttpResult<String> {
        val clean = Group.sanitizeName(name)
        if (clean.isEmpty()) return httpError(400, "empty name")
        return thenReload(backend.createGroup(clean, memberIds))
    }

    suspend fun addMembers(groupId: String, memberIds: List<String>) = thenReload(backend.addMembers(groupId, memberIds))
    suspend fun removeMember(groupId: String, userId: String) = thenReload(backend.removeMember(groupId, userId))
    suspend fun leaveGroup(groupId: String) = thenReload(backend.leaveGroup(groupId))
    suspend fun deleteGroup(groupId: String) = thenReload(backend.deleteGroup(groupId))

    suspend fun renameGroup(groupId: String, name: String): HttpResult<Unit> {
        val clean = Group.sanitizeName(name)
        if (clean.isEmpty()) return httpError(400, "empty name")
        return thenReload(backend.renameGroup(groupId, clean))
    }

    // ------------------------------------------------------------------ post

    suspend fun post(
        selfieRaw: ByteArray, rearRaw: ByteArray, audience: AudienceKind, momentId: String = UUID.randomUUID().toString(),
        /** Sends to this group instead of [audience]. */
        groupId: String? = null,
    ): PostOutcome {
        // Best effort, so a friend's new phone or a changed group is picked up; offline uses what we have.
        val keys = LinkedHashMap<String, ByteArray>()
        var groupIds: List<String> = emptyList()
        if (groupId == null) {
            syncFriends()
        } else {
            val g = when (val r = groups()) {
                is HttpResult.Ok -> r.value.firstOrNull { it.id == groupId } ?: return PostOutcome.NoRecipients
                else -> return PostOutcome.Failed(r)
            }
            g.members.forEach { keys[it.id] = it.publicKey }
            groupIds = g.members.map { it.id }
        }
        val fs = friends.friends.first()
        fs.forEach { if (groupId == null) keys[it.id] = it.publicKey }
        var recipients = if (groupId == null) Audience.resolve(audience, fs, friends.customIds.first()) else groupIds
        if (groupId == null && recipients.isEmpty()) return PostOutcome.NoRecipients
        val me = when (val r = meId()) {
            is HttpResult.Ok -> r.value
            else -> return PostOutcome.Failed(r)
        }
        recipients = recipients.filter { it != me }
        if (recipients.isEmpty()) return PostOutcome.NoRecipients
        val kp = identity.keyPairOrNull() ?: return PostOutcome.Failed(null)
        val (selfie, rear) = withContext(Dispatchers.Default) { prepareImage(selfieRaw) to prepareImage(rearRaw) }
        if (selfie == null || rear == null) return PostOutcome.ImageError
        val key = MomentCrypto.newContentKey()
        val encSelfie = MomentCrypto.encrypt(selfie, key)
        val encRear = MomentCrypto.encrypt(rear, key)
        if (encSelfie.size > MAX_BLOB || encRear.size > MAX_BLOB) return PostOutcome.ImageError
        val c = ctx(momentId, me)
        val wraps = LinkedHashMap<String, String>()
        try {
            for (id in recipients) {
                wraps[id] = b64(MomentCrypto.wrapKey(key, keys.getValue(id), c))
            }
            wraps[me] = b64(MomentCrypto.wrapKey(key, kp.publicKey, c))
        } catch (_: IllegalArgumentException) {
            return PostOutcome.Failed(null)
        }
        // Recorded BEFORE the upload so a partial post (dropped network, failed rollback) is cleaned up later:
        // once its row is confirmed gone, refresh deletes the blobs.
        meta.addOwn(momentId)
        posting += momentId
        try {
            val r = backend.createMoment(momentId, encSelfie, encRear, wraps, groupId)
            if (r !is HttpResult.Ok) return PostOutcome.Failed(r)
        } finally {
            posting -= momentId
        }
        return PostOutcome.Sent(momentId)
    }

    // ------------------------------------------------------------------ inbox

    /**
     * Network and decryption run WITHOUT the lock, so markSeen/post/unsend from the UI are never blocked by a
     * slow download. The lock is held only to publish the result and purge the cache.
     */
    suspend fun refresh(): RefreshOutcome {
        val me = when (val r = meId()) {
            is HttpResult.Ok -> r.value
            is HttpResult.HttpError, HttpResult.NetworkError, HttpResult.NotConfigured, HttpResult.SessionLost ->
                return RefreshOutcome.Failed(r)
        }
        claim(me)
        val started = generation
        val ownAtStart = meta.ownIds() // before the inbox read: an id added later is never judged against an older snapshot
        val remote = when (val r = backend.inbox()) {
            is HttpResult.Ok -> r.value
            else -> return RefreshOutcome.Failed(r)
        }
        val kp = identity.keyPairOrNull()
        // A friendship accepted on their side, or a group change, shows up here. A failed friend sync keeps the cache;
        // without the group list, group Moments cannot be judged, so nothing is purged.
        syncFriends()
        val gs = when (val r = groups()) {
            is HttpResult.Ok -> r.value
            else -> return RefreshOutcome.Failed(r)
        }
        val members = gs.associate { g -> g.id to g.members.map { it.id }.toSet() }
        val fs = friends.friends.first()
        val friendIds = fs.map { it.id }.toSet()
        val receivedMeta = meta.received()
        val now = nowMs()

        // 1. Visibility FIRST (provisional receivedAt = first-seen time, or now), so nothing invisible is downloaded.
        class Cand(val m: RemoteMoment, val created: Long, val seen: Long?, val received: Long?)
        val cands = remote.mapNotNull { m ->
            // removed friend or left group: no more fetching
            if (!MomentVisibility.allowedSender(m.senderId, m.groupId, me, friendIds, members)) return@mapNotNull null
            val created = parseTime(m.createdAtServer) ?: return@mapNotNull null
            Cand(m, created, m.seenAt?.let { parseTime(it) }, receivedMeta[m.id])
        }
        val provisional = cands.map { InboxMoment(it.m.id, it.m.senderId, it.created, it.seen, it.received ?: now, it.m.groupId) }
        val visibleIds = MomentVisibility.visible(provisional, now).map { it.id }.toSet()

        // 2. Download only visible Moments that are not already cached.
        val built = mutableListOf<InboxMoment>()
        val fresh = mutableListOf<InboxMoment>()
        for (c in cands) {
            val m = c.m
            if (m.id !in visibleIds) continue
            val cached = File(dir(m.id), "selfie.jpg").exists() && File(dir(m.id), "rear.jpg").exists()
            var received = c.received
            if (!cached || received == null) {
                if (kp == null || !fetch(m, kp)) continue
                received = received ?: now
                meta.setReceived(m.id, received)
                if (m.senderId != me && c.seen == null) fresh += InboxMoment(m.id, m.senderId, c.created, c.seen, received, m.groupId)
            }
            built += InboxMoment(m.id, m.senderId, c.created, c.seen, received, m.groupId)
        }
        val keepIds = MomentVisibility.visible(built, now).map { it.id }.toSet()
        val remoteIds = remote.map { it.id }.toSet()

        // Own blobs: removed ONLY when the row no longer exists server-side (server cleanup or unsend).
        // Never because of our own viewing, expiry or supersede: recipients may still need them.
        for (id in ownAtStart) {
            if (id in remoteIds || id in posting) continue
            if (backend.deleteObjects(me, id) is HttpResult.Ok) meta.removeOwn(listOf(id))
        }

        return lock.withLock {
            if (started != generation) { // signed out while downloading
                val ids = built.map { it.id }
                withContext(Dispatchers.IO) { ids.forEach { dir(it).deleteRecursively() } }
                meta.removeReceived(ids)
                return@withLock RefreshOutcome.Failed(HttpResult.SessionLost)
            }
            val gone = unsent.toSet()
            val known = (cacheRoot.listFiles()?.filter { it.isDirectory }?.map { it.name }.orEmpty() + meta.received().keys).toSet()
            val purge = known.filter { it !in keepIds || it in gone }
            withContext(Dispatchers.IO) { purge.forEach { dir(it).deleteRecursively() } }
            meta.removeReceived(purge)
            // Keep a local "seen" that raced with this refresh.
            val visible = built.filter { it.id in keepIds && it.id !in gone }
                .map { if (it.seenAtMillis == null && localSeen[it.id] != null) it.copy(seenAtMillis = localSeen[it.id]) else it }
            inbox.value = visible
            val new = MomentVisibility.visible(fresh, now).filter { it.id in keepIds && it.id !in gone }
            if (new.isNotEmpty()) onReceived(new.size)
            RefreshOutcome.Refreshed(new.map { toVisible(it, fs, gs) })
        }
    }

    private fun parseTime(s: String): Long? = try {
        OffsetDateTime.parse(s).toInstant().toEpochMilli()
    } catch (_: java.time.format.DateTimeParseException) {
        null
    }

    /** Download + decrypt both photos into the cache. False on any failure (nothing is left half-written). */
    private suspend fun fetch(m: RemoteMoment, kp: com.dumbbo.domain.moments.KeyPair32): Boolean {
        val wrapped = unb64(m.wrappedKey) ?: return false
        val key = MomentCrypto.unwrapKey(wrapped, kp, ctx(m.id, m.senderId)) ?: return false
        val selfie = (backend.download(m.senderId, m.id, MomentPart.SELFIE) as? HttpResult.Ok)?.value ?: return false
        val rear = (backend.download(m.senderId, m.id, MomentPart.REAR) as? HttpResult.Ok)?.value ?: return false
        val ps = MomentCrypto.decrypt(selfie, key) ?: return false
        val pr = MomentCrypto.decrypt(rear, key) ?: return false
        return withContext(Dispatchers.IO) {
            val d = dir(m.id)
            try {
                d.mkdirs()
                File(d, "selfie.jpg").writeBytes(ps)
                File(d, "rear.jpg").writeBytes(pr)
                true
            } catch (_: IOException) {
                d.deleteRecursively()
                false
            }
        }
    }

    suspend fun markSeen(id: String): HttpResult<Unit> = lock.withLock {
        val r = backend.markSeen(id)
        if (r is HttpResult.Ok) {
            val now = nowMs()
            localSeen.putIfAbsent(id, now)
            inbox.value = inbox.value.map { if (it.id == id && it.seenAtMillis == null) it.copy(seenAtMillis = now) else it }
        }
        r
    }

    /** [onlyFor] null = everyone. A full unsend also purges our local copy. */
    suspend fun unsend(id: String, onlyFor: Set<String>? = null): HttpResult<Unit> = lock.withLock {
        val r = backend.unsend(id, onlyFor)
        if (r is HttpResult.Ok && onlyFor == null) {
            unsent += id
            withContext(Dispatchers.IO) { dir(id).deleteRecursively() }
            meta.removeReceived(listOf(id))
            meta.removeOwn(listOf(id))
            inbox.value = inbox.value.filter { it.id != id }
        }
        r
    }

    /** Ids of Moments this phone posted (for telling own posts from friends' in the inbox). */
    suspend fun ownMomentIds(): Set<String> = meta.ownIds()

    /** Current friends (not us) who still hold a recipient row of our Moment [id]; failure is passed through. */
    suspend fun recipientFriends(id: String): HttpResult<List<Friend>> {
        val me = when (val r = meId()) {
            is HttpResult.Ok -> r.value
            else -> return r.map { emptyList() }
        }
        return when (val r = backend.recipients(id)) {
            is HttpResult.Ok -> {
                val fs = friends.friends.first()
                HttpResult.Ok(fs.filter { it.id in r.value && it.id != me })
            }
            else -> r.map { emptyList() }
        }
    }

    /** Wipes every local decrypted photo (e.g. when Moments is switched off). */
    suspend fun clearCache() = lock.withLock {
        withContext(Dispatchers.IO) { cacheRoot.deleteRecursively() }
        meta.removeReceived(meta.received().keys)
        inbox.value = emptyList()
    }

    /**
     * Explicit identity reset (the UI offers it when the key is unreadable): forgets the key pair and the session
     * and clears everything cached. Signing in again publishes a new key; the friend list comes from the server.
     */
    suspend fun resetIdentity(): Boolean {
        val ok = lock.withLock {
            val sessionOk = backend.resetSession()
            identity.reset()
            wipeLocal()
            sessionOk
        }
        _account.value = AccountState.SignedOut
        return ok
    }
}
