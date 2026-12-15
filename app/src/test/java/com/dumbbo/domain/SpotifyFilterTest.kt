package com.dumbbo.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SpotifyFilterTest {
    private val spotifyPlaying = SpotifyFilter.Candidate("com.spotify.music", isPlaying = true)
    private val spotifyPaused = SpotifyFilter.Candidate("com.spotify.lite", isPlaying = false)
    private val other = SpotifyFilter.Candidate("org.example.player", isPlaying = true)

    @Test fun isSpotify_music_true() = assertTrue(SpotifyFilter.isSpotify("com.spotify.music"))

    @Test fun isSpotify_lite_true() = assertTrue(SpotifyFilter.isSpotify("com.spotify.lite"))

    @Test fun isSpotify_other_false() = assertFalse(SpotifyFilter.isSpotify("org.example.player"))

    @Test fun isSpotify_null_false() = assertFalse(SpotifyFilter.isSpotify(null))

    @Test fun pick_prefersPlayingSpotify() {
        val pausedFirst = SpotifyFilter.Candidate("com.spotify.lite", isPlaying = false)
        assertEquals(spotifyPlaying, SpotifyFilter.pick(listOf(pausedFirst, spotifyPlaying)))
    }

    @Test fun pick_ignoresNonSpotify() {
        assertEquals(spotifyPaused, SpotifyFilter.pick(listOf(other, spotifyPaused)))
    }

    @Test fun pick_noSpotify_null() {
        assertNull(SpotifyFilter.pick(listOf(other)))
        assertNull(SpotifyFilter.pick(emptyList()))
    }

    @Test fun pick_pausedSpotifyOverNothing() {
        assertEquals(spotifyPaused, SpotifyFilter.pick(listOf(spotifyPaused)))
    }
}
