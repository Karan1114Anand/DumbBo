package com.dumbbo.data

import com.dumbbo.data.moments.FakeTransport
import com.dumbbo.data.moments.SupabaseConfig
import com.dumbbo.data.moments.URL
import com.dumbbo.data.moments.resp
import com.dumbbo.domain.UsagePlanner
import com.dumbbo.domain.UsageState
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset

class UsageTrackerTest {
    private class MemStore : UsageStore {
        var state = UsageState()
        override suspend fun update(transform: (UsageState) -> UsageState): UsageState {
            state = transform(state)
            return state
        }
    }

    private class TestClock(var now: Instant = Instant.parse("2026-12-29T10:00:00Z")) : Clock() {
        override fun getZone(): ZoneId = ZoneOffset.UTC
        override fun withZone(zone: ZoneId): Clock = this
        override fun instant() = now
        fun hours(h: Long) { now = now.plusSeconds(h * 3600) }
    }

    private val store = MemStore()
    private val clock = TestClock()
    private val sent = mutableListOf<UsageReport>()
    private var result = PostResult.OK
    private val tracker = UsageTracker(store, { sent += it; result }, "0.1.7", clock)

    @Test fun sendsRunningTotals() = runBlocking {
        tracker.recordOpen()
        tracker.recordSent()
        tracker.recordReceived(3)
        tracker.flush()
        val r = sent.single()
        assertEquals("2026-12-29", r.day)
        assertEquals(1 to 3, r.sent to r.received)
        assertEquals("0.1.7", r.appVersion)
        assertEquals(store.state.installId, r.installId)
    }

    @Test fun failedSendKeepsCountsAndRetryDoesNotDouble() = runBlocking {
        tracker.recordSent()
        result = PostResult.RETRY
        tracker.flush()
        clock.hours(1)
        result = PostResult.OK
        tracker.flush()
        clock.hours(5)
        tracker.flush() // nothing new
        assertEquals(listOf(1, 1), sent.map { it.sent })
    }

    @Test fun throttlesWithinTheDay() = runBlocking {
        tracker.recordOpen()
        tracker.flush()
        tracker.recordSent()
        tracker.flush()
        assertEquals(1, sent.size)
        clock.hours(4)
        tracker.flush()
        assertEquals(listOf(0, 1), sent.map { it.sent })
    }

    @Test fun rejectedDayDoesNotBlockLaterOnes() = runBlocking {
        result = PostResult.RETRY
        tracker.recordOpen()
        tracker.flush()
        clock.hours(24)
        tracker.recordOpen()
        sent.clear()
        result = PostResult.REJECTED
        tracker.flush()
        assertEquals(listOf("2026-12-29", "2026-12-30"), sent.map { it.day })
        clock.hours(5)
        tracker.flush()
        assertEquals(2, sent.size)
    }

    @Test fun retryStopsAtFirstFailure() = runBlocking {
        result = PostResult.RETRY
        tracker.recordOpen()
        clock.hours(24)
        tracker.recordOpen()
        tracker.flush()
        assertEquals(1, sent.size)
        assertEquals(2, store.state.days.size)
    }

    @Test fun unconfiguredDoesNothing() = runBlocking {
        val off = UsageTracker(store, null, "0.1.7", clock)
        off.recordOpen(); off.recordSent(); off.recordReceived(2); off.flush()
        assertEquals(UsageState(), store.state)
        assertNull(usagePost(SupabaseConfig("", ""), FakeTransport()))
    }

    @Test fun receivedNothingRecordsNothing() = runBlocking {
        tracker.recordReceived(0)
        assertEquals(UsageState(), store.state)
    }

    @Test fun postsRpcWithPublishableKeyOnly() = runBlocking {
        val t = FakeTransport().apply { handler = { resp(204) } }
        val post = usagePost(SupabaseConfig("$URL/", "sb_publishable_k"), t)!!
        assertEquals(PostResult.OK, post(UsageReport("abc", "2026-12-29", "0.1.7", 1, 2)))
        val r = t.requests.single()
        assertEquals("POST", r.method)
        assertEquals("$URL/rest/v1/rpc/report_usage", r.url)
        assertEquals("sb_publishable_k", r.headers["apikey"])
        assertNull(r.headers["Authorization"])
        val j = JSONObject(r.body!!.decodeToString())
        assertEquals(setOf("p_install_id", "p_day", "p_app_version", "p_sent", "p_received"), j.keys().asSequence().toSet())
        assertEquals("abc", j.getString("p_install_id"))
        assertEquals(2, j.getInt("p_received"))
    }

    @Test fun postClassifiesFailures() = runBlocking {
        val t = FakeTransport()
        val post = usagePost(SupabaseConfig(URL, "k"), t)!!
        val report = UsageReport("abc", "2026-12-29", "1", 0, 0)
        t.handler = { resp(400) }
        assertEquals(PostResult.REJECTED, post(report))
        for (code in listOf(401, 404, 429, 500)) {
            t.handler = { resp(code) }
            assertEquals(PostResult.RETRY, post(report))
        }
        t.offline = true
        assertEquals(PostResult.RETRY, post(report))
        assertTrue(UsagePlanner.KEEP_DAYS < 30)
    }
}
