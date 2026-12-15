package com.dumbbo.data

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Rect
import android.media.ExifInterface
import com.dumbbo.domain.moments.ImageSize
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream

/** Prepares a photo for sending: orientation applied, max 1280 px, JPEG q80, all metadata dropped (re-encoded from the bitmap). */
object ImagePrep {
    private const val QUALITY = 80

    /** Null on undecodable input or out-of-memory. Never throws. */
    fun prepare(source: ByteArray): ByteArray? {
        var decoded: Bitmap? = null
        var scaled: Bitmap? = null
        return try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(source, 0, source.size, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
            val (tw, th) = ImageSize.fit(bounds.outWidth, bounds.outHeight)
            var sample = 1
            while (bounds.outWidth / (sample * 2) >= tw && bounds.outHeight / (sample * 2) >= th) sample *= 2
            decoded = BitmapFactory.decodeByteArray(
                source, 0, source.size, BitmapFactory.Options().apply { inSampleSize = sample },
            ) ?: return null
            val orientation = try {
                ExifInterface(ByteArrayInputStream(source))
                    .getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
            } catch (_: Exception) {
                ExifInterface.ORIENTATION_NORMAL
            }
            val matrix = matrixFor(orientation)
            var cur: Bitmap = decoded
            if (matrix != null) {
                val rotated = Bitmap.createBitmap(cur, 0, 0, cur.width, cur.height, matrix, true)
                cur.recycle()
                cur = rotated
                decoded = rotated
            }
            val (w, h) = ImageSize.fit(cur.width, cur.height)
            // Always draw onto white: transparent pixels would turn black in JPEG. At most 2 bitmaps alive.
            scaled = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(scaled)
            canvas.drawColor(Color.WHITE)
            canvas.drawBitmap(cur, null, Rect(0, 0, w, h), Paint(Paint.FILTER_BITMAP_FLAG))
            val out = ByteArrayOutputStream()
            if (!scaled.compress(Bitmap.CompressFormat.JPEG, QUALITY, out)) null else out.toByteArray()
        } catch (_: OutOfMemoryError) {
            null
        } catch (_: Exception) {
            null
        } finally {
            val all = setOf(scaled, decoded)
            all.filterNotNull().forEach { if (!it.isRecycled) it.recycle() }
        }
    }

    private fun matrixFor(orientation: Int): Matrix? {
        val m = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> m.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> m.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> m.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> m.postScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> m.postScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> { m.postRotate(90f); m.postScale(-1f, 1f) }
            ExifInterface.ORIENTATION_TRANSVERSE -> { m.postRotate(270f); m.postScale(-1f, 1f) }
            else -> return null
        }
        return m
    }
}
