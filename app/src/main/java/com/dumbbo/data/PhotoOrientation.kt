package com.dumbbo.data

import android.graphics.Bitmap
import android.graphics.Matrix

/** How to turn stored pixels upright: rotate clockwise by [degrees], then mirror left-right if [mirror]. */
data class PhotoOrientation(val degrees: Int, val mirror: Boolean) {
    companion object {
        /** From an EXIF orientation value (1..8); anything else means already upright. */
        fun fromExif(value: Int): PhotoOrientation = when (value) {
            2 -> PhotoOrientation(0, true)
            3 -> PhotoOrientation(180, false)
            4 -> PhotoOrientation(180, true)
            5 -> PhotoOrientation(90, true)
            6 -> PhotoOrientation(90, false)
            7 -> PhotoOrientation(270, true)
            8 -> PhotoOrientation(270, false)
            else -> PhotoOrientation(0, false)
        }
    }
}

/** [bmp] turned upright for the EXIF value [exif]; the input is recycled when a new bitmap is made. */
internal fun upright(bmp: Bitmap, exif: Int): Bitmap {
    val o = PhotoOrientation.fromExif(exif)
    if (o.degrees == 0 && !o.mirror) return bmp
    val m = Matrix().apply {
        postRotate(o.degrees.toFloat())
        if (o.mirror) postScale(-1f, 1f)
    }
    return Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, m, true).also { if (it !== bmp) bmp.recycle() }
}
