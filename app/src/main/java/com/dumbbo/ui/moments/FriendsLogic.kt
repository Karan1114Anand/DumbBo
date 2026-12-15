package com.dumbbo.ui.moments

import com.dumbbo.data.moments.AddOutcome
import com.dumbbo.domain.moments.Audience

/** Pure helpers for the Friends screen. */
object FriendsLogic {
    /** `ABCDE FGHIJ KL`: separators dropped, upper case, groups of 5. */
    fun groupCode(code: String): String =
        code.filter { !it.isWhitespace() && it != '-' }.uppercase().chunked(5).joinToString(" ")

    fun outcomeMessage(o: AddOutcome): String = when (o) {
        AddOutcome.Added -> "REQUEST SENT"
        AddOutcome.InvalidCode -> "NOT A VALID CODE"
        AddOutcome.IsMe -> "THAT IS YOUR OWN CODE"
        AddOutcome.CapReached -> "FRIEND LIMIT REACHED (${Audience.MAX_FRIENDS})"
        is AddOutcome.RequestFailed -> when (val s = MomentsLogic.stateText(o.reason)) {
            "COULD NOT LOAD - TRY AGAIN" -> "COULD NOT SEND - TRY AGAIN"
            else -> s
        }
    }

    fun capText(count: Int): String = "FRIENDS $count/${Audience.MAX_FRIENDS}"

    fun atCap(count: Int): Boolean = !Audience.canAdd(count)

    /** The nickname baked into the friend code: Settings.name, or `ME`. */
    fun codeNickname(name: String): String = name.trim().ifEmpty { "ME" }

    fun toggle(set: Set<String>, id: String): Set<String> = if (id in set) set - id else set + id
}
