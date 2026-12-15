package com.dumbbo.data.moments

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

class IncomingRequest(val userId: String, val nickname: String, val publicKey: String)
class RemoteProfile(val userId: String, val nickname: String, val publicKey: String)
class RemoteMoment(
    val id: String,
    val senderId: String,
    /** Server `created_at` as returned (ISO-8601). */
    val createdAtServer: String,
    val seenAt: String?,
    val wrappedKey: String,
)

enum class MomentPart(val file: String) { SELFIE("selfie.bin"), REAR("rear.bin") }

interface MomentBackend {
    /** The signed-in (anonymous) user id; signs up on first use. */
    suspend fun myUserId(): HttpResult<String>

    /** Explicit identity reset: forget the session; the next call signs up a new anonymous user. */
    suspend fun resetSession(): Boolean
    suspend fun upsertProfile(publicKey: String, nickname: String): HttpResult<Unit>
    suspend fun sendFriendRequest(friendId: String): HttpResult<Unit>
    suspend fun incomingRequests(): HttpResult<List<IncomingRequest>>
    suspend fun acceptRequest(friendId: String): HttpResult<Unit>
    suspend fun removeFriend(friendId: String): HttpResult<Unit>
    suspend fun friendProfile(userId: String): HttpResult<RemoteProfile?>
    suspend fun createMoment(id: String, selfie: ByteArray, rear: ByteArray, wraps: Map<String, String>): HttpResult<Unit>
    suspend fun inbox(): HttpResult<List<RemoteMoment>>
    suspend fun download(senderId: String, momentId: String, which: MomentPart): HttpResult<ByteArray>
    suspend fun markSeen(id: String): HttpResult<Unit>

    /** [onlyFor] null = unsend for everyone (moment row + objects); else delete just those recipient rows. */
    suspend fun unsend(id: String, onlyFor: Set<String>?): HttpResult<Unit>
    suspend fun deleteObjects(senderId: String, momentId: String): HttpResult<Unit>

    /** User ids holding a recipient row of one of our Moments (includes our own row). Sender-only by RLS. */
    suspend fun recipients(momentId: String): HttpResult<Set<String>>
}

private val UUID_RE = Regex("^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$")

class SupabaseMomentBackend(
    private val config: SupabaseConfig,
    private val auth: SupabaseAuth,
    private val transport: HttpTransport? = null,
) : MomentBackend {
    // transport is accepted for symmetry with the plan; all traffic goes through [auth], which owns it.
    private val rest get() = "${config.url}/rest/v1"
    private val storage get() = "${config.url}/storage/v1/object"
    private val json = mapOf("Content-Type" to "application/json")

    private fun uuid(s: String): String? = if (UUID_RE.matches(s)) s.lowercase() else null
    private val bad = httpError(400, "invalid id")

    private suspend fun send(
        method: String, url: String, headers: Map<String, String> = emptyMap(), body: ByteArray? = null,
    ) = auth.execute(HttpRequest(method, url, headers, body))

    override suspend fun myUserId(): HttpResult<String> = me()

    override suspend fun resetSession(): Boolean = auth.reset()

    private suspend fun me(): HttpResult<String> = when (val r = auth.sessionResult()) {
        is HttpResult.Ok -> uuid(r.value.userId)?.let { HttpResult.Ok(it) } ?: httpError(400, "invalid user id")
        is HttpResult.HttpError -> r
        HttpResult.NetworkError -> HttpResult.NetworkError
        HttpResult.NotConfigured -> HttpResult.NotConfigured
        HttpResult.SessionLost -> HttpResult.SessionLost
    }

    private fun <T> parse(r: HttpResult<HttpResponse>, f: (String) -> T): HttpResult<T> = when (r) {
        is HttpResult.Ok -> try {
            HttpResult.Ok(f(r.value.text))
        } catch (_: JSONException) {
            httpError(r.value.code, "unparseable response")
        }
        is HttpResult.HttpError -> r
        HttpResult.NetworkError -> HttpResult.NetworkError
        HttpResult.NotConfigured -> HttpResult.NotConfigured
        HttpResult.SessionLost -> HttpResult.SessionLost
    }

    override suspend fun upsertProfile(publicKey: String, nickname: String): HttpResult<Unit> =
        send(
            "POST", "$rest/profiles?on_conflict=user_id",
            json + ("Prefer" to "resolution=merge-duplicates,return=minimal"),
            JSONObject().put("public_key", publicKey).put("nickname", nickname).toString().toByteArray(),
        ).map { }

    override suspend fun sendFriendRequest(friendId: String): HttpResult<Unit> {
        val f = uuid(friendId) ?: return bad
        return send(
            "POST", "$rest/friendships", json + ("Prefer" to "return=minimal"),
            JSONObject().put("friend_id", f).toString().toByteArray(),
        ).map { }
    }

    override suspend fun acceptRequest(friendId: String): HttpResult<Unit> = sendFriendRequest(friendId)

    override suspend fun incomingRequests(): HttpResult<List<IncomingRequest>> {
        val myId = when (val m = me()) {
            is HttpResult.Ok -> m.value
            is HttpResult.HttpError -> return m
            HttpResult.NetworkError -> return HttpResult.NetworkError
            HttpResult.NotConfigured -> return HttpResult.NotConfigured
            HttpResult.SessionLost -> return HttpResult.SessionLost
        }
        val inc = parse(send("GET", "$rest/friendships?friend_id=eq.$myId&select=user_id")) { t ->
            JSONArray(t).let { a -> (0 until a.length()).map { a.getJSONObject(it).getString("user_id") } }
        }
        val incoming = when (inc) {
            is HttpResult.Ok -> inc.value
            is HttpResult.HttpError -> return inc
            HttpResult.NetworkError -> return HttpResult.NetworkError
            HttpResult.NotConfigured -> return HttpResult.NotConfigured
            HttpResult.SessionLost -> return HttpResult.SessionLost
        }
        if (incoming.isEmpty()) return HttpResult.Ok(emptyList())
        val out = parse(send("GET", "$rest/friendships?user_id=eq.$myId&select=friend_id")) { t ->
            JSONArray(t).let { a -> (0 until a.length()).map { a.getJSONObject(it).getString("friend_id") }.toSet() }
        }
        val outgoing = when (out) {
            is HttpResult.Ok -> out.value
            is HttpResult.HttpError -> return out
            HttpResult.NetworkError -> return HttpResult.NetworkError
            HttpResult.NotConfigured -> return HttpResult.NotConfigured
            HttpResult.SessionLost -> return HttpResult.SessionLost
        }
        val pending = incoming.mapNotNull { uuid(it) }.filter { it !in outgoing }.distinct()
        if (pending.isEmpty()) return HttpResult.Ok(emptyList())
        return parse(
            send("GET", "$rest/profiles?user_id=in.(${pending.joinToString(",")})&select=user_id,nickname,public_key"),
        ) { t ->
            JSONArray(t).let { a ->
                (0 until a.length()).map {
                    val o = a.getJSONObject(it)
                    IncomingRequest(o.getString("user_id"), o.getString("nickname"), o.getString("public_key"))
                }
            }
        }
    }

    override suspend fun removeFriend(friendId: String): HttpResult<Unit> {
        val f = uuid(friendId) ?: return bad
        val myId = when (val m = me()) {
            is HttpResult.Ok -> m.value
            is HttpResult.HttpError -> return m
            HttpResult.NetworkError -> return HttpResult.NetworkError
            HttpResult.NotConfigured -> return HttpResult.NotConfigured
            HttpResult.SessionLost -> return HttpResult.SessionLost
        }
        val mine = send("DELETE", "$rest/friendships?user_id=eq.$myId&friend_id=eq.$f")
        val theirs = send("DELETE", "$rest/friendships?user_id=eq.$f&friend_id=eq.$myId")
        return if (mine !is HttpResult.Ok) mine.map { } else theirs.map { }
    }

    override suspend fun friendProfile(userId: String): HttpResult<RemoteProfile?> {
        val u = uuid(userId) ?: return bad
        return parse(send("GET", "$rest/profiles?user_id=eq.$u&select=user_id,nickname,public_key")) { t ->
            val a = JSONArray(t)
            if (a.length() == 0) null else a.getJSONObject(0).let {
                RemoteProfile(it.getString("user_id"), it.getString("nickname"), it.getString("public_key"))
            }
        }
    }

    override suspend fun createMoment(
        id: String, selfie: ByteArray, rear: ByteArray, wraps: Map<String, String>,
    ): HttpResult<Unit> {
        val mid = uuid(id) ?: return bad
        val recipients = wraps.map { (r, w) -> (uuid(r) ?: return bad) to w }
        val myId = when (val m = me()) {
            is HttpResult.Ok -> m.value
            is HttpResult.HttpError -> return m
            HttpResult.NetworkError -> return HttpResult.NetworkError
            HttpResult.NotConfigured -> return HttpResult.NotConfigured
            HttpResult.SessionLost -> return HttpResult.SessionLost
        }
        // Retries are idempotent: an existing row (409) or object (409) from an earlier attempt is accepted.
        val row = send(
            "POST", "$rest/moments", json + ("Prefer" to "return=minimal"),
            JSONObject().put("id", mid).toString().toByteArray(),
        )
        if (row !is HttpResult.Ok && !(row is HttpResult.HttpError && row.code == 409)) return row.map { }
        val attempted = mutableListOf<MomentPart>()
        val failure = upload(myId, mid, MomentPart.SELFIE, selfie, attempted)
            ?: upload(myId, mid, MomentPart.REAR, rear, attempted)
            ?: insertRecipients(mid, recipients)
        if (failure != null) {
            rollback(myId, mid, attempted)
            return failure
        }
        return HttpResult.Ok(Unit)
    }

    /** Null on success (or already uploaded). */
    private suspend fun upload(
        myId: String, mid: String, part: MomentPart, bytes: ByteArray, attempted: MutableList<MomentPart>,
    ): HttpResult<Unit>? {
        attempted += part
        val r = send(
            "POST", "$storage/moments/$myId/$mid/${part.file}",
            mapOf("Content-Type" to "application/octet-stream", "x-upsert" to "false"), bytes,
        )
        return if (r is HttpResult.Ok || (r is HttpResult.HttpError && r.code == 409)) null else r.map { }
    }

    private suspend fun insertRecipients(mid: String, recipients: List<Pair<String, String>>): HttpResult<Unit>? {
        val arr = JSONArray()
        recipients.forEach { (r, w) -> arr.put(JSONObject().put("moment_id", mid).put("recipient", r).put("wrapped_key", w)) }
        val r = send(
            "POST", "$rest/moment_recipients?on_conflict=moment_id,recipient",
            json + ("Prefer" to "resolution=ignore-duplicates,return=minimal"), arr.toString().toByteArray(),
        )
        return if (r is HttpResult.Ok) null else r.map { }
    }

    /** Best effort: the row delete cascades recipient rows. */
    private suspend fun rollback(myId: String, mid: String, attempted: List<MomentPart>) {
        send("DELETE", "$rest/moments?id=eq.$mid")
        attempted.forEach { send("DELETE", "$storage/moments/$myId/$mid/${it.file}") }
    }

    override suspend fun inbox(): HttpResult<List<RemoteMoment>> {
        val myId = when (val m = me()) {
            is HttpResult.Ok -> m.value
            is HttpResult.HttpError -> return m
            HttpResult.NetworkError -> return HttpResult.NetworkError
            HttpResult.NotConfigured -> return HttpResult.NotConfigured
            HttpResult.SessionLost -> return HttpResult.SessionLost
        }
        return parse(
            send("GET", "$rest/moment_recipients?recipient=eq.$myId&select=moment_id,seen_at,wrapped_key,moments(sender,created_at)"),
        ) { t ->
            val a = JSONArray(t)
            (0 until a.length()).map {
                val o = a.getJSONObject(it)
                val m = o.getJSONObject("moments")
                RemoteMoment(
                    o.getString("moment_id"), m.getString("sender"), m.getString("created_at"),
                    if (o.isNull("seen_at")) null else o.getString("seen_at"), o.getString("wrapped_key"),
                )
            }
        }
    }

    override suspend fun download(senderId: String, momentId: String, which: MomentPart): HttpResult<ByteArray> {
        val s = uuid(senderId) ?: return bad
        val m = uuid(momentId) ?: return bad
        return send("GET", "$storage/authenticated/moments/$s/$m/${which.file}").map { it.body }
    }

    override suspend fun markSeen(id: String): HttpResult<Unit> {
        val m = uuid(id) ?: return bad
        return send(
            "POST", "$rest/rpc/mark_seen", json, JSONObject().put("p_moment", m).toString().toByteArray(),
        ).map { }
    }

    override suspend fun unsend(id: String, onlyFor: Set<String>?): HttpResult<Unit> {
        val m = uuid(id) ?: return bad
        if (onlyFor != null) {
            val rs = onlyFor.map { uuid(it) ?: return bad }
            if (rs.isEmpty()) return HttpResult.Ok(Unit)
            return send("DELETE", "$rest/moment_recipients?moment_id=eq.$m&recipient=in.(${rs.joinToString(",")})").map { }
        }
        val myId = when (val s = me()) {
            is HttpResult.Ok -> s.value
            is HttpResult.HttpError -> return s
            HttpResult.NetworkError -> return HttpResult.NetworkError
            HttpResult.NotConfigured -> return HttpResult.NotConfigured
            HttpResult.SessionLost -> return HttpResult.SessionLost
        }
        // Row first: it stops any further download; an objects failure is reported so the caller can retry.
        val row = send("DELETE", "$rest/moments?id=eq.$m")
        if (row !is HttpResult.Ok) return row.map { }
        return deleteObjects(myId, m)
    }

    override suspend fun recipients(momentId: String): HttpResult<Set<String>> {
        val m = uuid(momentId) ?: return bad
        return parse(send("GET", "$rest/moment_recipients?moment_id=eq.$m&select=recipient")) { t ->
            JSONArray(t).let { a -> (0 until a.length()).map { a.getJSONObject(it).getString("recipient") }.toSet() }
        }
    }

    override suspend fun deleteObjects(senderId: String, momentId: String): HttpResult<Unit> {
        val s = uuid(senderId) ?: return bad
        val m = uuid(momentId) ?: return bad
        var failure: HttpResult<Unit>? = null
        for (p in MomentPart.entries) {
            val r = send("DELETE", "$storage/moments/$s/$m/${p.file}") // body-free; 404 = already gone
            if (r !is HttpResult.Ok && !(r is HttpResult.HttpError && r.code == 404) && failure == null) failure = r.map { }
        }
        return failure ?: HttpResult.Ok(Unit)
    }
}
