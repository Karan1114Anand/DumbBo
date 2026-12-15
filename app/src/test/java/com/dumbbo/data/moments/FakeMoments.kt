package com.dumbbo.data.moments

import com.dumbbo.data.FriendStore
import com.dumbbo.domain.moments.Friend
import com.dumbbo.domain.moments.FriendCodec
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import java.time.Instant

/** Shared fake Supabase: several [FakeBackend] users talk to one of these. */
class FakeServer {
    var nowMs = 1_800_000_000_000L
    class Row(val id: String, val sender: String, val createdMs: Long)
    class Rec(val momentId: String, val recipient: String, val wrapped: String, var seenMs: Long? = null)
    val profiles = mutableMapOf<String, Pair<String, String>>() // uid -> (nickname, pubkey b64)
    val friendships = mutableSetOf<Pair<String, String>>()
    val moments = mutableMapOf<String, Row>()
    val recs = mutableListOf<Rec>()
    val blobs = mutableMapOf<String, ByteArray>() // "sender/moment/file"
    var failUpload = false
    val downloads = mutableListOf<String>()
}

class FakeBackend(private val s: FakeServer, private val me: String) : MomentBackend {
    var offline = false
    /** When set, downloads suspend until it completes (to prove refresh does not hold the repository lock). */
    var downloadGate: kotlinx.coroutines.CompletableDeferred<Unit>? = null
    var downloadStarted = kotlinx.coroutines.CompletableDeferred<Unit>()
    private inline fun <T> net(f: () -> HttpResult<T>): HttpResult<T> = if (offline) HttpResult.NetworkError else f()
    override suspend fun myUserId(): HttpResult<String> = HttpResult.Ok(me)
    var resets = 0
    override suspend fun resetSession(): Boolean { resets++; return true }
    override suspend fun upsertProfile(publicKey: String, nickname: String) = net {
        s.profiles[me] = nickname to publicKey; HttpResult.Ok(Unit)
    }
    override suspend fun sendFriendRequest(friendId: String) = net {
        if (!s.friendships.add(me to friendId)) httpError(409, "dup") else HttpResult.Ok(Unit)
    }
    override suspend fun incomingRequests() = net {
        HttpResult.Ok(
            s.friendships.filter { it.second == me && (me to it.first) !in s.friendships }.mapNotNull { (u, _) ->
                s.profiles[u]?.let { IncomingRequest(u, it.first, it.second) }
            },
        )
    }
    override suspend fun acceptRequest(friendId: String) = sendFriendRequest(friendId)
    override suspend fun removeFriend(friendId: String) = net {
        s.friendships.remove(me to friendId); s.friendships.remove(friendId to me); HttpResult.Ok(Unit)
    }
    override suspend fun friendProfile(userId: String) = net {
        HttpResult.Ok(s.profiles[userId]?.let { RemoteProfile(userId, it.first, it.second) })
    }
    override suspend fun createMoment(id: String, selfie: ByteArray, rear: ByteArray, wraps: Map<String, String>) = net {
        if (s.failUpload) return@net httpError(500, "upload")
        s.moments[id] = FakeServer.Row(id, me, s.nowMs)
        s.blobs["$me/$id/selfie.bin"] = selfie
        s.blobs["$me/$id/rear.bin"] = rear
        wraps.forEach { (r, w) -> s.recs += FakeServer.Rec(id, r, w) }
        HttpResult.Ok(Unit)
    }
    override suspend fun inbox() = net {
        HttpResult.Ok(
            s.recs.filter { it.recipient == me && s.moments.containsKey(it.momentId) }.map {
                val m = s.moments.getValue(it.momentId)
                RemoteMoment(
                    it.momentId, m.sender, Instant.ofEpochMilli(m.createdMs).toString(),
                    it.seenMs?.let { ms -> Instant.ofEpochMilli(ms).toString() }, it.wrapped,
                )
            },
        )
    }
    override suspend fun download(senderId: String, momentId: String, which: MomentPart): HttpResult<ByteArray> = net {
        downloadStarted.complete(Unit)
        downloadGate?.await()
        s.downloads += "$momentId/${which.file}"
        val b = s.blobs["$senderId/$momentId/${which.file}"]
        val allowed = s.recs.any { it.momentId == momentId && it.recipient == me } || senderId == me
        if (b == null || !allowed) httpError(404, "nf") else HttpResult.Ok(b)
    }
    override suspend fun markSeen(id: String) = net {
        s.recs.filter { it.momentId == id && it.recipient == me }.forEach { if (it.seenMs == null) it.seenMs = s.nowMs }
        HttpResult.Ok(Unit)
    }
    override suspend fun unsend(id: String, onlyFor: Set<String>?) = net {
        if (s.moments[id]?.sender != me) return@net httpError(403, "no")
        if (onlyFor == null) {
            s.moments.remove(id); s.recs.removeAll { it.momentId == id }; s.blobs.keys.removeAll { it.contains("/$id/") }
        } else s.recs.removeAll { it.momentId == id && it.recipient in onlyFor }
        HttpResult.Ok(Unit)
    }
    override suspend fun recipients(momentId: String): HttpResult<Set<String>> = net {
        if (s.moments[momentId]?.sender != me) return@net httpError(403, "no")
        HttpResult.Ok(s.recs.filter { it.momentId == momentId }.map { it.recipient }.toSet())
    }
    override suspend fun deleteObjects(senderId: String, momentId: String) = net {
        s.blobs.keys.removeAll { it.startsWith("$senderId/$momentId/") }; HttpResult.Ok(Unit)
    }
}

class InMemoryFriendStore : FriendStore {
    private val st = MutableStateFlow<Pair<List<Friend>, Set<String>>>(emptyList<Friend>() to emptySet())
    override val friends = st.map { it.first }
    override val customIds = st.map { it.second }
    override suspend fun add(f: Friend): Boolean {
        val (fs, cs) = st.value
        if (fs.size >= FriendCodec.MAX_FRIENDS || fs.any { it.id == f.id }) return false
        st.value = (fs + f) to cs; return true
    }
    override suspend fun remove(id: String): Boolean {
        val (fs, cs) = st.value
        if (fs.none { it.id == id }) return false
        st.value = fs.filter { it.id != id } to (cs - id); return true
    }
    override suspend fun setClose(id: String, close: Boolean): Boolean {
        val (fs, cs) = st.value
        st.value = fs.map { if (it.id == id) it.copy(close = close) else it } to cs; return true
    }
    override suspend fun setCustom(ids: Set<String>): Boolean { st.value = st.value.first to ids; return true }
}
