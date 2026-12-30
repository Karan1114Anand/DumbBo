package com.dumbbo.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.ExifInterface
import android.net.Uri
import java.io.File

/** Home photo widget pictures: copies of the picked images in the app's private files (a pick replaces the set). */
class PhotoStore(context: Context) {
    private val app = context.applicationContext
    private val dir = File(app.filesDir, "photos")

    fun list(): List<File> = dir.listFiles()?.filter { it.isFile }?.sortedBy { it.name } ?: emptyList()

    /** Replaces the stored photos with [uris] (at most [MAX]). Old photos are kept if nothing could be copied. */
    fun replace(uris: List<Uri>): List<File> {
        val fresh = File(app.filesDir, "photos.new").apply { deleteRecursively(); mkdirs() }
        uris.take(MAX).forEachIndexed { i, uri ->
            runCatching {
                app.contentResolver.openInputStream(uri)?.use { input ->
                    File(fresh, "p$i.img").outputStream().use { input.copyTo(it) }
                }
            }
        }
        if (fresh.listFiles().isNullOrEmpty()) { fresh.deleteRecursively(); return list() }
        dir.deleteRecursively()
        fresh.renameTo(dir)
        return list()
    }

    companion object {
        const val MAX = 5

        /** Decodes [file] upright (EXIF) down to about [target] px on its longer side; null if unreadable. */
        fun decode(file: File, target: Int = 700): Bitmap? = runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.path, bounds)
            var sample = 1
            while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= target) sample *= 2
            val bmp = BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = sample })
            val exif = runCatching { ExifInterface(file.path).getAttributeInt(ExifInterface.TAG_ORIENTATION, 1) }.getOrDefault(1)
            bmp?.let { upright(it, exif) }
        }.getOrNull()
    }
}
