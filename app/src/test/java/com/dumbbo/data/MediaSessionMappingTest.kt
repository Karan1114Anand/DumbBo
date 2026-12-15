package com.dumbbo.data

import android.media.session.PlaybackState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MediaSessionMappingTest {
    private fun np(
        state: Int = PlaybackState.STATE_PLAYING,
        actions: Long = 0L,
        duration: Long = 1000L,
        title: CharSequence? = "T",
        artist: CharSequence? = "A",
        speed: Float = 1f,
    ) = toNowPlaying(title, artist, duration, 10L, 20L, speed, state, actions)

    @Test fun playing_isPlaying() = assertTrue(isPlayingState(PlaybackState.STATE_PLAYING, 1f))
    @Test fun buffering_withSpeed_isPlaying() = assertTrue(isPlayingState(PlaybackState.STATE_BUFFERING, 1f))
    @Test fun paused_notPlaying() = assertFalse(isPlayingState(PlaybackState.STATE_PAUSED, 1f))
    @Test fun stopped_notPlaying() = assertFalse(isPlayingState(PlaybackState.STATE_STOPPED, 1f))
    @Test fun error_notPlaying() {
        assertFalse(isPlayingState(PlaybackState.STATE_ERROR, 1f))
        assertFalse(isPlayingState(PlaybackState.STATE_NONE, 1f))
    }

    @Test fun missingTitle_becomesEmptyOrUnknown() {
        val n = np(title = null, artist = null)
        assertEquals("UNKNOWN", n.title)
        assertEquals("", n.artist)
    }

    @Test fun durationMinus1_kept_asUnknown() = assertEquals(-1L, np(duration = -1L).durationMs)

    @Test fun canNext_fromActionsBit() {
        assertTrue(np(actions = PlaybackState.ACTION_SKIP_TO_NEXT).canNext)
        assertFalse(np(actions = 0L).canNext)
    }

    @Test fun canSeek_fromActionsBit() {
        assertTrue(np(actions = PlaybackState.ACTION_SEEK_TO).canSeek)
        assertFalse(np(actions = PlaybackState.ACTION_SKIP_TO_NEXT).canSeek)
    }

    @Test fun buffering_atSpeedZero_notPlaying() = assertFalse(isPlayingState(PlaybackState.STATE_BUFFERING, 0f))
    @Test fun durationZero_becomesUnknown() = assertEquals(-1L, np(duration = 0L).durationMs)
    @Test fun normalizeDuration_keepsPositive() = assertEquals(5000L, normalizeDuration(5000L))
    @Test fun clampSeek_clamps() {
        assertEquals(0L, clampSeek(-5L, 1000L))
        assertEquals(1000L, clampSeek(5000L, 1000L))
        assertEquals(5000L, clampSeek(5000L, -1L))
    }

    @Test fun artKey_sameTrackSameKey() =
        assertEquals(artKey("T", "A", 1000L, 64, 64), artKey("T".toString(), "A", 1000L, 64, 64))

    @Test fun artKey_differsByTrackOrSize() {
        assertFalse(artKey("T", "A", 1000L, 64, 64) == artKey("U", "A", 1000L, 64, 64))
        assertFalse(artKey("T", "A", 1000L, 64, 64) == artKey("T", "A", 1000L, 128, 128))
    }
}
