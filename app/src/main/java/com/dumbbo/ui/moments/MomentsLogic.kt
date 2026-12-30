package com.dumbbo.ui.moments

import com.dumbbo.data.moments.HttpResult
import com.dumbbo.domain.moments.InboxMoment
import java.util.Locale

/** Pure helpers for the Moments page; ages come from server-time `createdAtMillis`. */
object MomentsLogic {
    private const val MIN = 60_000L
    private const val HOUR = 60 * MIN
    private const val DAY = 24 * HOUR

    /** `JUST NOW`, `5M`, `2H`, `1D`. Negative ages (clock skew) count as 0. */
    fun ageText(ageMs: Long): String {
        val a = maxOf(0L, ageMs)
        return when {
            a < MIN -> "JUST NOW"
            a < HOUR -> "${a / MIN}M"
            a < DAY -> "${a / HOUR}H"
            else -> "${a / DAY}D"
        }
    }

    /** Polaroid caption, e.g. `ANU · 2H`, or `ANU · TRIP · 2H` for a group Moment. */
    fun caption(nickname: String, ageMs: Long, group: String? = null): String =
        listOfNotNull(nickname.ifBlank { "FRIEND" }, group, ageText(ageMs)).joinToString(" · ").uppercase(Locale.ROOT)

    fun yourLastText(ageMs: Long): String {
        val t = ageText(ageMs)
        return if (t == "JUST NOW") "YOUR LAST: JUST NOW" else "YOUR LAST: $t AGO"
    }

    /** Moments from friends (own posts excluded). */
    fun others(all: List<InboxMoment>, ownIds: Set<String>): List<InboxMoment> = all.filter { it.id !in ownIds }

    fun lastOwn(all: List<InboxMoment>, ownIds: Set<String>): InboxMoment? =
        all.filter { it.id in ownIds }.maxByOrNull { it.createdAtMillis }

    /** Unseen oldest first, then seen oldest to latest (same rule as the repository). */
    fun displayOrder(all: List<InboxMoment>): List<InboxMoment> {
        val order = compareBy<InboxMoment>({ it.createdAtMillis }, { it.id })
        val (unseen, seen) = all.partition { it.seenAtMillis == null }
        return unseen.sortedWith(order) + seen.sortedWith(order)
    }

    /** First unseen, else the latest seen; 0 for an empty list. */
    fun startIndex(ordered: List<InboxMoment>): Int {
        val u = ordered.indexOfFirst { it.seenAtMillis == null }
        return if (u >= 0) u else (ordered.size - 1).coerceAtLeast(0)
    }

    /** Keeps the shown Moment when it still exists; otherwise the old index clamped to the list. */
    fun indexOfOrClamp(ordered: List<InboxMoment>, id: String?, oldIndex: Int): Int {
        if (ordered.isEmpty()) return 0
        val i = if (id == null) -1 else ordered.indexOfFirst { it.id == id }
        return if (i >= 0) i else oldIndex.coerceIn(0, ordered.size - 1)
    }

    fun anyUnseen(all: List<InboxMoment>, ownIds: Set<String>): Boolean =
        all.any { it.id !in ownIds && it.seenAtMillis == null }

    fun unseenByFriend(friendIds: List<String>, all: List<InboxMoment>, ownIds: Set<String>): Map<String, Boolean> {
        val unseenSenders = all.filter { it.id !in ownIds && it.seenAtMillis == null }.map { it.senderId }.toSet()
        return friendIds.associateWith { it in unseenSenders }
    }

    /**
     * Order of ids to page through: [previous] without vanished ids, then newly arrived ids in [current] order. Keeping
     * the order stable means marking a Moment seen does not shuffle the list under the viewer.
     */
    fun stableOrder(previous: List<String>, current: List<String>): List<String> {
        val now = current.toSet()
        val kept = previous.filter { it in now }
        return kept + current.filter { it !in kept }
    }

    const val PREVIEW_BOXES = 4

    /** The preview row: every id in [order], then empty boxes (null) up to [PREVIEW_BOXES]. */
    fun previewSlots(order: List<String>): List<String?> = order + List((PREVIEW_BOXES - order.size).coerceAtLeast(0)) { null }

    fun counter(index: Int, size: Int): String = if (size <= 0) "" else "${index + 1}/$size"

    fun stateText(r: HttpResult<*>): String = when (r) {
        HttpResult.NetworkError -> "NO CONNECTION"
        HttpResult.NotConfigured -> "NOT SIGNED IN"
        HttpResult.SessionLost -> "SIGN IN TO USE MOMENTS"
        else -> "COULD NOT LOAD - TRY AGAIN"
    }

    fun isSessionLost(r: HttpResult<*>): Boolean = r === HttpResult.SessionLost
}
