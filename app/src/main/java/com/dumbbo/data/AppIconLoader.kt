package com.dumbbo.data

import android.content.ComponentName
import android.content.Context
import android.graphics.drawable.Drawable
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.graphics.drawable.toBitmap
import com.dumbbo.domain.AppEntry
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

interface AppIconLoader {
    /** The app's launcher icon rendered at [sizePx] square, or null if it cannot be loaded. */
    suspend fun icon(app: AppEntry, sizePx: Int): ImageBitmap?

    /** The icon if it is already in memory (no loading, safe on the main thread); null otherwise. */
    fun cached(app: AppEntry, sizePx: Int): ImageBitmap? = null
}

class PackageManagerIconLoader(private val context: Context) : AppIconLoader {
    private val cache = object : LruCache<String, ImageBitmap>(
        (Runtime.getRuntime().maxMemory() / 16).coerceIn(1L, Int.MAX_VALUE.toLong()).toInt(),
    ) {
        override fun sizeOf(key: String, value: ImageBitmap): Int =
            (value.width.toLong() * value.height * 4).coerceIn(1L, Int.MAX_VALUE.toLong()).toInt()
    }

    private fun key(app: AppEntry, sizePx: Int) = "${app.packageName}/${app.activityName}/$sizePx"

    override fun cached(app: AppEntry, sizePx: Int): ImageBitmap? = if (sizePx <= 0) null else cache.get(key(app, sizePx))

    override suspend fun icon(app: AppEntry, sizePx: Int): ImageBitmap? {
        if (sizePx <= 0) return null
        val cacheKey = key(app, sizePx)
        cache.get(cacheKey)?.let { return it }
        return try {
            withContext(Dispatchers.IO) {
                val pm = context.packageManager
                val drawable: Drawable = try {
                    pm.getActivityIcon(ComponentName(app.packageName, app.activityName))
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    pm.getApplicationIcon(app.packageName)
                }
                val bmp = drawable.toBitmap(sizePx, sizePx).asImageBitmap()
                cache.put(cacheKey, bmp)
                bmp
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        } catch (e: LinkageError) {
            null
        } catch (e: OutOfMemoryError) {
            null
        }
    }
}
