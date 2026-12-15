package com.dumbbo.data.moments

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/** Supabase project URL + publishable key. Empty = not configured (no network). */
class SupabaseConfig(url: String, val anonKey: String) {
    val url: String = url.trim().trimEnd('/')
    val configured: Boolean get() = this.url.isNotEmpty() && anonKey.isNotEmpty()

    /** Never prints the key. */
    override fun toString() = "SupabaseConfig(configured=$configured)"
}

class HttpRequest(
    val method: String,
    val url: String,
    val headers: Map<String, String> = emptyMap(),
    val body: ByteArray? = null,
) {
    fun withHeaders(extra: Map<String, String>) = HttpRequest(method, url, headers + extra, body)

    /** Never prints headers or body. */
    override fun toString() = "HttpRequest($method $url)"
}

class HttpResponse(val code: Int, val body: ByteArray) {
    val text: String get() = body.toString(Charsets.UTF_8)
}

/** Throws [IOException] on network failure; any HTTP status is a normal response. */
interface HttpTransport {
    suspend fun execute(request: HttpRequest): HttpResponse
}

sealed interface HttpResult<out T> {
    class Ok<T>(val value: T) : HttpResult<T>

    /** [bodySnippet] is capped at 200 chars. */
    class HttpError(val code: Int, val bodySnippet: String) : HttpResult<Nothing> {
        override fun toString() = "HttpError($code)"
    }

    data object NetworkError : HttpResult<Nothing>
    data object NotConfigured : HttpResult<Nothing>

    /** The anonymous session is gone (refresh rejected); only an explicit identity reset creates a new one. */
    data object SessionLost : HttpResult<Nothing>
}

const val SNIPPET_MAX = 200

fun httpError(code: Int, body: String): HttpResult.HttpError = HttpResult.HttpError(code, body.take(SNIPPET_MAX))

inline fun <T, R> HttpResult<T>.map(f: (T) -> R): HttpResult<R> = when (this) {
    is HttpResult.Ok -> HttpResult.Ok(f(value))
    is HttpResult.HttpError -> this
    HttpResult.NetworkError -> HttpResult.NetworkError
    HttpResult.NotConfigured -> HttpResult.NotConfigured
    HttpResult.SessionLost -> HttpResult.SessionLost
}

/** `HttpURLConnection` on Dispatchers.IO; 15 s connect / 30 s read. */
class UrlConnectionTransport : HttpTransport {
    override suspend fun execute(request: HttpRequest): HttpResponse = withContext(Dispatchers.IO) {
        val c = URL(request.url).openConnection() as HttpURLConnection
        try {
            c.connectTimeout = 15_000
            c.readTimeout = 30_000
            c.requestMethod = request.method
            c.instanceFollowRedirects = false
            request.headers.forEach { (k, v) -> c.setRequestProperty(k, v) }
            request.body?.let {
                c.doOutput = true
                c.setFixedLengthStreamingMode(it.size)
                c.outputStream.use { os -> os.write(it) }
            }
            val code = c.responseCode
            val stream = if (code >= 400) c.errorStream else c.inputStream
            HttpResponse(code, stream?.use { it.readBytes() } ?: ByteArray(0))
        } catch (e: CancellationException) {
            throw e
        } catch (e: IOException) {
            throw e
        } finally {
            c.disconnect()
        }
    }
}
