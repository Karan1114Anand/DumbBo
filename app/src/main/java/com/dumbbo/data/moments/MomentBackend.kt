package com.dumbbo.data.moments

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/** Another user as the server lets us see them. */
class UserSummary(val userId: String, val username: String, val name: String, val publicKey: String)

/** Our own profile. */
class RemoteProfile(
    val userId: String,
    val username: String,
    val name: String,
    val phone: String?,
    val email: String,
    val searchable: Boolean,
    val publicKey: String,
)

/** A pending friend request with [user]; [incoming] = they asked us. */
class RemoteRequest(val user: UserSummary, val incoming: Boolean) {
    val userId: String get() = user.userId
}

class RemoteGroup(val id: String, val name: String, val adminId: String, val members: List<UserSummary>)

class RemoteMoment(
    val id: String,
    val senderId: String,
    /** Server `created_at` as returned (ISO-8601). */
    val createdAtServer: String,
    val seenAt: String?,
    val wrappedKey: String,
    val groupId: String? = null,
)

enum class MomentPart(val file: String) { SELFIE("selfie.bin"), REAR("rear.bin") }

interface MomentBackend {
    /** The signed-in user id; SessionLost when signed out. */
    suspend fun myUserId(): HttpResult<String>

    /** Explicit identity reset: forget the session. */
    suspend fun resetSession(): Boolean

    /** Null until [saveProfile] has been called once. */
    suspend fun profile(): HttpResult<RemoteProfile?>
    suspend fun usernameAvailable(username: String): HttpResult<Boolean>
    suspend fun saveProfile(username: String, name: String, phone: String?, searchable: Boolean, publicKey: String): HttpResult<Unit>
    suspend fun setPublicKey(publicKey: String): HttpResult<Unit>

    /** Exact username, email or phone only. */
    suspend fun search(query: String): HttpResult<List<UserSummary>>

    /** "sent", "accepted" (they had already asked us) or "friends". */
    suspend fun sendRequest(userId: String): HttpResult<String>
    suspend fun cancelRequest(userId: String): HttpResult<Unit>
    suspend fun acceptRequest(userId: String): HttpResult<Unit>
    suspend fun declineRequest(userId: String): HttpResult<Unit>
    suspend fun removeFriend(userId: String): HttpResult<Unit>
    suspend fun friends(): HttpResult<List<UserSummary>>
    suspend fun requests(): HttpResult<List<RemoteRequest>>

    suspend fun groups(): HttpResult<List<RemoteGroup>>
    suspend fun createGroup(name: String, memberIds: List<String>): HttpResult<String>
    suspend fun addMembers(groupId: String, memberIds: List<String>): HttpResult<Unit>
    suspend fun removeMember(groupId: String, userId: String): HttpResult<Unit>
    suspend fun leaveGroup(groupId: String): HttpResult<Unit>
    suspend fun renameGroup(groupId: String, name: String): HttpResult<Unit>
    suspend fun deleteGroup(groupId: String): HttpResult<Unit>

    suspend fun createMoment(
        id: String, selfie: ByteArray, rear: ByteArray, wraps: Map<String, String>, groupId: String? = null,
    ): HttpResult<Unit>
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

    private suspend fun rpc(name: String, args: JSONObject = JSONObject()) =
        send("POST", "$rest/rpc/$name", json, args.toString().toByteArray())

    private fun summary(o: JSONObject) = UserSummary(
        o.getString("user_id"), o.getString("username"), o.getString("name"), o.getString("public_key"),
    )

    private fun <T> list(text: String, f: (JSONObject) -> T): List<T> =
        JSONArray(text).let { a -> (0 until a.length()).map { f(a.getJSONObject(it)) } }

    /** A function returning a bare JSON string arrives quoted. */
    private fun scalar(text: String): String = text.trim().removeSurrounding("\"")

    override suspend fun profile(): HttpResult<RemoteProfile?> = parse(rpc("my_profile")) { t ->
        list(t) { o ->
            if (o.isNull("username")) null else RemoteProfile(
                o.getString("user_id"), o.getString("username"), o.getString("name"),
                if (o.isNull("phone")) null else o.getString("phone"),
                if (o.isNull("email")) "" else o.getString("email"),
                o.getBoolean("searchable"), o.getString("public_key"),
            )
        }.firstOrNull()
    }

    override suspend fun usernameAvailable(username: String): HttpResult<Boolean> =
        parse(rpc("username_available", JSONObject().put("p_username", username))) { it.trim() == "true" }

    override suspend fun saveProfile(
        username: String, name: String, phone: String?, searchable: Boolean, publicKey: String,
    ): HttpResult<Unit> = rpc(
        "save_profile",
        JSONObject().put("p_username", username).put("p_name", name).put("p_phone", phone ?: JSONObject.NULL)
            .put("p_searchable", searchable).put("p_public_key", publicKey),
    ).map { }

    override suspend fun setPublicKey(publicKey: String): HttpResult<Unit> =
        rpc("set_public_key", JSONObject().put("p_public_key", publicKey)).map { }

    override suspend fun search(query: String): HttpResult<List<UserSummary>> =
        parse(rpc("search_user", JSONObject().put("p_query", query))) { list(it, ::summary) }

    private suspend fun userRpc(name: String, userId: String): HttpResult<HttpResponse> {
        val u = uuid(userId) ?: return bad
        return rpc(name, JSONObject().put("p_user", u))
    }

    override suspend fun sendRequest(userId: String): HttpResult<String> = parse(userRpc("send_request", userId), ::scalar)
    override suspend fun cancelRequest(userId: String) = userRpc("cancel_request", userId).map { }
    override suspend fun acceptRequest(userId: String) = userRpc("accept_request", userId).map { }
    override suspend fun declineRequest(userId: String) = userRpc("decline_request", userId).map { }
    override suspend fun removeFriend(userId: String) = userRpc("remove_friend", userId).map { }

    override suspend fun friends(): HttpResult<List<UserSummary>> = parse(rpc("my_friends")) { list(it, ::summary) }

    override suspend fun requests(): HttpResult<List<RemoteRequest>> =
        parse(rpc("my_requests")) { t -> list(t) { RemoteRequest(summary(it), it.getBoolean("incoming")) } }

    override suspend fun groups(): HttpResult<List<RemoteGroup>> = parse(rpc("my_groups")) { t ->
        list(t) { g ->
            RemoteGroup(g.getString("id"), g.getString("name"), g.getString("admin_id"), list(g.getJSONArray("members").toString(), ::summary))
        }
    }

    private fun uuids(ids: List<String>): JSONArray? =
        ids.map { uuid(it) ?: return null }.fold(JSONArray()) { a, id -> a.put(id) }

    override suspend fun createGroup(name: String, memberIds: List<String>): HttpResult<String> {
        val ids = uuids(memberIds) ?: return bad
        return parse(rpc("create_group", JSONObject().put("p_name", name).put("p_members", ids)), ::scalar)
    }

    override suspend fun addMembers(groupId: String, memberIds: List<String>): HttpResult<Unit> {
        val g = uuid(groupId) ?: return bad
        val ids = uuids(memberIds) ?: return bad
        return rpc("add_group_members", JSONObject().put("p_group", g).put("p_members", ids)).map { }
    }

    private suspend fun groupRpc(name: String, groupId: String, args: JSONObject = JSONObject()): HttpResult<Unit> {
        val g = uuid(groupId) ?: return bad
        return rpc(name, args.put("p_group", g)).map { }
    }

    override suspend fun removeMember(groupId: String, userId: String): HttpResult<Unit> {
        val u = uuid(userId) ?: return bad
        return groupRpc("remove_group_member", groupId, JSONObject().put("p_user", u))
    }

    override suspend fun leaveGroup(groupId: String) = groupRpc("leave_group", groupId)
    override suspend fun renameGroup(groupId: String, name: String) =
        groupRpc("rename_group", groupId, JSONObject().put("p_name", name))
    override suspend fun deleteGroup(groupId: String) = groupRpc("delete_group", groupId)

    override suspend fun createMoment(
        id: String, selfie: ByteArray, rear: ByteArray, wraps: Map<String, String>, groupId: String?,
    ): HttpResult<Unit> {
        val gid = groupId?.let { uuid(it) ?: return bad }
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
            JSONObject().put("id", mid).apply { if (gid != null) put("group_id", gid) }.toString().toByteArray(),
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
            send("GET", "$rest/moment_recipients?recipient=eq.$myId&select=moment_id,seen_at,wrapped_key,moments(sender,created_at,group_id)"),
        ) { t ->
            val a = JSONArray(t)
            (0 until a.length()).map {
                val o = a.getJSONObject(it)
                val m = o.getJSONObject("moments")
                RemoteMoment(
                    o.getString("moment_id"), m.getString("sender"), m.getString("created_at"),
                    if (o.isNull("seen_at")) null else o.getString("seen_at"), o.getString("wrapped_key"),
                    if (m.isNull("group_id")) null else m.getString("group_id"),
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
