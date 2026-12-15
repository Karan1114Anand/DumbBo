package com.dumbbo.ui.widgets

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import androidx.compose.ui.graphics.toArgb
import com.dumbbo.R
import com.dumbbo.ui.theme.AppTheme
import com.dumbbo.ui.theme.paletteFor

/** Theme colours as ARGB ints, taken from the same [paletteFor] the Compose UI uses. */
class WidgetPalette(val background: Int, val ink: Int) {
    companion object {
        fun of(theme: AppTheme): WidgetPalette {
            val p = paletteFor(theme)
            return WidgetPalette(p.background.toArgb(), p.ink.toArgb())
        }
    }
}

/**
 * Drawing kit for one widget bitmap. [u] is "one dp of the launcher layout" in bitmap pixels, so every size below is
 * written in the launcher's dp and scales with the widget. Black-and-white chrome only: [ink] on [bg].
 */
class Kit(context: Context, val w: Int, val h: Int, val u: Float, pal: WidgetPalette) {
    val bmp: Bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    val c = Canvas(bmp)
    val ink = pal.ink
    val bg = pal.background
    private val regular: Typeface = runCatching { context.resources.getFont(R.font.jetbrains_mono_regular) }.getOrDefault(Typeface.MONOSPACE)
    private val medium: Typeface = runCatching { context.resources.getFont(R.font.jetbrains_mono_medium) }.getOrDefault(Typeface.MONOSPACE)

    init { c.drawColor(bg) }

    /** A 1dp line is never thinner than one pixel. */
    fun px(dp: Float): Float = dp * u
    val line: Float get() = maxOf(1f, u)

    fun strokePaint(dp: Float = 1f, color: Int = ink) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; this.color = color; strokeWidth = maxOf(1f, dp * u)
    }

    fun fillPaint(color: Int = ink) = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL; this.color = color }

    fun textPaint(sizeDp: Float, mediumWeight: Boolean = false, fake: Boolean = false, align: Paint.Align = Paint.Align.LEFT) =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = ink; textSize = sizeDp * u; typeface = if (mediumWeight) medium else regular
            isFakeBoldText = fake; textAlign = align
        }

    /** Baseline that centres [p]'s text vertically in a line box starting at [top] and [lineH] tall. */
    fun baseline(p: Paint, top: Float, lineH: Float): Float {
        val m = p.fontMetrics
        return top + (lineH - (m.descent - m.ascent)) / 2f - m.ascent
    }

    /** Text cut with an ellipsis when it does not fit [maxW]. */
    fun fit(text: String, p: Paint, maxW: Float): String {
        if (p.measureText(text) <= maxW) return text
        var n = text.length
        while (n > 1 && p.measureText(text.substring(0, n) + "…") > maxW) n--
        return text.substring(0, n) + "…"
    }

    /** Outline of [r] drawn inside it, like a Compose `border`. */
    fun borderInside(r: RectF, dp: Float = 1f, rx: Float = 0f) {
        val p = strokePaint(dp)
        val half = p.strokeWidth / 2f
        val rr = RectF(r.left + half, r.top + half, r.right - half, r.bottom - half)
        if (rx > 0f) c.drawRoundRect(rr, rx, rx, p) else c.drawRect(rr, p)
    }
}
