package com.dumbbo.data.moments

import com.dumbbo.data.FriendStore
import com.dumbbo.domain.moments.Audience
import com.dumbbo.domain.moments.AudienceKind
import com.dumbbo.domain.moments.Friend
import com.dumbbo.domain.moments.FriendCode
import com.dumbbo.domain.moments.InboxMoment
import com.dumbbo.domain.moments.MomentCrypto
import com.dumbbo.domain.moments.MomentVisibility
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
class VisibleMoment(val moment: InboxMoment, val senderNickname: String, val selfie: File, val rear: File)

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

sealed interface AddOutcome {
    data object Added : AddOutcome
    data object InvalidCode : AddOutcome
    data object IsMe : AddOutcome
    data object CapReached : AddOutcome
    data class RequestFailed(val reason: HttpResult<*>) : AddOutcome
}

/**
 * Orchestrates identity, friends, crypto and the [MomentBackend]. All mutating calls are serialized.
 * [prepareImage] is [com.dumbbo.data.ImagePrep.prepare] in production.
 */
class MomentRepository(
    private val backend: MomentBackend,
    private val friends: FriendStore,
    private val identity: IdentityStore,
    private val meta: MomentMetaStore,
    private val cacheRoot: File,
    private val prepareImage: (ByteArray) -> ByteArray?,
    private val nowMs: () -> Long = System::currentTimeMillis,
) {
    private val lock = Mutex()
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

    companion object {
        /** Server blob limit is 1 MiB. */
        const val MAX_BLOB = 1_000_000
    }

    val visibleMoments: Flow<List<VisibleMoment>> = combine(_inbox, friends.friends) { all, fs ->
        MomentVisibility.visible(all, nowMs()).map { toVisible(it, fs) }
    }

    private fun dir(id: String) = File(cacheRoot, id)
    private fun toVisible(m: InboxMoment, fs: List<Friend>) = VisibleMoment(
        m, fs.firstOrNull { it.id == m.senderId }?.nickname.orEmpty(), File(dir(m.id), "selfie.jpg"), File(dir(m.id), "rear.jpg"),
    )

    private fun b64(b: ByteArray) = Base64.getEncoder().encodeToString(b)
    private fun unb64(s: String): ByteArray? = try { Base64.getDecoder().decode(s) } catch (_: IllegalArgumentException) { null }
    private fun ctx(momentId: String, senderId: String) = (momentId + senderId).toByteArray(Charsets.UTF_8)

    private suspend fun meId(): HttpResult<String> = backend.myUserId()

    // ------------------------------------------------------------------ profile + friends

    suspend fun ensureProfile(nickname: String): HttpResult<Unit> {
        val kp = identity.keyPairOrNull() ?: return HttpResult.NotConfigured
        val nick = FriendCode.sanitizeNickname(nickname)
        if (nick.isEmpty()) return httpError(400, "empty nickname")
        return backend.upsertProfile(b64(kp.publicKey), nick)
    }

    /** The shareable friend code; null when not signed in / not configured / no identity. */
    suspend fun myCode(nickname: String): String? {
        val id = (meId() as? HttpResult.Ok)?.value ?: return null
        val kp = identity.keyPairOrNull() ?: return null
        return try {
            FriendCode.encode(id, kp.publicKey, nickname)
        } catch (_: IllegalArgumentException) {
            null
        }
    }

    suspend fun addFromCode(text: String): AddOutcome = lock.withLock {
        val d = FriendCode.decode(text) ?: return AddOutcome.InvalidCode
        val me = when (val r = meId()) {
            is HttpResult.Ok -> r.value
            else -> return AddOutcome.RequestFailed(r)
        }
        if (d.userId.equals(me, ignoreCase = true)) return AddOutcome.IsMe
        val existing = friends.friends.first().any { it.id == d.userId }
        var added = false
        if (!existing) {
            if (!friends.add(Friend(d.userId, d.nickname, d.publicKey))) return AddOutcome.CapReached
            added = true
        }
        val r = backend.sendFriendRequest(d.userId)
        if (r is HttpResult.Ok || (r is HttpResult.HttpError && r.code == 409)) return AddOutcome.Added
        if (added) friends.remove(d.userId)
        AddOutcome.RequestFailed(r)
    }

    /** Requests from people who added us and whom we have not added back; invalid keys/nicknames are dropped. */
    suspend fun pendingRequests(): HttpResult<List<IncomingRequest>> {
        val r = backend.incomingRequests()
        if (r !is HttpResult.Ok) return r
        val have = friends.friends.first().map { it.id }.toSet()
        return HttpResult.Ok(
            r.value.mapNotNull { q ->
                val nick = FriendCode.sanitizeNickname(q.nickname)
                val key = unb64(q.publicKey)
                if (q.userId in have || nick.isEmpty() || key == null || !MomentCrypto.isValidPublicKey(key) ||
                    !FriendCode.isValidId(q.userId)
                ) null else IncomingRequest(q.userId, nick, q.publicKey)
            },
        )
    }

    suspend fun accept(userId: String): AddOutcome = lock.withLock {
        val p = when (val r = backend.friendProfile(userId)) {
            is HttpResult.Ok -> r.value ?: return AddOutcome.InvalidCode
            else -> return AddOutcome.RequestFailed(r)
        }
        val key = unb64(p.publicKey)
        val nick = FriendCode.sanitizeNickname(p.nickname)
        if (key == null || !MomentCrypto.isValidPublicKey(key) || nick.isEmpty() || !FriendCode.isValidId(p.userId)) {
            return AddOutcome.InvalidCode
        }
        val existing = friends.friends.first().any { it.id == p.userId }
        var added = false
        if (!existing) {
            if (!friends.add(Friend(p.userId, nick, key))) return AddOutcome.CapReached
            added = true
        }
        val r = backend.acceptRequest(p.userId)
        if (r is HttpResult.Ok || (r is HttpResult.HttpError && r.code == 409)) return AddOutcome.Added
        if (added) friends.remove(p.userId)
        AddOutcome.RequestFailed(r)
    }

    /** Removes locally first (no more fetching from them), then on the server. Their cached Moments go on next refresh. */
    suspend fun remove(userId: String): HttpResult<Unit> = lock.withLock {
        friends.remove(userId)
        backend.removeFriend(userId)
    }

    // ------------------------------------------------------------------ post

    suspend fun post(
        selfieRaw: ByteArray, rearRaw: ByteArray, audience: AudienceKind, momentId: String = UUID.randomUUID().toString(),
    ): PostOutcome {
        val fs = friends.friends.first()
        val recipients = Audience.resolve(audience, fs, friends.customIds.first())
        if (recipients.isEmpty()) return PostOutcome.NoRecipients
        val me = when (val r = meId()) {
            is HttpResult.Ok -> r.value
            else -> return PostOutcome.Failed(r)
        }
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
                val f = fs.first { it.id == id }
                wraps[id] = b64(MomentCrypto.wrapKey(key, f.publicKey, c))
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
            val r = backend.createMoment(momentId, encSelfie, encRear, wraps)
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
        val ownAtStart = meta.ownIds() // before the inbox read: an id added later is never judged against an older snapshot
        val remote = when (val r = backend.inbox()) {
            is HttpResult.Ok -> r.value
            else -> return RefreshOutcome.Failed(r)
        }
        val kp = identity.keyPairOrNull()
        val fs = friends.friends.first()
        val friendIds = fs.map { it.id }.toSet()
        val receivedMeta = meta.received()
        val now = nowMs()

        // 1. Visibility FIRST (provisional receivedAt = first-seen time, or now), so nothing invisible is downloaded.
        class Cand(val m: RemoteMoment, val created: Long, val seen: Long?, val received: Long?)
        val cands = remote.mapNotNull { m ->
            if (m.senderId != me && m.senderId !in friendIds) return@mapNotNull null // removed friend: no more fetching
            val created = parseTime(m.createdAtServer) ?: return@mapNotNull null
            Cand(m, created, m.seenAt?.let { parseTime(it) }, receivedMeta[m.id])
        }
        val provisional = cands.map { InboxMoment(it.m.id, it.m.senderId, it.created, it.seen, it.received ?: now) }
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
                if (m.senderId != me && c.seen == null) fresh += InboxMoment(m.id, m.senderId, c.created, c.seen, received)
            }
            built += InboxMoment(m.id, m.senderId, c.created, c.seen, received)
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
            val gone = unsent.toSet()
            val known = (cacheRoot.listFiles()?.filter { it.isDirectory }?.map { it.name }.orEmpty() + meta.received().keys).toSet()
            val purge = known.filter { it !in keepIds || it in gone }
            withContext(Dispatchers.IO) { purge.forEach { dir(it).deleteRecursively() } }
            meta.removeReceived(purge)
            // Keep a local "seen" that raced with this refresh.
            val visible = built.filter { it.id in keepIds && it.id !in gone }
                .map { if (it.seenAtMillis == null && localSeen[it.id] != null) it.copy(seenAtMillis = localSeen[it.id]) else it }
            inbox.value = visible
            RefreshOutcome.Refreshed(
                MomentVisibility.visible(fresh, now).filter { it.id in keepIds && it.id !in gone }.map { toVisible(it, fs) },
            )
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
     * Explicit identity reset (the UI offers it when the identity or session is lost): forgets the key pair and
     * the anonymous session, and clears friends, cached photos and Moments bookkeeping. A new identity and a new
     * anonymous user are created lazily on next use. Friends must be re-added.
     */
    suspend fun resetIdentity(): Boolean = lock.withLock {
        val sessionOk = backend.resetSession()
        identity.reset()
        friends.friends.first().forEach { friends.remove(it.id) }
        withContext(Dispatchers.IO) { cacheRoot.deleteRecursively() }
        meta.clear()
        inbox.value = emptyList()
        sessionOk
    }
}
