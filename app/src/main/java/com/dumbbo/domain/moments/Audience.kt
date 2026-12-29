package com.dumbbo.domain.moments

enum class AudienceKind { ALL, CLOSE, CUSTOM }

object Audience {
    const val MAX_FRIENDS = 25

    /** Recipient friend ids in friends order; unknown custom ids are dropped. May be empty: the caller must refuse to send. */
    fun resolve(kind: AudienceKind, friends: List<Friend>, customIds: Set<String>): List<String> =
        when (kind) {
            AudienceKind.ALL -> friends
            AudienceKind.CLOSE -> friends.filter { it.close }
            AudienceKind.CUSTOM -> friends.filter { it.id in customIds }
        }.map { it.id }.distinct()

    /** Everyone in the group but the sender. */
    fun group(group: Group, me: String): List<String> = group.members.map { it.id }.filter { it != me }.distinct()

    fun canAdd(current: Int): Boolean = current < MAX_FRIENDS
}
