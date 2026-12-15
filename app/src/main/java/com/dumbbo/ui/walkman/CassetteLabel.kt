package com.dumbbo.ui.walkman

import com.dumbbo.domain.WalkmanState

/** What is "written" on the cassette sticker: title on the label line, artist smaller below, and the tape side. */
data class CassetteLabel(val title: String, val artist: String, val side: String = "A")

/** Handwritten text keeps its own case (trimmed); a blank title reads `Unknown`. Idle and no-access states say what to do. */
fun cassetteLabel(state: WalkmanState): CassetteLabel = when (state) {
    WalkmanState.NoAccess -> CassetteLabel("Walkman", "tap to set up")
    WalkmanState.Idle -> CassetteLabel("Walkman", "nothing playing")
    is WalkmanState.Active -> CassetteLabel(
        state.nowPlaying.title.trim().ifEmpty { "Unknown" }, state.nowPlaying.artist.trim(),
    )
}

/** Same thing from the widget's cached strings. */
fun cassetteLabel(title: String, artist: String): CassetteLabel = CassetteLabel(title.trim().ifEmpty { "Unknown" }, artist.trim())

/** Where the writing goes inside a sticker of [w] x [h] pixels (origin at the sticker's top-left). */
data class StickerLayout(
    val showText: Boolean, val titleSize: Float, val titleBase: Float, val ruleY: Float,
    val artistSize: Float?, val artistBase: Float, val textX: Float, val textMaxW: Float,
    val markCx: Float, val markCy: Float, val markR: Float, val showMark: Boolean,
)

object Sticker {
    /** Artist line needs this much height; below it only the title is written. */
    const val MIN_ARTIST_H = 20f
    const val MIN_TEXT_PX = 6f

    fun layout(w: Float, h: Float): StickerLayout {
        val two = h >= MIN_ARTIST_H
        val markR = h * 0.17f
        val showMark = h >= 14f && w >= 5f * h
        val markCx = w - h * 0.28f
        val textX = h * 0.18f
        val right = if (showMark) markCx - markR - h * 0.12f else w - h * 0.18f
        val titleSize = if (two) h * 0.36f else h * 0.62f
        val show = titleSize >= MIN_TEXT_PX && right - textX > 0f
        return StickerLayout(
            show, titleSize, if (two) h * 0.50f else h * 0.70f, (if (two) h * 0.57f else h * 0.80f),
            if (two) h * 0.24f else null, h * 0.87f, textX, maxOf(0f, right - textX),
            markCx, h / 2f, markR, showMark,
        )
    }
}
