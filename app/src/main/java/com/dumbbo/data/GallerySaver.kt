package com.dumbbo.data

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.net.Uri
import android.provider.MediaStore
import com.dumbbo.ui.moments.PixelRect
import com.dumbbo.ui.moments.PostLogic
import com.dumbbo.ui.moments.decodeJpegCapped
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/** Saves a Moment as previewed (large picture, inset bottom right) to Pictures/DumbBo. Needs no permission. */
class GallerySaver(context: Context) {
    private val resolver = context.applicationContext.contentResolver

    /** Blocking: call off the main thread. False if anything went wrong; no half-written picture is left. */
    fun save(large: ByteArray, inset: ByteArray, frameColor: Int, inkColor: Int): Boolean = try {
        val picture = compose(large, inset, frameColor, inkColor)
        picture != null && write(picture)
    } catch (_: Throwable) { // includes OutOfMemoryError
        false
    }

    private fun compose(large: ByteArray, inset: ByteArray, frameColor: Int, inkColor: Int): Bitmap? {
        // decodeJpegCapped applies the EXIF rotation, as the preview does.
        val back = decodeJpegCapped(large, MAX_SIDE) ?: return null
        val small = decodeJpegCapped(inset, MAX_SIDE / 2) ?: return null
        val out = Bitmap.createBitmap(back.width, back.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val paint = Paint(Paint.FILTER_BITMAP_FLAG)
        canvas.drawBitmap(back, 0f, 0f, paint)
        val g = PostLogic.insetGeometry(back.width, back.height)
        val box = Rect(g.left, g.top, g.left + g.width, g.top + g.height)
        canvas.drawRect(box, Paint().apply { color = frameColor })
        val edge = g.padding
        val inner = PostLogic.fitInside(
            small.width, small.height, PixelRect(g.left + edge, g.top + edge, g.width - 2 * edge, g.height - 2 * edge),
        )
        canvas.drawBitmap(small, null, Rect(inner.left, inner.top, inner.left + inner.width, inner.top + inner.height), paint)
        val half = g.stroke / 2f
        canvas.drawRect(
            box.left + half, box.top + half, box.right - half, box.bottom - half,
            Paint().apply { color = inkColor; style = Paint.Style.STROKE; strokeWidth = g.stroke.toFloat() },
        )
        return out
    }

    private fun write(picture: Bitmap): Boolean {
        val name = "DumbBo_" + LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss_SSS")) + ".jpg"
        val uri: Uri = resolver.insert(
            MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY),
            ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, name)
                put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
                put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/DumbBo")
                put(MediaStore.Images.Media.IS_PENDING, 1) // hidden until completely written
            },
        ) ?: return false
        var done = false
        try {
            val written = resolver.openOutputStream(uri)?.use { picture.compress(Bitmap.CompressFormat.JPEG, QUALITY, it) }
            if (written == true) {
                done = resolver.update(uri, ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }, null, null) > 0
            }
        } finally {
            if (!done) resolver.delete(uri, null, null)
        }
        return done
    }

    private companion object {
        const val MAX_SIDE = 2560
        const val QUALITY = 92
    }
}
