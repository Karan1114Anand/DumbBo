package com.dumbbo.ui.moments.widget

import com.dumbbo.domain.moments.MomentVisibility
import com.dumbbo.ui.moments.MomentsLogic
import java.util.Locale

/** What the widget needs to know about a friend's Moment. No photo data: files are found by [id] in the app cache. */
data class WidgetMoment(val id: String, val nickname: String, val createdAtMillis: Long, val seen: Boolean)

/** What the widget shows. [Hidden] and [Empty]/[Off] contain no photo by construction. */
sealed interface WidgetState {
    data object Off : WidgetState
    data object Empty : WidgetState
    data class Photo(val moment: WidgetMoment) : WidgetState
    data class Hidden(val moment: WidgetMoment) : WidgetState
}

/** Pure helpers for the widget; the Canvas drawing lives in [WidgetBitmap]. */
object WidgetLogic {
    /** Long side limit of the widget bitmap (RemoteViews memory). */
    const val MAX_SIDE = 450
    const val DEFAULT_SIDE = 300

    /** Latest unseen friend Moment, else the latest seen one, else null. */
    fun choose(friendMoments: List<WidgetMoment>): WidgetMoment? =
        friendMoments.filter { !it.seen }.maxWithOrNull(newest)
            ?: friendMoments.maxWithOrNull(newest)

    private val newest = compareBy<WidgetMoment>({ it.createdAtMillis }, { it.id })

    /** Same lifetimes as MomentVisibility: unseen 7 days, seen 24 hours. A widget that was not refreshed must not outlive them. */
    fun isExpired(m: WidgetMoment, nowMillis: Long): Boolean {
        val age = maxOf(0L, nowMillis - m.createdAtMillis)
        return age >= if (m.seen) MomentVisibility.SEEN_TTL_MILLIS else MomentVisibility.UNSEEN_TTL_MILLIS
    }

    /** [moment] null or expired: empty. [showPhoto] false: a text-only frame that never touches a photo. */
    fun stateFor(enabled: Boolean, moment: WidgetMoment?, showPhoto: Boolean, nowMillis: Long): WidgetState = when {
        !enabled -> WidgetState.Off
        moment == null || isExpired(moment, nowMillis) -> WidgetState.Empty
        showPhoto -> WidgetState.Photo(moment)
        else -> WidgetState.Hidden(moment)
    }

    /** A photo that cannot be read (cache purged, file deleted) degrades to the text frame instead of failing. */
    fun withFiles(state: WidgetState, filesPresent: Boolean): WidgetState =
        if (state is WidgetState.Photo && !filesPresent) WidgetState.Hidden(state.moment) else state

    fun nickname(m: WidgetMoment): String = m.nickname.ifBlank { "FRIEND" }.uppercase(Locale.ROOT)

    /** `ANU · 2H` on a photo polaroid. */
    fun caption(m: WidgetMoment, nowMillis: Long): String = MomentsLogic.caption(m.nickname, nowMillis - m.createdAtMillis)

    /** `ANU · NEW` for an unseen Moment, `ANU` once seen. Nickname only, never anything about the photo. */
    fun hiddenText(m: WidgetMoment): String = if (m.seen) nickname(m) else "${nickname(m)} · NEW"

    /** Scales to at most [maxSide] on the long side, keeping the aspect; bad input falls back to a square. */
    fun clampSize(widthPx: Int, heightPx: Int, maxSide: Int = MAX_SIDE): Pair<Int, Int> {
        if (widthPx <= 0 || heightPx <= 0) return DEFAULT_SIDE.coerceAtMost(maxSide) to DEFAULT_SIDE.coerceAtMost(maxSide)
        val long = maxOf(widthPx, heightPx)
        if (long <= maxSide) return widthPx to heightPx
        val f = maxSide.toDouble() / long
        return maxOf(1, Math.round(widthPx * f).toInt()) to maxOf(1, Math.round(heightPx * f).toInt())
    }

    fun bitmapBytes(w: Int, h: Int): Long = w.toLong() * h * 4

    /** Pixel layout of the camera widget bitmap (instant-camera body, slit, emerging polaroid, shutter). Pure floats. */
    data class CamLayout(
        val u: Float, val bodyL: Float, val bodyT: Float, val bodyR: Float, val bodyB: Float,
        val lensCx: Float, val lensCy: Float, val lensR: Float,
        val slitL: Float, val slitT: Float, val slitR: Float, val slitB: Float,
        val polL: Float, val polT: Float, val polR: Float, val polB: Float,
        val photoL: Float, val photoT: Float, val photoR: Float, val photoB: Float,
        val shutterCx: Float, val shutterCy: Float, val shutterR: Float,
        val showBars: Boolean,
    )

    /** One layout for every size: a 150dp design scaled to the smaller side; the polaroid takes the room under the slit. */
    fun camLayout(w: Int, h: Int): CamLayout {
        val wf = w.toFloat(); val hf = h.toFloat()
        val u = maxOf(0.2f, minOf(wf, hf) / 150f)
        val bodyT = 6f * u
        val bodyR = wf - 6f * u
        val pad = 10f * u
        val lensD = minOf(30f * u, 0.22f * (hf - bodyT))
        val lensCx = bodyR - pad - lensD / 2f
        val lensCy = bodyT + pad + lensD / 2f
        val slitT = bodyT + pad + lensD + 5f * u
        val slitB = slitT + 8f * u
        val slitL = pad
        val slitR = maxOf(slitL + 1f, bodyR - pad)
        val polB = hf - 8f * u
        val polT = slitT + 4f * u
        val ph = maxOf(1f, polB - polT)
        val pw = minOf(slitR - slitL - 4f * u, ph * 0.86f).coerceAtLeast(1f)
        val cx = (slitL + slitR) / 2f
        val strip = minOf(maxOf(14f * u, minOf(26f * u, 0.22f * ph)), ph / 2f)
        val photoT = polT + 6f * u
        val photoB = maxOf(photoT + 1f, polB - strip)
        val r = 13f * u
        return CamLayout(
            u, 0f, bodyT, bodyR, hf,
            lensCx, lensCy, lensD / 2f,
            slitL, slitT, slitR, slitB,
            cx - pw / 2f, polT, cx + pw / 2f, polB,
            cx - pw / 2f + 5f * u, photoT, cx + pw / 2f - 5f * u, photoB,
            bodyR - 8f * u - r, hf - 8f * u - r, r,
            showBars = wf >= 110f * u,
        )
    }
}
