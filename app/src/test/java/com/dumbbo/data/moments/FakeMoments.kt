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
    class Row(val id: String, val sender: String, val createdMs: Long, val groupId: String? = null)
    class Grp(var name: String, var adminId: String, val members: MutableList<String>)
    class Rec(val momentId: String, val recipient: String, val wrapped: String, var seenMs: Long? = null)
    val profiles = mutableMapOf<String, RemoteProfile>()
    val friendships = mutableSetOf<Pair<String, String>>()
    val requests = mutableSetOf<Pair<String, String>>() // from -> to
    val groups = mutableMapOf<String, Grp>()
    fun befriend(a: String, b: String) { friendships += a to b; friendships += b to a; requests -= a to b; requests -= b to a }
    fun summary(uid: String) = profiles.getValue(uid).let { UserSummary(uid, it.username, it.name, it.publicKey) }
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
    private fun ok() = HttpResult.Ok(Unit)
    override suspend fun profile() = net { HttpResult.Ok(s.profiles[me]) }
    override suspend fun usernameAvailable(username: String) = net {
        HttpResult.Ok(s.profiles.none { it.key != me && it.value.username == username })
    }
    override suspend fun saveProfile(username: String, name: String, phone: String?, searchable: Boolean, publicKey: String) = net {
        if (s.profiles.any { it.key != me && it.value.username == username }) return@net httpError(409, "duplicate")
        s.profiles[me] = RemoteProfile(me, username, name, phone, "$username@x.io", searchable, publicKey); ok()
    }
    override suspend fun setPublicKey(publicKey: String) = net {
        s.profiles[me]?.let { s.profiles[me] = RemoteProfile(me, it.username, it.name, it.phone, it.email, it.searchable, publicKey) }; ok()
    }
    override suspend fun search(query: String) = net {
        HttpResult.Ok(s.profiles.values.filter { it.userId != me && it.searchable && query in listOf(it.username, it.email, it.phone) }.map { s.summary(it.userId) })
    }
    override suspend fun sendRequest(userId: String) = net {
        when {
            (me to userId) in s.friendships -> HttpResult.Ok("friends")
            (userId to me) in s.requests -> { s.befriend(me, userId); HttpResult.Ok("accepted") }
            else -> { s.requests += me to userId; HttpResult.Ok("sent") }
        }
    }
    override suspend fun cancelRequest(userId: String) = net { s.requests -= me to userId; ok() }
    override suspend fun declineRequest(userId: String) = net { s.requests -= userId to me; ok() }
    override suspend fun acceptRequest(userId: String) = net {
        if ((userId to me) !in s.requests) return@net httpError(400, "no_request")
        if (s.friendships.count { it.first == me } >= 25 || s.friendships.count { it.first == userId } >= 25) return@net httpError(400, """{"message":"friend_limit"}""")
        s.befriend(me, userId); ok()
    }
    override suspend fun removeFriend(userId: String) = net {
        s.friendships.remove(me to userId); s.friendships.remove(userId to me); ok()
    }
    override suspend fun friends() = net { HttpResult.Ok(s.friendships.filter { it.first == me }.map { s.summary(it.second) }) }
    override suspend fun requests() = net {
        HttpResult.Ok(
            s.requests.filter { it.second == me }.map { RemoteRequest(s.summary(it.first), true) } +
                s.requests.filter { it.first == me }.map { RemoteRequest(s.summary(it.second), false) },
        )
    }
    override suspend fun groups() = net {
        HttpResult.Ok(s.groups.filter { me in it.value.members }.map { (id, g) -> RemoteGroup(id, g.name, g.adminId, g.members.map { s.summary(it) }) })
    }
    override suspend fun createGroup(name: String, memberIds: List<String>) = net {
        val id = java.util.UUID.randomUUID().toString()
        s.groups[id] = FakeServer.Grp(name, me, (listOf(me) + memberIds).toMutableList()); HttpResult.Ok(id)
    }
    override suspend fun addMembers(groupId: String, memberIds: List<String>) = net { s.groups.getValue(groupId).members += memberIds; ok() }
    override suspend fun removeMember(groupId: String, userId: String) = net { s.groups.getValue(groupId).members -= userId; ok() }
    override suspend fun leaveGroup(groupId: String) = net { s.groups.getValue(groupId).members -= me; ok() }
    override suspend fun renameGroup(groupId: String, name: String) = net { s.groups.getValue(groupId).name = name; ok() }
    override suspend fun deleteGroup(groupId: String) = net { s.groups.remove(groupId); ok() }
    override suspend fun createMoment(id: String, selfie: ByteArray, rear: ByteArray, wraps: Map<String, String>, groupId: String?) = net {
        if (s.failUpload) return@net httpError(500, "upload")
        s.moments[id] = FakeServer.Row(id, me, s.nowMs, groupId)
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
                    it.seenMs?.let { ms -> Instant.ofEpochMilli(ms).toString() }, it.wrapped, m.groupId,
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
    override suspend fun replaceAll(friends: List<Friend>): Boolean {
        val (fs, cs) = st.value
        val close = fs.filter { it.close }.map { it.id }.toSet()
        st.value = friends.map { if (it.id in close) it.copy(close = true) else it } to cs.filter { id -> friends.any { it.id == id } }.toSet()
        return true
    }
}

class FakeAccount(private val uid: String) : AccountAuth {
    var session: Session? = Session("A", "R", uid, Long.MAX_VALUE / 2)
    var result: HttpResult<Unit> = HttpResult.Ok(Unit)
    val calls = mutableListOf<String>()
    override var onSessionLost: () -> Unit = {}
    private fun done(name: String): HttpResult<Unit> {
        calls += name
        if (result is HttpResult.Ok) session = Session("A", "R", uid, Long.MAX_VALUE / 2)
        return result
    }
    override suspend fun current() = session
    override suspend fun signUpEmail(email: String, password: String): HttpResult<Boolean> { calls += "signUp $email"; return result.map { true } }
    override suspend fun verifyEmailCode(email: String, code: String) = done("verify $email $code")
    override suspend fun signInEmail(email: String, password: String) = done("signIn $email")
    override suspend fun requestPasswordReset(email: String): HttpResult<Unit> { calls += "recover $email"; return result }
    override suspend fun resetPassword(email: String, code: String, newPassword: String) = done("reset $email $code")
    override suspend fun signInGoogle(idToken: String, nonce: String?) = done("google")
    override suspend fun signOut(): Boolean { calls += "signOut"; session = null; return true }
}
