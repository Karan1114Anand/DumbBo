package com.dumbbo.domain

/** Walkman only follows Spotify; every other media session is ignored. */
object SpotifyFilter {
    val PACKAGES = setOf("com.spotify.music", "com.spotify.lite")

    data class Candidate(val packageName: String, val isPlaying: Boolean)

    fun isSpotify(pkg: String?): Boolean = pkg != null && pkg in PACKAGES

    /** A playing Spotify session first, otherwise the first Spotify session, else null. */
    fun pick(candidates: List<Candidate>): Candidate? {
        val spotify = candidates.filter { isSpotify(it.packageName) }
        return spotify.firstOrNull { it.isPlaying } ?: spotify.firstOrNull()
    }
}
