package com.dumbbo.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.dumbbo.data.moments.HttpRequest
import com.dumbbo.data.moments.HttpTransport
import com.dumbbo.data.moments.SupabaseConfig
import com.dumbbo.domain.UsagePlanner
import com.dumbbo.domain.UsageState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject
import java.io.IOException
import java.time.Clock
import java.time.LocalDate
import java.util.UUID

/** One day of one install: a random id, the app version and counts. No names or content. */
data class UsageReport(val installId: String, val day: String, val appVersion: String, val sent: Int, val received: Int)

/** [REJECTED]: the server will never take this day; [RETRY]: keep it for later. */
enum class PostResult { OK, RETRY, REJECTED }

/**
 * Calls the `report_usage` RPC (supabase/usage.sql) with the publishable key only, so it works signed out.
 * Null when no project is configured.
 */
fun usagePost(config: SupabaseConfig, transport: HttpTransport): (suspend (UsageReport) -> PostResult)? {
    if (!config.configured) return null
    return post@{ report ->
        val body = JSONObject()
            .put("p_install_id", report.installId)
            .put("p_day", report.day)
            .put("p_app_version", report.appVersion)
            .put("p_sent", report.sent)
            .put("p_received", report.received)
        val request = HttpRequest(
            "POST", "${config.url}/rest/v1/rpc/report_usage",
            mapOf("apikey" to config.anonKey, "Content-Type" to "application/json"),
            body.toString().toByteArray(),
        )
        val code = try {
            transport.execute(request).code
        } catch (e: CancellationException) {
            throw e
        } catch (_: IOException) {
            return@post PostResult.RETRY
        }
        when (code) {
            in 200..299 -> PostResult.OK
            400 -> PostResult.REJECTED
            else -> PostResult.RETRY
        }
    }
}

interface UsageStore {
    /** Atomic read-modify-write returning the new state; null when the store failed. */
    suspend fun update(transform: (UsageState) -> UsageState): UsageState?
}

/** Give it a DataStore file of its own ("usage"). */
class DataStoreUsageStore(private val store: DataStore<Preferences>) : UsageStore {
    private val key = stringPreferencesKey("usage")

    override suspend fun update(transform: (UsageState) -> UsageState): UsageState? = try {
        UsagePlanner.decode(store.edit { it[key] = UsagePlanner.encode(transform(UsagePlanner.decode(it[key]))) }[key])
    } catch (e: CancellationException) {
        throw e
    } catch (_: IOException) {
        null
    }
}

/**
 * Counts per local day and reports each day's running totals; the server keeps the greatest, so sending
 * again never double counts. With a null [post] (unconfigured) nothing is stored or sent.
 */
class UsageTracker(
    private val store: UsageStore,
    private val post: (suspend (UsageReport) -> PostResult)?,
    private val appVersion: String,
    private val clock: Clock = Clock.systemDefaultZone(),
) {
    private val flushLock = Mutex()

    suspend fun recordOpen() = record()

    suspend fun recordSent() = record(sent = 1)

    suspend fun recordReceived(n: Int) {
        if (n > 0) record(received = n)
    }

    private fun today(): Long = LocalDate.now(clock).toEpochDay()

    private suspend fun record(sent: Int = 0, received: Int = 0) {
        if (post == null) return
        store.update { UsagePlanner.record(it, today(), UUID.randomUUID().toString(), sent, received) }
    }

    /** Sends what is due. Safe to call often. */
    suspend fun flush() {
        val send = post ?: return
        flushLock.withLock {
            val state = store.update { it } ?: return
            val id = state.installId ?: return
            for (d in UsagePlanner.due(state, today(), clock.millis())) {
                val report = UsageReport(id, LocalDate.ofEpochDay(d.day).toString(), appVersion, d.sent, d.received)
                if (send(report) == PostResult.RETRY) {
                    store.update { UsagePlanner.markFailed(it, clock.millis()) }
                    return
                }
                store.update { UsagePlanner.markReported(it, d, clock.millis()) }
            }
        }
    }
}
