package com.dumbbo.ui.walkman

import com.dumbbo.domain.NowPlaying
import com.dumbbo.domain.WalkmanState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CassetteLabelTest {
    private fun active(t: String, a: String) = WalkmanState.Active(NowPlaying(t, a, 1000, 0, 0, 1f, true, true, true, true))

    @Test fun active_keepsCase_sideA() = assertEquals(CassetteLabel("Retrograde", "Mono", "A"), cassetteLabel(active(" Retrograde ", " Mono ")))
    @Test fun blankTitle_unknown() = assertEquals("Unknown", cassetteLabel(active("  ", "x")).title)
    @Test fun idle() = assertEquals(CassetteLabel("Walkman", "nothing playing"), cassetteLabel(WalkmanState.Idle))
    @Test fun noAccess() = assertEquals("tap to set up", cassetteLabel(WalkmanState.NoAccess).artist)
    @Test fun widgetStrings() = assertEquals(CassetteLabel("Unknown", ""), cassetteLabel("", " "))

    @Test fun tallSticker_writesTitleAndArtist() {
        val l = Sticker.layout(200f, 40f)
        assertTrue(l.showText && l.showMark)
        assertNotNull(l.artistSize)
        assertTrue(l.artistSize!! < l.titleSize)
        assertTrue(l.titleBase < l.artistBase && l.ruleY > l.titleBase)
        assertTrue(l.textX + l.textMaxW < l.markCx - l.markR)
    }
    @Test fun shortSticker_titleOnly() = assertNull(Sticker.layout(200f, 16f).artistSize)
    @Test fun tinySticker_noText() = assertFalse(Sticker.layout(100f, 8f).showText)
    @Test fun narrowSticker_noMark() = assertFalse(Sticker.layout(60f, 40f).showMark)
}
