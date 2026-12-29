package com.dumbbo.data.moments

import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class AccountAuthTest {
    private val t = FakeTransport()
    private val store = MemSessionStore()
    private val a = SupabaseAuth(SupabaseConfig(URL, "KEY"), t, store) { 0L }
    private fun anon() { store.session = Session(jwt("anon", true), "R", ME, 3_600_000); store.everExisted = true }
    private fun json(i: Int) = JSONObject(String(t.requests[i].body!!))
    private val full = jwt("full", false)

    @Test fun anonymousSessionMayNotUseTheRestApi() = runBlocking {
        anon()
        assertSame(HttpResult.SessionLost, a.sessionResult())
        assertTrue(a.current()!!.anonymous)
    }

    @Test fun signUpNewUserSendsCodeAndStoresNothing() = runBlocking {
        t.handler = { resp(200, """{"id":"$ME","identities":[{"id":"1"}]}""") }
        assertEquals(true, (a.signUpEmail("a@x.io", "password1") as HttpResult.Ok).value)
        assertEquals("$URL/auth/v1/signup", t.requests.single().url)
        assertEquals("password1", json(0).getString("password"))
        assertNull(store.session)
    }

    @Test fun signUpOfRegisteredEmailIsReported() = runBlocking {
        t.handler = { resp(200, """{"id":"$ME","identities":[]}""") }
        val r = a.signUpEmail("a@x.io", "password1") as HttpResult.HttpError
        assertTrue(r.bodySnippet.contains("email_exists"))
    }

    @Test fun signUpWithAutoconfirmSignsIn() = runBlocking {
        t.handler = { resp(200, sessionJson(full)) }
        assertEquals(false, (a.signUpEmail("a@x.io", "password1") as HttpResult.Ok).value)
        assertEquals(full, store.session!!.accessToken)
    }

    @Test fun anonymousSignUpUpgradesInPlace() = runBlocking {
        anon()
        t.handler = { r -> if (r.url.endsWith("/verify")) resp(200, sessionJson(full)) else resp(200, """{"id":"$ME","is_anonymous":true}""") }
        a.signUpEmail("a@x.io", "password1") as HttpResult.Ok
        assertEquals("PUT", t.requests[0].method)
        assertEquals("$URL/auth/v1/user", t.requests[0].url)
        assertEquals("Bearer ${jwt("anon", true)}", t.requests[0].headers["Authorization"])
        a.verifyEmailCode("a@x.io", " 123456 ") as HttpResult.Ok
        assertEquals("email_change", json(1).getString("type"))
        assertEquals("123456", json(1).getString("token"))
        assertEquals(full, store.session!!.accessToken)
    }

    @Test fun verifySignUpCode() = runBlocking {
        t.handler = { resp(200, sessionJson(full)) }
        a.verifyEmailCode("a@x.io", "123456") as HttpResult.Ok
        assertEquals("$URL/auth/v1/verify", t.requests.single().url)
        assertEquals("email", json(0).getString("type"))
        assertEquals(ME, a.current()!!.userId)
    }

    @Test fun passwordSignIn() = runBlocking {
        t.handler = { resp(200, sessionJson(full)) }
        a.signInEmail("a@x.io", "password1") as HttpResult.Ok
        assertEquals("$URL/auth/v1/token?grant_type=password", t.requests.single().url)
        t.handler = { resp(400, """{"error_code":"invalid_credentials"}""") }
        assertEquals(400, (a.signInEmail("a@x.io", "nope") as HttpResult.HttpError).code)
    }

    @Test fun recoveryKeepsTheVerifiedSessionForASecondPassword() = runBlocking {
        t.handler = { resp(200, "{}") }
        a.requestPasswordReset("a@x.io") as HttpResult.Ok
        assertEquals("$URL/auth/v1/recover", t.requests[0].url)
        var accept = false
        t.handler = { r ->
            if (r.url.endsWith("/verify")) resp(200, sessionJson(full))
            else if (accept) resp(200, "{}") else resp(422, """{"error_code":"weak_password"}""")
        }
        assertTrue(a.resetPassword("a@x.io", "111111", "password1") is HttpResult.HttpError)
        assertNull(store.session) // not signed in until the password is set
        accept = true
        a.resetPassword("a@x.io", "111111", "password2") as HttpResult.Ok
        assertEquals(1, t.requests.count { it.url.endsWith("/verify") }) // a code works only once
        assertEquals("recovery", json(1).getString("type"))
        assertEquals("Bearer $full", t.requests.last().headers["Authorization"])
        assertEquals(full, store.session!!.accessToken)
    }

    @Test fun googleSignIn() = runBlocking {
        t.handler = { resp(200, sessionJson(full)) }
        a.signInGoogle("IDT", "raw") as HttpResult.Ok
        assertEquals("$URL/auth/v1/token?grant_type=id_token", t.requests.single().url)
        assertEquals("google", json(0).getString("provider"))
        assertEquals("IDT", json(0).getString("id_token"))
        assertEquals("raw", json(0).getString("nonce"))
        assertFalse(json(0).has("link_identity"))
    }

    @Test fun googleLinksAnonymousUserAndFallsBackWhenAccountExists() = runBlocking {
        anon()
        t.handler = { r ->
            if (String(r.body!!).contains("link_identity")) resp(422, """{"error_code":"identity_already_exists"}""")
            else resp(200, sessionJson(full, uid = FRIEND))
        }
        a.signInGoogle("IDT", null) as HttpResult.Ok
        assertTrue(json(0).getBoolean("link_identity"))
        assertEquals("Bearer ${jwt("anon", true)}", t.requests[0].headers["Authorization"])
        assertFalse(json(1).has("link_identity"))
        assertEquals(FRIEND, store.session!!.userId)
    }

    @Test fun signOutForgetsEvenWhenOffline() = runBlocking {
        store.session = Session(full, "R", ME, 3_600_000)
        t.offline = true
        assertTrue(a.signOut())
        assertNull(store.session)
        assertNull(a.current())
    }

    @Test fun disabledOrUnconfiguredDoesNothing() = runBlocking {
        val off = SupabaseAuth(SupabaseConfig(URL, "KEY"), t, store, { false }) { 0L }
        assertSame(HttpResult.NotConfigured, off.signInEmail("a@x.io", "password1"))
        assertSame(HttpResult.NotConfigured, off.signUpEmail("a@x.io", "password1"))
        assertTrue(t.requests.isEmpty())
    }
}
