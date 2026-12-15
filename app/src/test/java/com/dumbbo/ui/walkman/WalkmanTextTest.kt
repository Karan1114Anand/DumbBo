package com.dumbbo.ui.walkman

import com.dumbbo.domain.NowPlaying
import com.dumbbo.domain.WalkmanState
import org.junit.Assert.assertEquals
import org.junit.Test

class WalkmanTextTest {
    private fun active(title: String) = WalkmanState.Active(
        NowPlaying(title, "A", 1000, 0, 0, 1f, true, true, true, true),
    )

    @Test fun noAccess() = assertEquals("WALKMAN NEEDS NOTIFICATION ACCESS", walkmanHeadline(WalkmanState.NoAccess))
    @Test fun idle() = assertEquals("NOTHING PLAYING", walkmanHeadline(WalkmanState.Idle))
    @Test fun active_uppercasesTitle() = assertEquals("RETROGRADE", walkmanHeadline(active("Retrograde")))
    @Test fun active_emptyTitle_isUnknown() = assertEquals("UNKNOWN", walkmanHeadline(active("  ")))

    private fun playing(title: String, isPlaying: Boolean, artist: String = "A") = WalkmanState.Active(
        NowPlaying(title, artist, 1000, 0, 0, 1f, isPlaying, true, true, true),
    )

    @Test fun mini_idle() = assertEquals(listOf("WALKMAN", "NOTHING PLAYING"), miniCassetteLines(WalkmanState.Idle))
    @Test fun mini_noAccess() = assertEquals(listOf("WALKMAN", "TAP TO SET UP"), miniCassetteLines(WalkmanState.NoAccess))
    @Test fun mini_paused_showsTitle() = assertEquals(listOf("X - A"), miniCassetteLines(playing("x", false)))
    @Test fun mini_playing() = assertEquals(listOf("RETROGRADE - MONO"), miniCassetteLines(playing(" Retrograde ", true, "Mono")))
    @Test fun mini_playingBlankTitle() = assertEquals(listOf("UNKNOWN - A"), miniCassetteLines(playing("", true)))
    @Test fun compact_idle() = assertEquals("WALKMAN · NOTHING PLAYING", miniCassetteCompactText(miniCassetteLines(WalkmanState.Idle)))
    @Test fun compact_playing() = assertEquals("RETROGRADE - MONO", miniCassetteCompactText(miniCassetteLines(playing("Retrograde", true, "mono"))))

    @Test fun titleArtist_uppercasesAndTrims() = assertEquals("RETROGRADE - MONO", titleArtistLine("  Retrograde ", " Mono  "))
    @Test fun titleArtist_blankArtist_isTitleOnly() = assertEquals("RETROGRADE", titleArtistLine("Retrograde", "  "))
    @Test fun titleArtist_emptyArtist_isTitleOnly() = assertEquals("RETROGRADE", titleArtistLine("Retrograde", ""))
    @Test fun titleArtist_blankTitle_isUnknown() = assertEquals("UNKNOWN - MONO", titleArtistLine(" ", "Mono"))
    @Test fun titleArtist_bothBlank_isUnknown() = assertEquals("UNKNOWN", titleArtistLine("", ""))

    private fun np(canPrevious: Boolean, canNext: Boolean, canSeek: Boolean) =
        NowPlaying("T", "A", 1000, 0, 0, 1f, true, canPrevious, canNext, canSeek)

    @Test fun rewind_noTrack_isNone() = assertEquals(MiniAction.NONE, miniRewindAction(null))
    @Test fun rewind_previous() = assertEquals(MiniAction.PREVIOUS, miniRewindAction(np(true, false, true)))
    @Test fun rewind_fallsBackToSeek() = assertEquals(MiniAction.BACK_15, miniRewindAction(np(false, true, true)))
    @Test fun rewind_neither_isNone() = assertEquals(MiniAction.NONE, miniRewindAction(np(false, true, false)))
    @Test fun forward_noTrack_isNone() = assertEquals(MiniAction.NONE, miniForwardAction(null))
    @Test fun forward_next() = assertEquals(MiniAction.NEXT, miniForwardAction(np(false, true, true)))
    @Test fun forward_fallsBackToSeek() = assertEquals(MiniAction.FORWARD_15, miniForwardAction(np(true, false, true)))
    @Test fun forward_neither_isNone() = assertEquals(MiniAction.NONE, miniForwardAction(np(true, false, false)))

    @Test fun playerCall_mapping() {
        assertEquals(PlayerCall.Previous, playerCallFor(MiniAction.PREVIOUS))
        assertEquals(PlayerCall.Next, playerCallFor(MiniAction.NEXT))
        assertEquals(PlayerCall.SeekBy(-15_000L), playerCallFor(MiniAction.BACK_15))
        assertEquals(PlayerCall.SeekBy(15_000L), playerCallFor(MiniAction.FORWARD_15))
        assertEquals(null, playerCallFor(MiniAction.NONE))
    }
}
