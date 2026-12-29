package com.dumbbo.domain

/** Running totals for one local day, and the totals the server has already taken (-1 = never reported). */
data class UsageDay(
    val day: Long,
    val sent: Int,
    val received: Int,
    val reportedSent: Int = -1,
    val reportedReceived: Int = -1,
) {
    val dirty: Boolean get() = sent != reportedSent || received != reportedReceived
}

data class UsageState(
    val installId: String? = null,
    val days: List<UsageDay> = emptyList(),
    val lastSentMs: Long? = null,
    val lastFailedMs: Long? = null,
)

/** Pure rules for the usage report. Days are epoch days, times epoch millis. */
object UsagePlanner {
    /** Same limit as `report_usage` in supabase/usage.sql. */
    const val MAX_COUNT = 1000

    /** Older days are given up on; the server takes up to 30 days back, in UTC. */
    const val KEEP_DAYS = 29

    const val SEND_GAP_MS = 4 * 3_600_000L
    const val RETRY_GAP_MS = 15 * 60_000L

    /** Adds to [today] (creating its row, which is what marks the install active) and drops finished days. */
    fun record(state: UsageState, today: Long, newId: String, sent: Int = 0, received: Int = 0): UsageState {
        val days = state.days.filter { it.day == today || (it.dirty && today - it.day <= KEEP_DAYS) }
        val cur = days.firstOrNull { it.day == today } ?: UsageDay(today, 0, 0)
        val next = cur.copy(sent = add(cur.sent, sent), received = add(cur.received, received))
        return state.copy(installId = state.installId ?: newId, days = (days - cur + next).sortedBy { it.day })
    }

    private fun add(total: Int, more: Int): Int = (total.toLong() + more.coerceAtLeast(0)).coerceAtMost(MAX_COUNT.toLong()).toInt()

    /**
     * The days to send now, oldest first. A day the server has never seen goes at once, changed totals at most
     * every [SEND_GAP_MS], and nothing within [RETRY_GAP_MS] of a failure. A clock set back never blocks.
     */
    fun due(state: UsageState, today: Long, nowMs: Long): List<UsageDay> {
        fun recent(at: Long?, gap: Long) = at != null && nowMs - at in 0 until gap
        if (recent(state.lastFailedMs, RETRY_GAP_MS)) return emptyList()
        val dirty = state.days.filter { it.dirty && today - it.day <= KEEP_DAYS }
        val unseen = dirty.any { it.reportedSent < 0 }
        return if (unseen || !recent(state.lastSentMs, SEND_GAP_MS)) dirty else emptyList()
    }

    /** [sent] is what was transmitted; anything recorded meanwhile leaves the day dirty. */
    fun markReported(state: UsageState, sent: UsageDay, nowMs: Long): UsageState = state.copy(
        days = state.days.map {
            if (it.day == sent.day) it.copy(reportedSent = sent.sent, reportedReceived = sent.received) else it
        },
        lastSentMs = nowMs,
        lastFailedMs = null,
    )

    fun markFailed(state: UsageState, nowMs: Long): UsageState = state.copy(lastFailedMs = nowMs)

    /** Line 1: `id,lastSent,lastFailed`; then one `day,sent,received,reportedSent,reportedReceived` per day. */
    fun encode(s: UsageState): String {
        val head = "${s.installId.orEmpty()},${s.lastSentMs ?: ""},${s.lastFailedMs ?: ""}"
        val days = s.days.map { "${it.day},${it.sent},${it.received},${it.reportedSent},${it.reportedReceived}" }
        return (listOf(head) + days).joinToString("\n")
    }

    /** Unreadable parts are dropped. */
    fun decode(text: String?): UsageState {
        val lines = text?.lines() ?: return UsageState()
        val head = lines.first().split(',')
        if (head.size != 3) return UsageState()
        val days = lines.drop(1).mapNotNull { line ->
            val f = line.split(',')
            if (f.size != 5) return@mapNotNull null
            val day = f[0].toLongOrNull() ?: return@mapNotNull null
            val n = f.drop(1).map { it.toIntOrNull() ?: return@mapNotNull null }
            UsageDay(day, n[0], n[1], n[2], n[3])
        }
        return UsageState(head[0].ifEmpty { null }, days, head[1].toLongOrNull(), head[2].toLongOrNull())
    }
}
