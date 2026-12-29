package com.dumbbo.data.moments

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject
import java.io.IOException
import java.util.Base64

class Session(val accessToken: String, val refreshToken: String, val userId: String, val expiresAtMs: Long) {
    /** Left over from the old sign-in-less Moments: it may not use accounts until upgraded. */
    val anonymous: Boolean get() = try {
        val payload = accessToken.split('.').getOrNull(1)
        payload != null && JSONObject(String(Base64.getUrlDecoder().decode(payload))).optBoolean("is_anonymous")
    } catch (_: IllegalArgumentException) {
        false
    } catch (_: org.json.JSONException) {
        false
    }

    /** Never prints tokens. */
    override fun toString() = "Session(userId=$userId)"
}

sealed interface SessionLoad {
    class Present(val session: Session) : SessionLoad
    /** No session has ever been stored: first use. */
    data object Absent : SessionLoad
    /** A session existed before (the "ever" marker is set) but its tokens are gone. */
    data object Lost : SessionLoad
    /** The store could not be read (IO error). Never treated as absence. */
    data object Failed : SessionLoad
}

interface SessionStore {
    suspend fun load(): SessionLoad
    suspend fun save(s: Session): Boolean

    /** Forgets everything including the "ever existed" marker (explicit identity reset only). */
    suspend fun clear(): Boolean
}

/** Persists the session in its own DataStore file ("session"). */
class DataStoreSessionStore(private val store: DataStore<Preferences>) : SessionStore {
    private val access = stringPreferencesKey("access")
    private val refresh = stringPreferencesKey("refresh")
    private val user = stringPreferencesKey("user")
    private val exp = longPreferencesKey("exp")
    private val ever = booleanPreferencesKey("ever")

    override suspend fun load(): SessionLoad = try {
        val p = store.data.first()
        val a = p[access]; val r = p[refresh]; val u = p[user]; val e = p[exp]
        when {
            !a.isNullOrEmpty() && !r.isNullOrEmpty() && !u.isNullOrEmpty() && e != null -> SessionLoad.Present(Session(a, r, u, e))
            p[ever] == true -> SessionLoad.Lost
            else -> SessionLoad.Absent
        }
    } catch (e: CancellationException) {
        throw e
    } catch (_: IOException) {
        SessionLoad.Failed
    }

    override suspend fun save(s: Session): Boolean = try {
        store.edit {
            it[access] = s.accessToken; it[refresh] = s.refreshToken; it[user] = s.userId; it[exp] = s.expiresAtMs
            it[ever] = true
        }
        true
    } catch (e: CancellationException) {
        throw e
    } catch (_: IOException) {
        false
    }

    override suspend fun clear(): Boolean = try {
        store.edit { it.clear() }
        true
    } catch (e: CancellationException) {
        throw e
    } catch (_: IOException) {
        false
    }
}

/** Account operations. Passwords and tokens pass through and are never stored outside the session, or logged. */
interface AccountAuth {
    /** Called when the server rejects the stored session. */
    var onSessionLost: () -> Unit

    /** The stored session, anonymous ones included; no network. */
    suspend fun current(): Session?

    /** True = a code was emailed and must be verified; false = already signed in. */
    suspend fun signUpEmail(email: String, password: String): HttpResult<Boolean>
    suspend fun verifyEmailCode(email: String, code: String): HttpResult<Unit>
    suspend fun signInEmail(email: String, password: String): HttpResult<Unit>
    suspend fun resendSignUpCode(email: String): HttpResult<Unit> = HttpResult.Ok(Unit)
    suspend fun requestPasswordReset(email: String): HttpResult<Unit>
    suspend fun resetPassword(email: String, code: String, newPassword: String): HttpResult<Unit>
    suspend fun signInGoogle(idToken: String, nonce: String?): HttpResult<Unit>

    /** Forgets the session on this phone, even when offline. */
    suspend fun signOut(): Boolean
}

/**
 * Supabase Auth over REST. One Mutex guards the session so concurrent callers share one refresh.
 * [execute] adds apikey + Bearer, and on a 401 refreshes once and retries once (never loops).
 */
class SupabaseAuth(
    private val config: SupabaseConfig,
    private val transport: HttpTransport,
    private val store: SessionStore,
    /** Opt-in gate: when false nothing touches the network. */
    private val enabled: suspend () -> Boolean = { true },
    private val nowMs: () -> Long = System::currentTimeMillis,
) : AccountAuth {
    private val lock = Mutex()
    private var cached: Session? = null

    /** An anonymous user being turned into an email account: the password is set once the code proves the address. */
    private var upgrade: Pair<String, String>? = null

    /** A recovery code works once, so its session is kept until the new password is accepted. */
    private var recovery: Triple<String, String, Session>? = null

    override var onSessionLost: () -> Unit = {}

    companion object { const val REFRESH_MARGIN_MS = 60_000L }

    suspend fun session(): Session? = (sessionResult() as? HttpResult.Ok)?.value

    /** The session of a real account, refreshed when due. Signed out and anonymous both give SessionLost. */
    suspend fun sessionResult(): HttpResult<Session> {
        if (!config.configured || !enabled()) return HttpResult.NotConfigured
        return lock.withLock {
            val cur = cached ?: when (val l = store.load()) {
                is SessionLoad.Present -> l.session.also { cached = it }
                SessionLoad.Absent, SessionLoad.Lost -> return@withLock HttpResult.SessionLost
                SessionLoad.Failed -> return@withLock HttpResult.NetworkError
            }
            when {
                cur.anonymous -> HttpResult.SessionLost
                cur.expiresAtMs - nowMs() < REFRESH_MARGIN_MS -> refresh(cur)
                else -> HttpResult.Ok(cur)
            }
        }
    }

    override suspend fun current(): Session? = lock.withLock { stored() }

    private suspend fun stored(): Session? = cached ?: (store.load() as? SessionLoad.Present)?.session

    /** Forgets the session without telling the server. */
    suspend fun reset(): Boolean = lock.withLock { forget() }

    private suspend fun forget(): Boolean {
        cached = null
        upgrade = null
        recovery = null
        return store.clear()
    }

    private suspend fun adopt(s: Session) {
        cached = s
        store.save(s)
    }

    /** Refresh because the server rejected [stale]; skipped when another caller already replaced it. */
    private suspend fun forceRefresh(stale: Session): HttpResult<Session> = lock.withLock {
        val cur = stored() ?: return@withLock HttpResult.SessionLost
        when {
            cur.userId != stale.userId -> HttpResult.SessionLost // never replay a request as another account
            cur.accessToken != stale.accessToken -> HttpResult.Ok(cur)
            else -> refresh(cur)
        }
    }

    private suspend fun refresh(cur: Session): HttpResult<Session> {
        val r = call("token?grant_type=refresh_token", JSONObject().put("refresh_token", cur.refreshToken))
        // The refresh token was rejected (invalid_grant / not found / reused): the user must sign in again.
        if (r is HttpResult.HttpError && (r.code == 400 || r.code == 401 || r.code == 403)) {
            forget()
            onSessionLost()
            return HttpResult.SessionLost
        }
        return sessionFrom(r).also { if (it is HttpResult.Ok) adopt(it.value) }
    }

    /** One unauthenticated (or explicitly [bearer]) call to `/auth/v1/[path]`. */
    private suspend fun call(
        path: String, body: JSONObject, bearer: String? = null, method: String = "POST",
    ): HttpResult<HttpResponse> {
        if (!config.configured || !enabled()) return HttpResult.NotConfigured
        val headers = mutableMapOf("apikey" to config.anonKey, "Content-Type" to "application/json")
        if (bearer != null) headers["Authorization"] = "Bearer $bearer"
        val res = try {
            transport.execute(HttpRequest(method, "${config.url}/auth/v1/$path", headers, body.toString().toByteArray()))
        } catch (e: CancellationException) {
            throw e
        } catch (_: IOException) {
            return HttpResult.NetworkError
        }
        return if (res.code in 200..299) HttpResult.Ok(res) else httpError(res.code, res.text)
    }

    private fun sessionFrom(r: HttpResult<HttpResponse>): HttpResult<Session> = when (r) {
        is HttpResult.Ok -> parseSession(r.value.text)?.let { HttpResult.Ok(it) }
            ?: httpError(r.value.code, "unparseable session")
        is HttpResult.HttpError -> r
        HttpResult.NetworkError -> HttpResult.NetworkError
        HttpResult.NotConfigured -> HttpResult.NotConfigured
        HttpResult.SessionLost -> HttpResult.SessionLost
    }

    private suspend fun signInWith(r: HttpResult<HttpResponse>): HttpResult<Unit> =
        sessionFrom(r).also { if (it is HttpResult.Ok) adopt(it.value) }.map { }

    /** The stored anonymous user, refreshed if due, so that signing up can upgrade it and keep its id. */
    private suspend fun anonymousSession(): Session? {
        val cur = stored()?.takeIf { it.anonymous } ?: return null
        if (cur.expiresAtMs - nowMs() >= REFRESH_MARGIN_MS) return cur
        val r = sessionFrom(call("token?grant_type=refresh_token", JSONObject().put("refresh_token", cur.refreshToken)))
        return (r as? HttpResult.Ok)?.value?.also { adopt(it) }
    }

    override suspend fun signUpEmail(email: String, password: String): HttpResult<Boolean> = lock.withLock {
        upgrade = null
        val anon = anonymousSession()
        if (anon != null) {
            val r = call("user", JSONObject().put("email", email), anon.accessToken, "PUT")
            if (r is HttpResult.Ok) upgrade = email to password
            return@withLock r.map { true }
        }
        val r = call("signup", JSONObject().put("email", email).put("password", password))
        if (r !is HttpResult.Ok) return@withLock r.map { true }
        val session = parseSession(r.value.text)
        when {
            session != null -> { adopt(session); HttpResult.Ok(false) } // email confirmation is off
            // Supabase answers a taken address with a fake user that has no identities.
            alreadyRegistered(r.value.text) -> httpError(422, """{"error_code":"email_exists"}""")
            else -> HttpResult.Ok(true)
        }
    }

    private fun alreadyRegistered(text: String): Boolean = try {
        JSONObject(text).optJSONArray("identities")?.length() == 0
    } catch (_: org.json.JSONException) {
        false
    }

    override suspend fun verifyEmailCode(email: String, code: String): HttpResult<Unit> = lock.withLock {
        val pending = upgrade?.takeIf { it.first == email }
        // Already verified, but setting the password failed: the code is used up, so only retry the password.
        val verified = pending != null && stored()?.anonymous == false
        if (!verified) {
            val body = JSONObject().put("email", email).put("token", code.trim())
                .put("type", if (pending != null) "email_change" else "email")
            val r = signInWith(call("verify", body))
            if (r !is HttpResult.Ok || pending == null) return@withLock r
        }
        val r = call("user", JSONObject().put("password", pending!!.second), stored()?.accessToken, "PUT")
        // A rejected password cannot be retried here; "forgot password" sets a new one.
        if (r is HttpResult.Ok || (r is HttpResult.HttpError && r.code == 422)) upgrade = null
        r.map { }
    }

    override suspend fun resendSignUpCode(email: String): HttpResult<Unit> = lock.withLock {
        call("resend", JSONObject().put("type", "signup").put("email", email)).map { }
    }

    override suspend fun signInEmail(email: String, password: String): HttpResult<Unit> = lock.withLock {
        signInWith(call("token?grant_type=password", JSONObject().put("email", email).put("password", password)))
    }

    override suspend fun requestPasswordReset(email: String): HttpResult<Unit> = lock.withLock {
        recovery = null
        call("recover", JSONObject().put("email", email)).map { }
    }

    override suspend fun resetPassword(email: String, code: String, newPassword: String): HttpResult<Unit> = lock.withLock {
        val token = code.trim()
        val verified = recovery?.takeIf { it.first == email && it.second == token }?.third ?: run {
            val body = JSONObject().put("email", email).put("token", token).put("type", "recovery")
            when (val r = sessionFrom(call("verify", body))) {
                is HttpResult.Ok -> r.value.also { recovery = Triple(email, token, it) }
                else -> return@withLock r.map { }
            }
        }
        val r = call("user", JSONObject().put("password", newPassword), verified.accessToken, "PUT")
        if (r is HttpResult.Ok) {
            recovery = null
            adopt(verified)
        }
        r.map { }
    }

    override suspend fun signInGoogle(idToken: String, nonce: String?): HttpResult<Unit> = lock.withLock {
        fun body() = JSONObject().put("provider", "google").put("id_token", idToken)
            .apply { if (nonce != null) put("nonce", nonce) }
        val anon = anonymousSession()
        if (anon != null) {
            val r = call("token?grant_type=id_token", body().put("link_identity", true), anon.accessToken)
            // A Google account that already exists cannot be linked: sign in to it instead.
            if (r !is HttpResult.HttpError) return@withLock signInWith(r)
        }
        signInWith(call("token?grant_type=id_token", body()))
    }

    override suspend fun signOut(): Boolean = lock.withLock {
        val cur = stored()
        if (cur != null) call("logout?scope=local", JSONObject(), cur.accessToken) // best effort
        forget()
    }

    private fun parseSession(text: String): Session? = try {
        val j = JSONObject(text)
        val access = j.getString("access_token")
        val refresh = j.getString("refresh_token")
        val uid = j.getJSONObject("user").getString("id")
        val expiresAt = if (j.has("expires_at")) j.getLong("expires_at") * 1000
        else nowMs() + j.getLong("expires_in") * 1000
        if (access.isEmpty() || refresh.isEmpty() || uid.isEmpty()) null else Session(access, refresh, uid, expiresAt)
    } catch (_: org.json.JSONException) {
        null
    }

    /** Authenticated request. Non-2xx -> [HttpResult.HttpError]; IOException -> NetworkError. */
    suspend fun execute(request: HttpRequest): HttpResult<HttpResponse> {
        var s = when (val r = sessionResult()) {
            is HttpResult.Ok -> r.value
            is HttpResult.HttpError -> return r
            HttpResult.NetworkError -> return HttpResult.NetworkError
            HttpResult.NotConfigured -> return HttpResult.NotConfigured
            HttpResult.SessionLost -> return HttpResult.SessionLost
        }
        var retried = false
        while (true) {
            val res = try {
                transport.execute(
                    request.withHeaders(mapOf("apikey" to config.anonKey, "Authorization" to "Bearer ${s.accessToken}")),
                )
            } catch (e: CancellationException) {
                throw e
            } catch (_: IOException) {
                return HttpResult.NetworkError
            }
            if (res.code == 401 && !retried) {
                retried = true
                s = when (val r = forceRefresh(s)) {
                    is HttpResult.Ok -> r.value
                    is HttpResult.HttpError -> return r
                    HttpResult.NetworkError -> return HttpResult.NetworkError
                    HttpResult.NotConfigured -> return HttpResult.NotConfigured
                    HttpResult.SessionLost -> return HttpResult.SessionLost
                }
                continue
            }
            return if (res.code in 200..299) HttpResult.Ok(res) else httpError(res.code, res.text)
        }
    }
}
