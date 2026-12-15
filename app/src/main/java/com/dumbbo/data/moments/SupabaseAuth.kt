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

class Session(val accessToken: String, val refreshToken: String, val userId: String, val expiresAtMs: Long) {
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

/**
 * Anonymous Supabase auth. One Mutex guards sign-up/refresh so concurrent callers share one session.
 * [execute] adds apikey + Bearer, and on a 401 refreshes once and retries once (never loops).
 */
class SupabaseAuth(
    private val config: SupabaseConfig,
    private val transport: HttpTransport,
    private val store: SessionStore,
    /** Opt-in gate: when false nothing signs up and nothing touches the network. */
    private val enabled: suspend () -> Boolean = { true },
    private val nowMs: () -> Long = System::currentTimeMillis,
) {
    private val lock = Mutex()
    private var cached: Session? = null
    private var lost = false

    companion object { const val REFRESH_MARGIN_MS = 60_000L }

    suspend fun session(): Session? = (sessionResult() as? HttpResult.Ok)?.value

    suspend fun sessionResult(): HttpResult<Session> {
        if (!config.configured || !enabled()) return HttpResult.NotConfigured
        return lock.withLock {
            if (lost) return@withLock HttpResult.SessionLost
            val cur = cached ?: when (val l = store.load()) {
                is SessionLoad.Present -> l.session.also { cached = it }
                // First use only: a new anonymous user is created when no session ever existed.
                SessionLoad.Absent -> return@withLock signUp()
                SessionLoad.Lost -> { lost = true; return@withLock HttpResult.SessionLost }
                SessionLoad.Failed -> return@withLock HttpResult.NetworkError
            }
            if (cur.expiresAtMs - nowMs() < REFRESH_MARGIN_MS) refresh(cur) else HttpResult.Ok(cur)
        }
    }

    /** Explicit identity reset: forgets the session so the next use signs up a brand-new anonymous user. */
    suspend fun reset(): Boolean = lock.withLock {
        cached = null
        lost = false
        store.clear()
    }

    /** Refresh because the server rejected [stale]; skipped when another caller already replaced it. */
    private suspend fun forceRefresh(stale: Session): HttpResult<Session> = lock.withLock {
        if (lost) return@withLock HttpResult.SessionLost
        val cur = cached ?: (store.load() as? SessionLoad.Present)?.session ?: return@withLock HttpResult.SessionLost
        if (cur.accessToken != stale.accessToken) HttpResult.Ok(cur) else refresh(cur)
    }

    private suspend fun signUp(): HttpResult<Session> =
        authCall("${config.url}/auth/v1/signup", "{}")

    private suspend fun refresh(cur: Session): HttpResult<Session> {
        val r = authCall(
            "${config.url}/auth/v1/token?grant_type=refresh_token",
            JSONObject().put("refresh_token", cur.refreshToken).toString(),
        )
        // The refresh token was rejected (invalid_grant / not found / reused): never sign up a new user silently.
        if (r is HttpResult.HttpError && (r.code == 400 || r.code == 401 || r.code == 403)) {
            lost = true
            return HttpResult.SessionLost
        }
        return r
    }

    private suspend fun authCall(url: String, body: String): HttpResult<Session> {
        val req = HttpRequest(
            "POST", url,
            mapOf("apikey" to config.anonKey, "Content-Type" to "application/json"),
            body.toByteArray(),
        )
        val res = try {
            transport.execute(req)
        } catch (e: CancellationException) {
            throw e
        } catch (_: IOException) {
            return HttpResult.NetworkError
        }
        if (res.code !in 200..299) return httpError(res.code, res.text)
        val s = parseSession(res.text) ?: return httpError(res.code, "unparseable session")
        cached = s
        store.save(s)
        return HttpResult.Ok(s)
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
