package com.dumbbo.ui.moments

import com.dumbbo.data.moments.AuthOutcome
import com.dumbbo.data.moments.HttpResult
import com.dumbbo.data.moments.RequestResult
import com.dumbbo.data.moments.SocialError
import com.dumbbo.data.moments.socialError
import com.dumbbo.domain.moments.Audience

/** Pure helpers for the Friends screen. */
object FriendsLogic {
    fun capText(count: Int): String = "FRIENDS $count/${Audience.MAX_FRIENDS}"

    fun atCap(count: Int): Boolean = !Audience.canAdd(count)

    fun toggle(set: Set<String>, id: String): Set<String> = if (id in set) set - id else set + id

    /** Null when the action worked and there is nothing to add to the screen. */
    fun errorMessage(r: HttpResult<*>): String? {
        if (r is HttpResult.Ok) return null
        return when (r.socialError()) {
            SocialError.FRIEND_LIMIT -> "FRIEND LIMIT REACHED (${Audience.MAX_FRIENDS})"
            SocialError.GROUP_FULL -> "GROUP IS FULL"
            SocialError.GROUP_LIMIT -> "TOO MANY GROUPS"
            SocialError.NOT_FRIEND -> "YOU CAN ONLY ADD YOUR FRIENDS"
            SocialError.RATE_LIMITED -> "TOO MANY TRIES - WAIT A BIT"
            SocialError.USERNAME_TAKEN -> "USERNAME IS TAKEN"
            null -> when (r) {
                HttpResult.NetworkError -> "NO CONNECTION"
                HttpResult.SessionLost -> "SIGNED OUT - SIGN IN AGAIN"
                else -> "COULD NOT DO THAT - TRY AGAIN"
            }
        }
    }

    fun requestMessage(r: HttpResult<RequestResult>): String = when (r) {
        is HttpResult.Ok -> when (r.value) {
            RequestResult.SENT -> "REQUEST SENT"
            RequestResult.ACCEPTED -> "YOU ARE NOW FRIENDS"
            RequestResult.FRIENDS -> "ALREADY FRIENDS"
        }
        else -> errorMessage(r).orEmpty()
    }

    fun authMessage(o: AuthOutcome): String? = when (o) {
        AuthOutcome.SignedIn -> null
        AuthOutcome.CodeSent -> "CODE SENT - CHECK YOUR EMAIL"
        AuthOutcome.InvalidInput -> "ENTER A VALID EMAIL"
        AuthOutcome.WeakPassword -> "PASSWORD NEEDS 8 CHARACTERS OR MORE"
        AuthOutcome.WrongCredentials -> "WRONG EMAIL OR PASSWORD"
        AuthOutcome.EmailNotConfirmed -> "EMAIL NOT VERIFIED - ENTER THE CODE"
        AuthOutcome.EmailTaken -> "EMAIL ALREADY REGISTERED - SIGN IN"
        AuthOutcome.BadCode -> "WRONG OR EXPIRED CODE"
        AuthOutcome.RateLimited -> "TOO MANY TRIES - WAIT A BIT"
        is AuthOutcome.Failed -> if (o.reason === HttpResult.NetworkError) "NO CONNECTION" else "COULD NOT SIGN IN - TRY AGAIN"
    }
}
