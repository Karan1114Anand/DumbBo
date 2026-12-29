package com.dumbbo.data.moments

import java.io.IOException

class FakeTransport : HttpTransport {
    val requests = mutableListOf<HttpRequest>()
    var handler: (HttpRequest) -> HttpResponse = { HttpResponse(200, "[]".toByteArray()) }
    var offline = false

    override suspend fun execute(request: HttpRequest): HttpResponse {
        requests += request
        if (offline) throw IOException("offline")
        return handler(request)
    }
}

class MemSessionStore(var session: Session? = null, var everExisted: Boolean = session != null, var failLoad: Boolean = false) : SessionStore {
    override suspend fun load(): SessionLoad = when {
        failLoad -> SessionLoad.Failed
        session != null -> SessionLoad.Present(session!!)
        everExisted -> SessionLoad.Lost
        else -> SessionLoad.Absent
    }
    override suspend fun save(s: Session): Boolean { session = s; everExisted = true; return true }
    override suspend fun clear(): Boolean { session = null; everExisted = false; return true }
}

fun resp(code: Int, body: String = "") = HttpResponse(code, body.toByteArray())

fun sessionJson(access: String, refresh: String = "r-$access", uid: String = ME, expiresIn: Int = 3600) =
    """{"access_token":"$access","refresh_token":"$refresh","expires_in":$expiresIn,"user":{"id":"$uid"}}"""

const val ME = "11111111-1111-4111-8111-111111111111"
const val FRIEND = "22222222-2222-4222-8222-222222222222"
const val MOMENT = "33333333-3333-4333-8333-333333333333"
const val URL = "https://x.supabase.test"

/** Access token whose JWT payload carries is_anonymous, like Supabase's. */
fun jwt(name: String, anonymous: Boolean): String =
    "h." + java.util.Base64.getUrlEncoder().withoutPadding().encodeToString("""{"is_anonymous":$anonymous,"n":"$name"}""".toByteArray()) + ".s"
