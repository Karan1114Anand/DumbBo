package com.dumbbo.ui.moments.widget

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import kotlin.math.sqrt

/**
 * Draws the Moments widget as ONE bitmap: the instant camera of the Moments page (body, INSTANT label, level bars, lens,
 * photo slit, shutter, film perforations) with the latest Moment's polaroid coming out of the slit. Black and white
 * chrome in the theme palette ([ink] on [bg]), photos in colour. The caller recycles the inputs.
 */
object WidgetBitmap {
    private fun paint(color: Int, style: Paint.Style = Paint.Style.FILL, stroke: Float = 0f) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color = color; this.style = style; strokeWidth = stroke
    }

    private fun textPaint(sizePx: Float, color: Int, align: Paint.Align = Paint.Align.LEFT) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color = color; textSize = maxOf(8f, sizePx); typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD); textAlign = align
    }

    /** Text that does not fit is cut with an ellipsis instead of overflowing. */
    private fun fit(text: String, p: Paint, maxW: Float): String {
        if (maxW <= 0f) return ""
        if (p.measureText(text) <= maxW) return text
        var n = text.length
        while (n > 1 && p.measureText(text.substring(0, n) + "…") > maxW) n--
        return text.substring(0, n) + "…"
    }

    /** [width]/[height] are used as given (the caller clamps them with [WidgetLogic.clampSize]). */
    fun render(
        rear: Bitmap?, selfie: Bitmap?, nickname: String, ago: String, width: Int, height: Int, isNew: Boolean = false,
        bg: Int = Color.WHITE, ink: Int = Color.BLACK,
    ): Bitmap = camera(width, height, bg, ink, "${nickname.uppercase()} · $ago", isNew) { c, photo, l ->
        if (rear != null) drawCropped(c, rear, photo)
        if (selfie != null) {
            val side = minOf(photo.width(), photo.height()) * 0.32f
            val m = 3f * l.u
            val inset = RectF(photo.left + m, photo.bottom - m - side, photo.left + m + side, photo.bottom - m)
            drawCropped(c, selfie, inset)
            c.drawRect(inset, paint(bg, Paint.Style.STROKE, maxOf(2f, l.u * 2f)))
            c.drawRect(inset, paint(ink, Paint.Style.STROKE, maxOf(1f, l.u)))
        }
    }

    /** The text-only frame: hidden-photo state, empty state and Moments-off. Never reads a photo. */
    fun renderText(
        primary: String, secondary: String?, width: Int, height: Int, bg: Int = Color.WHITE, ink: Int = Color.BLACK,
    ): Bitmap = camera(width, height, bg, ink, secondary, false) { c, photo, l ->
        val big = textPaint(l.u * 11f, ink, Paint.Align.CENTER)
        c.drawText(fit(primary, big, photo.width() - 4f * l.u), photo.centerX(), photo.centerY() + big.textSize / 3f, big)
    }

    private fun camera(
        width: Int, height: Int, bg: Int, ink: Int, caption: String?, isNew: Boolean,
        content: (Canvas, RectF, WidgetLogic.CamLayout) -> Unit,
    ): Bitmap {
        val out = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        c.drawColor(bg)
        val l = WidgetLogic.camLayout(width, height)
        val u = l.u
        val sw = maxOf(1f, u)
        val half = sw / 2f
        val thin = paint(ink, Paint.Style.STROKE, sw)
        val solid = paint(ink)

        // Body outline, top buttons (the last solid) and ribbed dial.
        val bodyW = l.bodyR
        c.drawRoundRect(RectF(l.bodyL + half, l.bodyT + half, l.bodyR - half, l.bodyB - half), 12f * u, 12f * u, thin)
        val bt = 6f * u
        c.drawRoundRect(RectF(bodyW * 0.08f, half, bodyW * 0.16f, bt), 1.5f * u, 1.5f * u, thin)
        c.drawRoundRect(RectF(bodyW * 0.20f, half, bodyW * 0.28f, bt), 1.5f * u, 1.5f * u, thin)
        c.drawRoundRect(RectF(bodyW * 0.32f, half, bodyW * 0.44f, bt), 1.5f * u, 1.5f * u, solid)
        val dialW = 6f * u - half
        val dialH = minOf(44f * u, (l.bodyB - l.bodyT) * 0.3f)
        val dialTop = l.bodyT + minOf(56f * u, (l.bodyB - l.bodyT) * 0.2f)
        c.drawArc(RectF(bodyW - dialW, dialTop, bodyW + dialW, dialTop + dialH), -90f, 180f, false, thin)
        val cyD = dialTop + dialH / 2f
        var ry = dialTop + 3f * u
        while (ry < dialTop + dialH - 1.5f * u) {
            val t = (ry - cyD) / (dialH / 2f)
            c.drawLine(bodyW - half, ry, bodyW + dialW * sqrt((1f - t * t).coerceAtLeast(0f)), ry, thin)
            ry += 3f * u
        }

        // INSTANT label, level bars, lens.
        val pad = 10f * u
        val labelP = textPaint(8f * u, ink)
        val rowTop = l.bodyT + pad
        val label = fit("INSTANT", labelP, maxOf(0f, l.lensCx - l.lensR - pad - 4f * u))
        c.drawText(label, pad, rowTop + labelP.textSize * 0.85f, labelP)
        if (l.showBars && label == "INSTANT") {
            val bx = pad + labelP.measureText("INSTANT") + 8f * u
            if (bx + 18f * u < l.lensCx - l.lensR - 4f * u) {
                val bw = maxOf(1f, 1.5f * u)
                val gap = (18f * u - 5 * bw) / 4f
                val base = rowTop + labelP.textSize * 0.85f
                for (i in 0 until 5) {
                    val bh = 7f * u * (i + 1) / 5f
                    c.drawRect(bx + i * (bw + gap), base - bh, bx + i * (bw + gap) + bw, base, solid)
                }
            }
        }
        c.drawCircle(l.lensCx, l.lensCy, l.lensR - half, thin)
        c.drawCircle(l.lensCx, l.lensCy, l.lensR / 2f, thin)

        // The polaroid, then the slit over its top edge so it comes out of the slit.
        val pol = RectF(l.polL, l.polT, l.polR, l.polB)
        c.drawRect(pol, paint(bg))
        val photo = RectF(l.photoL, l.photoT, l.photoR, l.photoB)
        if (photo.width() > 2f && photo.height() > 2f) {
            c.save(); c.clipRect(photo)
            c.drawRect(photo, paint(bg))
            content(c, photo, l)
            if (isNew) {
                val tp = textPaint(7f * u, bg)
                val tw = tp.measureText("NEW") + 6f * u
                val r = RectF(photo.left + 2f * u, photo.top + 2f * u, photo.left + 2f * u + tw, photo.top + 2f * u + tp.textSize + 3f * u)
                c.drawRect(r, solid)
                c.drawText("NEW", r.left + 3f * u, r.bottom - 1.5f * u - tp.descent(), tp)
            }
            c.restore()
            c.drawRect(photo, thin)
        }
        c.drawRect(RectF(pol.left + half, pol.top, pol.right - half, pol.bottom - half), thin)
        c.drawRoundRect(RectF(l.slitL, l.slitT, l.slitR, l.slitB), 4f * u, 4f * u, paint(ink))

        // Caption on the polaroid's bottom strip, left of the shutter.
        if (caption != null && l.photoB < l.polB - 2f) {
            val cp = textPaint(7.5f * u, ink)
            val maxW = minOf(l.polR - 4f * u, l.shutterCx - l.shutterR - 3f * u) - (l.polL + 5f * u)
            val stripMid = (l.photoB + l.polB) / 2f
            c.drawText(fit(caption, cp, maxW), l.polL + 5f * u, stripMid + cp.textSize / 3f, cp)
        }

        // Shutter: outer circle and inner ring (the POST target), over the body corner.
        c.drawCircle(l.shutterCx, l.shutterCy, l.shutterR, paint(bg))
        c.drawCircle(l.shutterCx, l.shutterCy, l.shutterR - half, thin)
        c.drawCircle(l.shutterCx, l.shutterCy, l.shutterR - 3.5f * u, thin)
        val pp = textPaint(l.shutterR * 0.5f, ink, Paint.Align.CENTER)
        if (l.shutterR >= 9f) c.drawText("POST", l.shutterCx, l.shutterCy + pp.textSize / 3f, pp)

        // Film perforations along the bottom edge of the body, between the polaroid and the shutter.
        val ph = 3f * u
        var fx = l.bodyL + 12f * u
        val fy = l.bodyB - 4.5f * u - ph
        while (fx + ph < l.shutterCx - l.shutterR - 3f * u && fy > l.polB) { c.drawRect(fx, fy, fx + ph, fy + ph, thin); fx += ph * 2f }
        return out
    }

    /** Centre-crop [src] into [dst]. */
    private fun drawCropped(c: Canvas, src: Bitmap, dst: RectF) {
        val dr = dst.width() / dst.height()
        val sr = src.width.toFloat() / src.height
        val rect = if (sr > dr) {
            val w = (src.height * dr).toInt()
            Rect((src.width - w) / 2, 0, (src.width + w) / 2, src.height)
        } else {
            val h = (src.width / dr).toInt()
            Rect(0, (src.height - h) / 2, src.width, (src.height + h) / 2)
        }
        c.drawBitmap(src, rect, dst, Paint(Paint.FILTER_BITMAP_FLAG))
    }
}
