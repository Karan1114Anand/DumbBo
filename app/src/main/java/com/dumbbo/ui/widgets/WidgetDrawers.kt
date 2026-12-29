package com.dumbbo.ui.widgets

import com.dumbbo.domain.MascotCharacter
import com.dumbbo.ui.apps.drawableRes
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PathEffect
import android.graphics.DashPathEffect
import android.graphics.Rect
import android.graphics.RectF
import com.dumbbo.R
import com.dumbbo.domain.FillStyle
import com.dumbbo.domain.StepDots
import com.dumbbo.domain.StepsResult
import com.dumbbo.domain.Timeline
import com.dumbbo.ui.home.DotFont
import com.dumbbo.ui.home.stepsText
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.cos
import kotlin.math.sin

/** Reference layout sizes in the launcher's dp (what the Compose Home pages use). */
object WidgetRef {
    const val CLOCK_W = 320f
    const val CLOCK_H = 147f // dot clock 63 + 8 + date 21 + 12 + timeline 43
    const val STEPS_W = 320f
    const val STEPS_H = 36f
    const val SQUARE = 150f
    const val WALK_W = 320f
    const val WALK_H = 130f
}

private val TIME = DateTimeFormatter.ofPattern("HH:mm")
private val DATE = DateTimeFormatter.ofPattern("EEE, d MMM", Locale.ENGLISH)

/** Canvas ports of the Compose Home elements. Each draws the same geometry as its composable, in launcher dp scaled by [Kit.u]. */
object WidgetDrawers {

    /** Calm frame for a widget whose data does not exist in this mode. */
    fun placeholder(k: Kit, text: String) {
        k.borderInside(RectF(0f, 0f, k.w.toFloat(), k.h.toFloat()))
        val p = k.textPaint(12f, align = Paint.Align.CENTER)
        val shown = k.fit(text, p, k.w - k.px(16f))
        k.c.drawText(shown, k.w / 2f, k.baseline(p, 0f, k.h.toFloat()), p)
    }

    // ---- Clock + date + day timeline (ClockHeader, DayTimeline) ----

    fun clock(k: Kit, now: ZonedDateTime, timeline: Timeline, reminderDots: List<Float>, fill: FillStyle = FillStyle.SOLID) {
        val u = k.u
        val ox = (k.w - WidgetRef.CLOCK_W * u) / 2f
        val oy = (k.h - WidgetRef.CLOCK_H * u) / 2f
        val width = WidgetRef.CLOCK_W * u
        // Dot-matrix HH:mm, dot size 9dp.
        val text = now.format(TIME)
        val cell = 9f * u
        val cols = text.length * (DotFont.W + 1) - 1
        val dotX = ox + (width - cols * cell) / 2f
        val dotPaint = k.fillPaint()
        text.forEachIndexed { i, ch ->
            val g = DotFont.glyph(ch)
            for (row in 0 until DotFont.H) for (col in 0 until DotFont.W) {
                if (g[row][col] == '#') {
                    k.c.drawCircle(dotX + (i * (DotFont.W + 1) + col + 0.5f) * cell, oy + (row + 0.5f) * cell, cell * 0.42f, dotPaint)
                }
            }
        }
        // Date, titleMedium 16sp with 1sp letter spacing.
        var y = oy + 63f * u + 8f * u
        val dp = k.textPaint(16f, align = Paint.Align.CENTER).apply { letterSpacing = 1f / 16f }
        k.c.drawText(now.format(DATE).uppercase(Locale.ENGLISH), ox + width / 2f, k.baseline(dp, y, 21f * u), dp)
        y += 21f * u + 12f * u
        dayTimeline(k, ox, y, width, timeline, reminderDots, fill)
    }

    private fun dayTimeline(k: Kit, x0: Float, y0: Float, w: Float, timeline: Timeline, dots: List<Float>, fill: FillStyle) {
        val u = k.u
        val c = k.c
        val top = y0 + 9f * u // 3dp + 6dp dot band
        val h = 14f * u
        val line = k.line
        val ink = k.fillPaint()
        val fx = x0 + w * timeline.now.coerceIn(0f, 1f)
        when (fill) {
            FillStyle.SOLID -> c.drawRect(x0, top, fx, top + h, ink)
            FillStyle.DASHED -> {
                c.save()
                c.clipRect(x0, top, fx, top + h)
                val hatch = k.strokePaint(1f)
                val step = 4f * u
                var x = x0 - h
                while (x < fx) { c.drawLine(x, top + h, x + h, top, hatch); x += step }
                c.restore()
            }
        }
        c.drawRect(x0 + line / 2f, top + line / 2f, x0 + w - line / 2f, top + h - line / 2f, k.strokePaint(1f))
        val r = 2.5f * u
        val cy = y0 + r + 1f * u
        var last = -1f
        for (f in dots) {
            val cx = (w * f.coerceIn(0f, 1f)).coerceIn(r, w - r)
            if (cx - last < r) continue
            c.drawCircle(x0 + cx, cy, r, ink)
            last = cx
        }
        val tx = x0 + (w * timeline.now.coerceIn(0f, 1f)).coerceIn(1f * u, w - 1f * u)
        val pillTop = y0 + 27f * u
        c.drawLine(tx, top - 3f * u, tx, top, k.strokePaint(2f))
        c.drawLine(tx, top, tx, top + h, k.strokePaint(2f, k.bg))
        c.drawLine(tx, top + h, tx, pillTop, k.strokePaint(2f))
        val pillW = 36f * u
        val pl = x0 + WidgetMath.pillLeft(timeline.now, w, pillW)
        k.borderInside(RectF(pl, pillTop, pl + pillW, pillTop + 16f * u), rx = 8f * u)
        val np = k.textPaint(9f, align = Paint.Align.CENTER)
        c.drawText("NOW", pl + pillW / 2f, k.baseline(np, pillTop, 16f * u), np)
    }

    // ---- Steps (StepsRow) ----

    fun steps(k: Kit, steps: StepsResult?, goal: Int) {
        val u = k.u
        val ox = (k.w - WidgetRef.STEPS_W * u) / 2f
        val oy = (k.h - WidgetRef.STEPS_H * u) / 2f
        val filled = if (steps is StepsResult.Count) StepDots.filled(steps.steps, goal) else 0
        val cell = WidgetRef.STEPS_W * u / StepDots.COUNT
        val r = 6f * u
        for (i in 0 until StepDots.COUNT) {
            val cx = ox + cell * (i + 0.5f)
            val cy = oy + r
            if (i < filled) k.c.drawCircle(cx, cy, r, k.fillPaint())
            val sp = k.strokePaint(1f)
            k.c.drawCircle(cx, cy, r - sp.strokeWidth / 2f, sp)
        }
        val tp = k.textPaint(12f, align = Paint.Align.CENTER)
        val label = k.fit(stepsText(steps, goal), tp, k.w - k.px(8f))
        k.c.drawText(label, k.w / 2f, k.baseline(tp, oy + 12f * u + 8f * u, 16f * u), tp)
    }

    // ---- Mood box (MoodWidget) ----

    fun mood(k: Kit, context: Context, score: Double?, prompt: Boolean, character: MascotCharacter) {
        val u = k.u
        val pad = 8f * u
        val textH = 21f * u
        val area = RectF(pad, pad, k.w - pad, k.h - pad - textH)
        val level = WidgetMath.moodLevelOf(score)
        val src = BitmapFactory.decodeResource(context.resources, character.drawableRes, BitmapFactory.Options().apply { inScaled = false })
        if (src != null) {
            val maxW = area.width() * 0.6f
            val maxH = area.height() * 0.6f
            val s = minOf(maxW / src.width, maxH / src.height)
            val dw = src.width * s
            val dh = src.height * s
            val dst = RectF(area.centerX() - dw / 2f, area.centerY() - dh / 2f, area.centerX() + dw / 2f, area.centerY() + dh / 2f)
            val p = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG).apply {
                colorFilter = ColorMatrixColorFilter(ColorMatrix().apply { setSaturation(WidgetMath.moodSaturation(level)) })
                alpha = (WidgetMath.moodAlpha(level) * 255).toInt()
            }
            k.c.drawBitmap(src, null, dst, p)
            src.recycle()
        }
        val tp = k.textPaint(16f, mediumWeight = true, fake = true, align = Paint.Align.CENTER)
        val label = k.fit(WidgetMath.moodLabel(score, prompt), tp, k.w - 2 * pad)
        k.c.drawText(label, k.w / 2f, k.baseline(tp, k.h - pad - textH, textH), tp)
        k.borderInside(RectF(0f, 0f, k.w.toFloat(), k.h.toFloat()))
    }

    // ---- Photo box (PhotoWidget) ----

    fun photo(k: Kit, photo: Bitmap?) {
        val box = RectF(0f, 0f, k.w.toFloat(), k.h.toFloat())
        if (photo != null) {
            val s = minOf(box.width() / photo.width, box.height() / photo.height)
            val dw = photo.width * s
            val dh = photo.height * s
            k.c.drawBitmap(
                photo, null,
                RectF(box.centerX() - dw / 2f, box.centerY() - dh / 2f, box.centerX() + dw / 2f, box.centerY() + dh / 2f),
                Paint(Paint.FILTER_BITMAP_FLAG),
            )
        } else {
            val tp = k.textPaint(11f, align = Paint.Align.CENTER)
            val maxW = box.width() - k.px(16f)
            val full = "TAP TO ADD PHOTOS"
            val lines = if (tp.measureText(full) <= maxW) listOf(full) else listOf("TAP TO ADD", "PHOTOS")
            val lh = 15f * k.u
            var y = box.centerY() - lh * lines.size / 2f
            for (l in lines) { k.c.drawText(k.fit(l, tp, maxW), box.centerX(), k.baseline(tp, y, lh), tp); y += lh }
        }
        k.borderInside(box)
    }

    // ---- Walkman (MiniCassette) ----

    /** What the cassette shows; [art] is the only colour. */
    class Walk(
        val kind: WidgetMath.WalkKind, val title: String, val artist: String, val playing: Boolean,
        val canPrevious: Boolean, val canNext: Boolean, val canSeek: Boolean, val art: Bitmap?,
    )

    fun walkman(k: Kit, walk: Walk) {
        val u = k.u
        val c = k.c
        val cw = WidgetRef.WALK_W * u
        val ch = WidgetRef.WALK_H * u
        val ox = (k.w - cw) / 2f
        val oy = (k.h - ch) / 2f
        val thin = k.strokePaint(1f)
        val half = thin.strokeWidth / 2f
        // Shell, label frame, screws.
        c.drawRoundRect(RectF(ox + half, oy + half, ox + cw - half, oy + ch - half), 8f * u, 8f * u, thin)
        val inset = 6f * u
        val labelBottom = oy + ch - 52f * u
        c.drawRoundRect(RectF(ox + inset, oy + inset, ox + cw - inset, labelBottom), 5f * u, 5f * u, thin)
        c.drawCircle(ox + 9f * u, oy + ch - 9f * u, 2f * u, thin)
        c.drawCircle(ox + cw - 9f * u, oy + ch - 9f * u, 2f * u, thin)
        // Album art: 1dp outline, 1dp padding, centre-cropped image.
        val artBox = RectF(ox + 14f * u, oy + 12f * u, ox + 54f * u, oy + 52f * u)
        if (walk.art != null) {
            val inner = RectF(artBox.left + 2f * u, artBox.top + 2f * u, artBox.right - 2f * u, artBox.bottom - 2f * u)
            drawCrop(c, walk.art, inner)
        }
        k.borderInside(artBox)
        // Text lines (11sp medium) and the static reel window.
        val colX = ox + 64f * u
        val colW = cw - 64f * u - 14f * u
        var y = oy + 12f * u
        val label = when (walk.kind) {
            WidgetMath.WalkKind.NO_ACCESS -> com.dumbbo.ui.walkman.CassetteLabel("Walkman", "tap to set up")
            WidgetMath.WalkKind.IDLE -> com.dumbbo.ui.walkman.CassetteLabel("Walkman", "nothing playing")
            WidgetMath.WalkKind.ACTIVE -> com.dumbbo.ui.walkman.cassetteLabel(walk.title, walk.artist)
        }
        sticker(k, RectF(colX, y, colX + colW, y + 28f * u), label)
        y += 28f * u
        y += 4f * u
        val rw = minOf(160f * u, colW * 0.8f)
        val rl = colX + (colW - rw) / 2f
        reelWindow(k, rl + half, y + half, rw - 2 * half, 24f * u - 2 * half)
        // Tape-head strip with four glyph slots.
        val sw = WidgetMath.stripWidth(WidgetRef.WALK_W) * u
        val sx = ox + (cw - sw) / 2f
        val sy = oy + ch - 52f * u
        val slant = 10f * u
        val path = Path().apply {
            moveTo(sx + half, oy + ch); lineTo(sx + slant, sy)
            moveTo(sx + sw - slant, sy); lineTo(sx + sw - half, oy + ch)
        }
        c.drawPath(path, thin)
        val slot = (sw - 2 * slant) / 4f
        val active = walk.kind == WidgetMath.WalkKind.ACTIVE
        val rewind = active && (walk.canPrevious || walk.canSeek)
        val forward = active && (walk.canNext || walk.canSeek)
        val kinds = listOf(Glyph.REWIND to rewind, (if (walk.playing) Glyph.PAUSE else Glyph.PLAY) to active, Glyph.FAST_FORWARD to forward, Glyph.REPEAT to false)
        kinds.forEachIndexed { i, (g, enabled) ->
            glyph(k, g, enabled, sx + slant + slot * (i + 0.5f) - 9f * u, sy + 26f * u - 6f * u)
        }
    }

    private val HAND: android.graphics.Typeface = android.graphics.Typeface.create("cursive", android.graphics.Typeface.ITALIC)

    /** The handwritten cassette sticker (same geometry as the Compose one): ruled title line, artist below, side mark. */
    private fun sticker(k: Kit, r: RectF, label: com.dumbbo.ui.walkman.CassetteLabel) {
        k.c.drawRoundRect(r, r.height() * 0.12f, r.height() * 0.12f, k.fillPaint(k.bg))
        val outline = k.strokePaint(1f)
        val hf = outline.strokeWidth / 2f
        k.c.drawRoundRect(RectF(r.left + hf, r.top + hf, r.right - hf, r.bottom - hf), r.height() * 0.12f, r.height() * 0.12f, outline)
        val l = com.dumbbo.ui.walkman.Sticker.layout(r.width(), r.height())
        if (!l.showText) return
        k.c.drawLine(r.left + l.textX, r.top + l.ruleY, r.left + l.textX + l.textMaxW, r.top + l.ruleY, outline)
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = k.ink; typeface = HAND }
        fun write(text: String, size: Float, base: Float) {
            p.textSize = size
            k.c.drawText(k.fit(text, p, l.textMaxW), r.left + l.textX, r.top + base, p)
        }
        write(label.title, l.titleSize, l.titleBase)
        if (l.artistSize != null && label.artist.isNotEmpty()) write(label.artist, l.artistSize, l.artistBase)
        if (l.showMark) {
            val cx = r.left + l.markCx
            val cy = r.top + l.markCy
            k.c.drawCircle(cx, cy, l.markR, outline)
            p.textSize = l.markR * 1.3f; p.textAlign = Paint.Align.CENTER
            k.c.drawText(label.side, cx, cy + p.textSize * 0.33f, p)
        }
    }

    private fun reelWindow(k: Kit, x: Float, y: Float, w: Float, h: Float) {
        val c = k.c
        val thin = k.strokePaint(1f)
        val sw = thin.strokeWidth
        c.drawRoundRect(RectF(x, y, x + w, y + h), h / 2f, h / 2f, thin)
        val cy = y + h / 2f
        val r = h * 0.36f
        val lcx = x + h / 2f
        val rcx = x + w - h / 2f
        val mx0 = lcx + r + h * 0.18f
        val mx1 = rcx - r - h * 0.18f
        if (mx1 - mx0 > 4 * sw) {
            val top = y + h * 0.24f
            val bottom = y + h * 0.76f
            c.drawRect(mx0, top, mx1, bottom, thin)
            val third = (mx1 - mx0) / 3f
            c.drawLine(mx0 + third, top, mx0 + third * 0.8f, bottom, thin)
            c.drawLine(mx1 - third, top, mx1 - third * 0.8f, bottom, thin)
        }
        reel(c, thin, lcx, cy, r)
        reel(c, thin, rcx, cy, r)
    }

    /** One spoked reel at angle 0 (the widget cannot spin). */
    private fun reel(c: android.graphics.Canvas, p: Paint, cx: Float, cy: Float, r: Float) {
        c.drawCircle(cx, cy, r, p)
        c.drawCircle(cx, cy, r * 0.25f, p)
        for (i in 0 until 3) {
            val a = Math.toRadians(i * 120.0 - 90.0)
            val dx = cos(a).toFloat()
            val dy = sin(a).toFloat()
            c.drawLine(cx + dx * r * 0.25f, cy + dy * r * 0.25f, cx + dx * r * 0.9f, cy + dy * r * 0.9f, p)
        }
    }

    enum class Glyph { REWIND, FAST_FORWARD, PLAY, PAUSE, REPEAT }

    /** Port of the Compose Glyph: 18 x 12dp, solid when enabled, dashed outline when not. */
    private fun glyph(k: Kit, kind: Glyph, enabled: Boolean, x: Float, y: Float) {
        val w = 18f * k.u
        val h = 12f * k.u
        val path = Path()
        fun tri(base: Float, tip: Float) { path.moveTo(x + base, y); path.lineTo(x + tip, y + h / 2f); path.lineTo(x + base, y + h); path.close() }
        fun bar(a: Float, b: Float) { path.moveTo(x + a, y); path.lineTo(x + b, y); path.lineTo(x + b, y + h); path.lineTo(x + a, y + h); path.close() }
        when (kind) {
            Glyph.PLAY -> tri(w * 0.28f, w * 0.78f)
            Glyph.PAUSE -> { bar(w * 0.28f, w * 0.43f); bar(w * 0.57f, w * 0.72f) }
            Glyph.FAST_FORWARD -> { tri(0f, w / 2f); tri(w / 2f, w) }
            Glyph.REWIND -> { tri(w / 2f, 0f); tri(w, w / 2f) }
            Glyph.REPEAT -> {
                path.moveTo(x + w * 0.12f, y + h * 0.62f); path.lineTo(x + w * 0.12f, y + h * 0.2f); path.lineTo(x + w * 0.82f, y + h * 0.2f)
                path.moveTo(x + w * 0.68f, y); path.lineTo(x + w * 0.84f, y + h * 0.2f); path.lineTo(x + w * 0.68f, y + h * 0.4f)
                path.moveTo(x + w * 0.88f, y + h * 0.38f); path.lineTo(x + w * 0.88f, y + h * 0.8f); path.lineTo(x + w * 0.18f, y + h * 0.8f)
                path.moveTo(x + w * 0.32f, y + h * 0.6f); path.lineTo(x + w * 0.16f, y + h * 0.8f); path.lineTo(x + w * 0.32f, y + h)
            }
        }
        val dash: PathEffect = DashPathEffect(floatArrayOf(2f * k.u, 1.5f * k.u), 0f)
        val p = when {
            !enabled -> k.strokePaint(1f).apply { pathEffect = dash }
            kind != Glyph.REPEAT -> k.fillPaint()
            else -> k.strokePaint(1.5f).apply { strokeCap = Paint.Cap.ROUND }
        }
        k.c.drawPath(path, p)
    }

    private fun drawCrop(c: android.graphics.Canvas, src: Bitmap, dst: RectF) {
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
