package com.dumbbo.data.moments

import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class SupabaseAuthTest {
    private val cfg = SupabaseConfig("$URL/", "KEY")
    private var now = 1_000_000L

    private fun auth(t: FakeTransport, s: SessionStore = MemSessionStore()) = SupabaseAuth(cfg, t, s) { now }

    @Test fun notConfiguredMakesNoNetworkCall() = runBlocking {
        val t = FakeTransport()
        val a = SupabaseAuth(SupabaseConfig("", ""), t, MemSessionStore()) { now }
        assertSame(HttpResult.NotConfigured, a.sessionResult())
        assertNull(a.session())
        assertSame(HttpResult.NotConfigured, a.execute(HttpRequest("GET", "$URL/x")))
        assertTrue(t.requests.isEmpty())
    }

    @Test fun firstUseSignsUpAnonymouslyAndPersists() = runBlocking {
        val t = FakeTransport().apply { handler = { resp(200, sessionJson("A1")) } }
        val store = MemSessionStore()
        val s = auth(t, store).session()!!
        assertEquals("A1", s.accessToken)
        assertEquals(ME, s.userId)
        assertEquals(now + 3_600_000, s.expiresAtMs)
        val r = t.requests.single()
        assertEquals("$URL/auth/v1/signup", r.url)
        assertEquals("POST", r.method)
        assertEquals("{}", String(r.body!!))
        assertEquals("KEY", r.headers["apikey"])
        assertEquals("A1", store.session!!.accessToken)
    }

    @Test fun validSessionIsReusedWithoutNetwork() = runBlocking {
        val t = FakeTransport()
        val a = auth(t, MemSessionStore(Session("A", "R", ME, now + 120_000)))
        assertEquals("A", a.session()!!.accessToken)
        assertEquals("A", a.session()!!.accessToken)
        assertTrue(t.requests.isEmpty())
    }

    @Test fun refreshesWhenUnderSixtySeconds() = runBlocking {
        val t = FakeTransport().apply { handler = { resp(200, sessionJson("A2")) } }
        val a = auth(t, MemSessionStore(Session("A", "R", ME, now + 59_000)))
        assertEquals("A2", a.session()!!.accessToken)
        val r = t.requests.single()
        assertEquals("$URL/auth/v1/token?grant_type=refresh_token", r.url)
        assertTrue(String(r.body!!).contains("\"R\""))
    }

    @Test fun at60sNotRefreshed() = runBlocking {
        val t = FakeTransport()
        val a = auth(t, MemSessionStore(Session("A", "R", ME, now + 60_000)))
        assertEquals("A", a.session()!!.accessToken)
        assertTrue(t.requests.isEmpty())
    }

    @Test fun refreshFailureIsTypedAndDoesNotSignUpAgain() = runBlocking {
        val t = FakeTransport().apply { handler = { resp(400, "invalid refresh") } }
        val a = auth(t, MemSessionStore(Session("A", "R", ME, now)))
        assertSame(HttpResult.SessionLost, a.sessionResult())
        assertSame(HttpResult.SessionLost, a.sessionResult()) // sticky, no network, never a new user
        assertEquals(1, t.requests.size)
        assertTrue(t.requests.none { it.url.endsWith("/signup") })
    }

    @Test fun loadFailureNeverSignsUp() = runBlocking {
        val t = FakeTransport()
        val a = auth(t, MemSessionStore(failLoad = true))
        assertSame(HttpResult.NetworkError, a.sessionResult())
        assertTrue(t.requests.isEmpty())
    }

    @Test fun lostSessionMarkerNeverSignsUp() = runBlocking {
        val t = FakeTransport()
        val a = auth(t, MemSessionStore(session = null, everExisted = true))
        assertSame(HttpResult.SessionLost, a.sessionResult())
        assertTrue(t.requests.isEmpty())
    }

    @Test fun explicitResetAllowsNewSignUp() = runBlocking {
        val t = FakeTransport().apply { handler = { resp(200, sessionJson("N1")) } }
        val store = MemSessionStore(session = null, everExisted = true)
        val a = auth(t, store)
        assertSame(HttpResult.SessionLost, a.sessionResult())
        assertTrue(a.reset())
        assertEquals("N1", a.session()!!.accessToken)
        assertEquals("$URL/auth/v1/signup", t.requests.single().url)
    }

    @Test fun disabledMakesNoNetworkCallAndNoSignUp() = runBlocking {
        val t = FakeTransport()
        val a = SupabaseAuth(cfg, t, MemSessionStore(), { false }) { now }
        assertSame(HttpResult.NotConfigured, a.sessionResult())
        assertSame(HttpResult.NotConfigured, a.execute(HttpRequest("GET", "$URL/x")))
        assertTrue(t.requests.isEmpty())
    }

    @Test fun offlineIsNetworkError() = runBlocking {
        val t = FakeTransport().apply { offline = true }
        assertSame(HttpResult.NetworkError, auth(t).sessionResult())
    }

    @Test fun executeAddsHeaders() = runBlocking {
        val t = FakeTransport()
        val a = auth(t, MemSessionStore(Session("A", "R", ME, now + 120_000)))
        a.execute(HttpRequest("GET", "$URL/rest/v1/x", mapOf("X" to "1")))
        val h = t.requests.single().headers
        assertEquals("KEY", h["apikey"]); assertEquals("Bearer A", h["Authorization"]); assertEquals("1", h["X"])
    }

    @Test fun on401RefreshesOnceAndRetriesOnce() = runBlocking {
        val t = FakeTransport().apply {
            handler = { r ->
                when {
                    r.url.contains("/auth/v1/token") -> resp(200, sessionJson("A2"))
                    r.headers["Authorization"] == "Bearer A2" -> resp(200, "ok")
                    else -> resp(401, "expired")
                }
            }
        }
        val a = auth(t, MemSessionStore(Session("A", "R", ME, now + 120_000)))
        val r = a.execute(HttpRequest("GET", "$URL/rest/v1/x"))
        assertEquals("ok", (r as HttpResult.Ok).value.text)
        assertEquals(3, t.requests.size)
    }

    @Test fun persistent401DoesNotLoop() = runBlocking {
        val t = FakeTransport().apply {
            handler = { r -> if (r.url.contains("/auth/v1/token")) resp(200, sessionJson("A2")) else resp(401, "no") }
        }
        val a = auth(t, MemSessionStore(Session("A", "R", ME, now + 120_000)))
        val r = a.execute(HttpRequest("GET", "$URL/rest/v1/x"))
        assertEquals(401, (r as HttpResult.HttpError).code)
        assertEquals(3, t.requests.size) // call, refresh, retry
    }

    @Test fun refreshFailureOn401IsReturned() = runBlocking {
        val t = FakeTransport().apply {
            handler = { r -> if (r.url.contains("/auth/v1/token")) resp(400, "bad") else resp(401, "no") }
        }
        val a = auth(t, MemSessionStore(Session("A", "R", ME, now + 120_000)))
        val r = a.execute(HttpRequest("GET", "$URL/rest/v1/x"))
        assertSame(HttpResult.SessionLost, r)
        assertEquals(2, t.requests.size)
    }

    @Test fun errorBodySnippetCappedAt200() = runBlocking {
        val t = FakeTransport().apply { handler = { resp(500, "x".repeat(1000)) } }
        val a = auth(t, MemSessionStore(Session("A", "R", ME, now + 120_000)))
        val e = a.execute(HttpRequest("GET", "$URL/x")) as HttpResult.HttpError
        assertEquals(200, e.bodySnippet.length)
    }

    @Test fun toStringsHideSecrets() {
        assertFalse(Session("TOK", "REF", ME, 0).toString().contains("TOK"))
        assertFalse(cfg.toString().contains("KEY"))
    }
}
