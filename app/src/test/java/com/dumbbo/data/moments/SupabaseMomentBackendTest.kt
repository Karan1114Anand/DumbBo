package com.dumbbo.data.moments

import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class SupabaseMomentBackendTest {
    private val t = FakeTransport()
    private val cfg = SupabaseConfig(URL, "KEY")
    private val auth = SupabaseAuth(cfg, t, MemSessionStore(Session("A", "R", ME, Long.MAX_VALUE / 2))) { 0L }
    private val b = SupabaseMomentBackend(cfg, auth, t)

    private fun <T> HttpResult<T>.ok(): T = (this as HttpResult.Ok).value
    private fun last() = t.requests.last()
    private fun body(r: HttpRequest = last()) = String(r.body!!)

    private fun rpc(name: String) = "$URL/rest/v1/rpc/$name"
    private val userRow = """{"user_id":"$FRIEND","username":"fy","name":"Fy","public_key":"PK"}"""

    @Test fun ownProfile() = runBlocking {
        t.handler = { resp(200, """[{"user_id":"$ME","username":"me","name":"Me","phone":null,"email":"m@x.io","searchable":false,"public_key":"PK"}]""") }
        val p = b.profile().ok()!!
        assertEquals(rpc("my_profile"), last().url)
        assertEquals("me", p.username); assertNull(p.phone); assertEquals("m@x.io", p.email); assertFalse(p.searchable); assertEquals("PK", p.publicKey)
        t.handler = { resp(200, "[]") }
        assertNull(b.profile().ok())
    }

    @Test fun profileRpcs() = runBlocking {
        t.handler = { resp(200, "true") }
        assertTrue(b.usernameAvailable("abc").ok())
        assertEquals(rpc("username_available"), last().url); assertEquals("abc", JSONObject(body()).getString("p_username"))
        b.saveProfile("abc", "Name", null, true, "PK").ok()
        val j = JSONObject(body())
        assertEquals(rpc("save_profile"), last().url)
        assertEquals("abc", j.getString("p_username")); assertEquals("Name", j.getString("p_name"))
        assertTrue(j.isNull("p_phone")); assertTrue(j.getBoolean("p_searchable")); assertEquals("PK", j.getString("p_public_key"))
        b.setPublicKey("PK2").ok()
        assertEquals(rpc("set_public_key"), last().url)
    }

    @Test fun searchAndLists() = runBlocking {
        t.handler = { resp(200, "[$userRow]") }
        assertEquals("fy", b.search("fy@x.io").ok().single().username)
        assertEquals(rpc("search_user"), last().url); assertEquals("fy@x.io", JSONObject(body()).getString("p_query"))
        assertEquals(FRIEND, b.friends().ok().single().userId)
        assertEquals(rpc("my_friends"), last().url)
        t.handler = { resp(200, """[{"user_id":"$FRIEND","username":"fy","name":"Fy","public_key":"PK","incoming":true}]""") }
        assertTrue(b.requests().ok().single().incoming)
        assertEquals(rpc("my_requests"), last().url)
    }

    @Test fun friendRpcs() = runBlocking {
        t.handler = { resp(200, "\"accepted\"") }
        assertEquals("accepted", b.sendRequest(FRIEND).ok())
        assertEquals(rpc("send_request"), last().url); assertEquals(FRIEND, JSONObject(body()).getString("p_user"))
        t.handler = { resp(204) }
        for ((name, call) in listOf<Pair<String, suspend () -> HttpResult<Unit>>>(
            "cancel_request" to { b.cancelRequest(FRIEND) }, "accept_request" to { b.acceptRequest(FRIEND) },
            "decline_request" to { b.declineRequest(FRIEND) }, "remove_friend" to { b.removeFriend(FRIEND) },
        )) {
            call().ok()
            assertEquals(rpc(name), last().url); assertEquals(FRIEND, JSONObject(body()).getString("p_user"))
        }
    }

    @Test fun groupRpcs() = runBlocking {
        t.handler = { resp(200, """[{"id":"$MOMENT","name":"Trip","admin_id":"$ME","members":[$userRow]}]""") }
        val g = b.groups().ok().single()
        assertEquals("Trip", g.name); assertEquals(ME, g.adminId); assertEquals(FRIEND, g.members.single().userId)
        t.handler = { resp(200, "\"$MOMENT\"") }
        assertEquals(MOMENT, b.createGroup("Trip", listOf(FRIEND)).ok())
        assertEquals(rpc("create_group"), last().url)
        assertEquals(FRIEND, JSONObject(body()).getJSONArray("p_members").getString(0))
        t.handler = { resp(204) }
        b.addMembers(MOMENT, listOf(FRIEND)).ok(); assertEquals(rpc("add_group_members"), last().url)
        b.removeMember(MOMENT, FRIEND).ok(); assertEquals(rpc("remove_group_member"), last().url)
        b.leaveGroup(MOMENT).ok(); assertEquals(rpc("leave_group"), last().url)
        b.renameGroup(MOMENT, "N").ok(); assertEquals("N", JSONObject(body()).getString("p_name"))
        b.deleteGroup(MOMENT).ok(); assertEquals(MOMENT, JSONObject(body()).getString("p_group"))
    }

    @Test fun groupMomentCarriesGroupId() = runBlocking {
        t.handler = { resp(201) }
        b.createMoment(MOMENT, byteArrayOf(1), byteArrayOf(2), mapOf(FRIEND to "w"), FRIEND).ok()
        assertEquals(FRIEND, JSONObject(body(t.requests.first())).getString("group_id"))
    }

    @Test fun createMomentHappyPathOrder() = runBlocking {
        t.handler = { resp(201) }
        b.createMoment(MOMENT, byteArrayOf(1), byteArrayOf(2), mapOf(ME to "w1", FRIEND to "w2")).ok()
        assertEquals(
            listOf(
                "$URL/rest/v1/moments",
                "$URL/storage/v1/object/moments/$ME/$MOMENT/selfie.bin",
                "$URL/storage/v1/object/moments/$ME/$MOMENT/rear.bin",
                "$URL/rest/v1/moment_recipients?on_conflict=moment_id,recipient",
            ),
            t.requests.map { it.url },
        )
        assertEquals("application/octet-stream", t.requests[1].headers["Content-Type"])
        assertEquals("false", t.requests[1].headers["x-upsert"])
        assertArrayEquals(byteArrayOf(2), t.requests[2].body)
        val arr = JSONArray(body())
        assertEquals(2, arr.length())
        assertEquals(MOMENT, arr.getJSONObject(0).getString("moment_id"))
        assertEquals("w1", arr.getJSONObject(0).getString("wrapped_key"))
    }

    @Test fun createMomentRollsBackOnUploadFailure() = runBlocking {
        t.handler = { r -> if (r.url.endsWith("rear.bin") && r.method == "POST") resp(500, "boom") else resp(200) }
        val r = b.createMoment(MOMENT, byteArrayOf(1), byteArrayOf(2), mapOf(FRIEND to "w"))
        assertEquals(500, (r as HttpResult.HttpError).code)
        val dels = t.requests.filter { it.method == "DELETE" }.map { it.url }
        assertTrue(dels.contains("$URL/rest/v1/moments?id=eq.$MOMENT"))
        val dels2 = t.requests.filter { it.method == "DELETE" }
        assertTrue(dels2.any { it.url == "$URL/storage/v1/object/moments/$ME/$MOMENT/selfie.bin" && it.body == null })
        assertFalse(t.requests.any { it.url.contains("moment_recipients") })
    }

    @Test fun failedRearUploadDeletesOnlyAttemptedBlobs() = runBlocking {
        t.handler = { r -> if (r.url.endsWith("rear.bin") && r.method == "POST") resp(500, "boom") else resp(200) }
        b.createMoment(MOMENT, byteArrayOf(1), byteArrayOf(2), mapOf(FRIEND to "w"))
        val dels = t.requests.filter { it.method == "DELETE" }.map { it.url }
        assertTrue(dels.contains("$URL/storage/v1/object/moments/$ME/$MOMENT/selfie.bin"))
        assertTrue(dels.contains("$URL/storage/v1/object/moments/$ME/$MOMENT/rear.bin"))
        t.requests.clear()
        t.handler = { r -> if (r.url.endsWith("selfie.bin") && r.method == "POST") resp(500, "boom") else resp(200) }
        b.createMoment(MOMENT, byteArrayOf(1), byteArrayOf(2), mapOf(FRIEND to "w"))
        val dels2 = t.requests.filter { it.method == "DELETE" }.map { it.url }
        assertFalse(dels2.any { it.endsWith("rear.bin") }) // rear was never attempted
    }

    @Test fun serverSuppliedUserIdMustBeUuid() = runBlocking {
        val cfg2 = SupabaseConfig(URL, "KEY")
        val a2 = SupabaseAuth(cfg2, t, MemSessionStore(Session("A", "R", "../evil", Long.MAX_VALUE / 2))) { 0L }
        val b2 = SupabaseMomentBackend(cfg2, a2, t)
        assertEquals(400, (b2.myUserId() as HttpResult.HttpError).code)
        assertEquals(400, (b2.inbox() as HttpResult.HttpError).code)
        assertTrue(t.requests.isEmpty())
    }

    @Test fun createMomentRollsBackOnRecipientFailure() = runBlocking {
        t.handler = { r -> if (r.url.contains("moment_recipients")) resp(403, "rls") else resp(200) }
        val r = b.createMoment(MOMENT, byteArrayOf(1), byteArrayOf(2), mapOf(FRIEND to "w"))
        assertEquals(403, (r as HttpResult.HttpError).code)
        assertTrue(t.requests.any { it.method == "DELETE" && it.url.endsWith("moments?id=eq.$MOMENT") })
    }

    @Test fun createMomentRowFailureHasNoRollback() = runBlocking {
        t.handler = { resp(429, "slow") }
        assertEquals(429, (b.createMoment(MOMENT, byteArrayOf(), byteArrayOf(), mapOf()) as HttpResult.HttpError).code)
        assertEquals(1, t.requests.size)
    }

    @Test fun createMomentRetryIsIdempotentOn409() = runBlocking {
        t.handler = { r -> if (r.method == "POST" && !r.url.contains("recipients")) resp(409) else resp(201) }
        b.createMoment(MOMENT, byteArrayOf(1), byteArrayOf(2), mapOf(FRIEND to "w")).ok()
        assertEquals(4, t.requests.size)
        assertTrue(t.requests.last().headers["Prefer"]!!.contains("ignore-duplicates"))
    }

    @Test fun inboxParsesEmbeddedMoment() = runBlocking {
        t.handler = {
            resp(200, """[{"moment_id":"$MOMENT","seen_at":null,"wrapped_key":"W","moments":{"sender":"$FRIEND","created_at":"2026-12-15T10:00:00+00:00"}},
                {"moment_id":"$FRIEND","seen_at":"2026-12-15T11:00:00+00:00","wrapped_key":"V","moments":{"sender":"$ME","created_at":"c"}}]""")
        }
        val l = b.inbox().ok()
        assertTrue(last().url.startsWith("$URL/rest/v1/moment_recipients?recipient=eq.$ME&select="))
        assertEquals(MOMENT, l[0].id); assertEquals(FRIEND, l[0].senderId)
        assertNull(l[0].seenAt); assertEquals("W", l[0].wrappedKey)
        assertEquals("2026-12-15T10:00:00+00:00", l[0].createdAtServer)
        assertEquals("2026-12-15T11:00:00+00:00", l[1].seenAt)
        assertNull(l[0].groupId)
    }

    @Test fun downloadReturnsBytes() = runBlocking {
        t.handler = { HttpResponse(200, byteArrayOf(9, 8)) }
        assertArrayEquals(byteArrayOf(9, 8), b.download(FRIEND, MOMENT, MomentPart.REAR).ok())
        assertEquals("$URL/storage/v1/object/authenticated/moments/$FRIEND/$MOMENT/rear.bin", last().url)
    }

    @Test fun markSeenCallsRpc() = runBlocking {
        t.handler = { resp(204) }
        b.markSeen(MOMENT).ok()
        assertEquals("$URL/rest/v1/rpc/mark_seen", last().url)
        assertEquals(MOMENT, JSONObject(body()).getString("p_moment"))
    }

    @Test fun unsendAll() = runBlocking {
        t.handler = { resp(204) }
        b.unsend(MOMENT, null).ok()
        assertEquals(
            listOf(
                "$URL/rest/v1/moments?id=eq.$MOMENT",
                "$URL/storage/v1/object/moments/$ME/$MOMENT/selfie.bin",
                "$URL/storage/v1/object/moments/$ME/$MOMENT/rear.bin",
            ),
            t.requests.filter { it.method == "DELETE" }.map { it.url },
        )
        assertTrue(t.requests.filter { it.method == "DELETE" }.all { it.body == null })
    }

    @Test fun unsendSome() = runBlocking {
        t.handler = { resp(204) }
        b.unsend(MOMENT, setOf(FRIEND)).ok()
        assertEquals("$URL/rest/v1/moment_recipients?moment_id=eq.$MOMENT&recipient=in.($FRIEND)", last().url)
        assertEquals(1, t.requests.size)
    }

    @Test fun recipientsListsRows() = runBlocking {
        t.handler = { resp(200, """[{"recipient":"$ME"},{"recipient":"$FRIEND"}]""") }
        assertEquals(setOf(ME, FRIEND), b.recipients(MOMENT).ok())
        assertEquals("$URL/rest/v1/moment_recipients?moment_id=eq.$MOMENT&select=recipient", last().url)
        assertTrue(b.recipients("junk") is HttpResult.HttpError)
    }

    @Test fun deleteObjectsTreats404AsDone() = runBlocking {
        t.handler = { resp(404) }
        b.deleteObjects(ME, MOMENT).ok()
        assertEquals(2, t.requests.size)
    }

    @Test fun deleteObjectsReportsRealFailure() = runBlocking {
        t.handler = { resp(500) }
        assertEquals(500, (b.deleteObjects(ME, MOMENT) as HttpResult.HttpError).code)
    }

    @Test fun errorMapping() = runBlocking {
        for (code in listOf(403, 404, 409, 429, 500, 503)) {
            t.handler = { r -> if (r.url.contains("/auth/")) resp(400) else resp(code, "e") }
            val r = b.markSeen(MOMENT)
            assertEquals(code, (r as HttpResult.HttpError).code)
        }
    }

    @Test fun offlineIsNetworkError() = runBlocking {
        t.offline = true
        assertSame(HttpResult.NetworkError, b.markSeen(MOMENT))
    }

    @Test fun notConfigured() = runBlocking {
        val c = SupabaseConfig("", "")
        val tt = FakeTransport()
        val bb = SupabaseMomentBackend(c, SupabaseAuth(c, tt, MemSessionStore()) { 0L }, tt)
        assertSame(HttpResult.NotConfigured, bb.inbox())
        assertSame(HttpResult.NotConfigured, bb.markSeen(MOMENT))
        assertTrue(tt.requests.isEmpty())
    }

    @Test fun nonUuidIdsRejectedBeforeAnyRequest() = runBlocking {
        val evil = "../../etc/passwd"
        val results = listOf(
            b.sendRequest(evil), b.acceptRequest("$FRIEND?x=1"), b.removeFriend(evil), b.cancelRequest(evil),
            b.declineRequest(evil), b.createGroup("n", listOf(evil)), b.addMembers(evil, listOf(FRIEND)),
            b.removeMember(MOMENT, evil), b.leaveGroup(evil), b.renameGroup(evil, "n"), b.deleteGroup(evil),
            b.createMoment(MOMENT, byteArrayOf(), byteArrayOf(), mapOf(), evil),
            b.createMoment(evil, byteArrayOf(), byteArrayOf(), mapOf()),
            b.createMoment(MOMENT, byteArrayOf(), byteArrayOf(), mapOf(evil to "w")),
            b.download(evil, MOMENT, MomentPart.SELFIE), b.download(FRIEND, "$MOMENT/../x", MomentPart.SELFIE),
            b.markSeen(evil), b.unsend(evil, null), b.unsend(MOMENT, setOf(evil)),
            b.deleteObjects(evil, MOMENT), b.deleteObjects(ME, evil),
        )
        results.forEach { assertEquals(400, (it as HttpResult.HttpError).code) }
        assertTrue(t.requests.isEmpty())
    }

    @Test fun uppercaseUuidIsLowercased() = runBlocking {
        t.handler = { resp(204) }
        b.markSeen(MOMENT.uppercase()).ok()
        assertEquals(MOMENT, JSONObject(body()).getString("p_moment"))
    }
}
