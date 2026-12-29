package com.dumbbo.domain.moments

/**
 * [receivedAtMillis] = when this phone first fetched the Moment. [createdAtMillis] must be the SERVER time
 * (M7b): a sender-supplied future time would never expire.
 */
data class InboxMoment(
    val id: String,
    val senderId: String,
    val createdAtMillis: Long,
    val seenAtMillis: Long?,
    val receivedAtMillis: Long,
    val groupId: String? = null,
)

/** Spec section 6. Negative age (clock skew) counts as age 0. */
object MomentVisibility {
    const val SEEN_TTL_MILLIS = 24L * 60 * 60 * 1000
    const val UNSEEN_TTL_MILLIS = 7L * 24 * 60 * 60 * 1000

    /**
     * Whose Moments we fetch and keep: our own, a friend's direct one, or one sent to a group that we and the
     * sender are both still in. [groups] maps each of my group ids to its member ids.
     */
    fun allowedSender(
        senderId: String, groupId: String?, me: String, friendIds: Set<String>, groups: Map<String, Set<String>>,
    ): Boolean = when {
        senderId == me -> true
        groupId == null -> senderId in friendIds
        else -> senderId in groups[groupId].orEmpty()
    }

    /** Unseen first (oldest first), then seen (oldest first, newest last). */
    fun visible(all: List<InboxMoment>, nowMillis: Long): List<InboxMoment> {
        val v = all.filter { isVisible(it, all, nowMillis) }
        val (unseen, seen) = v.partition { it.seenAtMillis == null }
        val order = compareBy<InboxMoment>({ it.createdAtMillis }, { it.id })
        return unseen.sortedWith(order) + seen.sortedWith(order)
    }

    /** Ids no longer visible; the caller purges them locally. */
    fun expiredIds(all: List<InboxMoment>, nowMillis: Long): List<String> =
        all.filter { !isVisible(it, all, nowMillis) }.map { it.id }

    private fun isVisible(m: InboxMoment, all: List<InboxMoment>, now: Long): Boolean {
        val age = maxOf(0L, now - m.createdAtMillis)
        if (m.seenAtMillis == null) return age < UNSEEN_TTL_MILLIS
        if (age >= SEEN_TTL_MILLIS) return false
        return all.none { it.senderId == m.senderId && it.createdAtMillis > m.createdAtMillis && it.receivedAtMillis <= now }
    }
}
