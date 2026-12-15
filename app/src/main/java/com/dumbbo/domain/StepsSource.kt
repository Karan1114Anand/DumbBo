package com.dumbbo.domain

import java.time.ZonedDateTime

sealed interface StepsResult {
    data class Count(val steps: Long) : StepsResult
    data object NeedsPermission : StepsResult
    data object Unavailable : StepsResult
    data object Failed : StepsResult
}

interface StepsSource {
    /** Steps from local midnight to [now]. Never throws. */
    suspend fun today(now: ZonedDateTime): StepsResult

    /** The runtime permission string a caller must request before [today] can return a count. */
    fun permission(): String
}
