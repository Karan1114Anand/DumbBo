package com.dumbbo.ui.moments

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.offset
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dumbbo.ui.theme.LocalPalette
import com.dumbbo.ui.theme.MonoFont
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/** Decodes a JPEG with a size cap (memory) and EXIF orientation applied; null for undecodable input. Call off the main thread. */
internal fun decodeJpegCapped(bytes: ByteArray, maxSide: Int = 1280): Bitmap? = try {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
    var sample = 1
    while (maxOf(bounds.outWidth, bounds.outHeight) / sample > maxSide) sample *= 2
    val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
    val orientation = try {
        android.media.ExifInterface(java.io.ByteArrayInputStream(bytes))
            .getAttributeInt(android.media.ExifInterface.TAG_ORIENTATION, android.media.ExifInterface.ORIENTATION_NORMAL)
    } catch (_: Exception) { android.media.ExifInterface.ORIENTATION_NORMAL }
    rotated(bmp, orientation)
} catch (_: Throwable) { null }

internal fun decodeCapped(file: File, maxSide: Int = 1280): Bitmap? = try {
    if (!file.exists()) null else decodeJpegCapped(file.readBytes(), maxSide)
} catch (_: Throwable) { // includes OutOfMemoryError: a placeholder beats a crash
    null
}

private fun rotated(bmp: Bitmap?, orientation: Int): Bitmap? {
    if (bmp == null) return null
    val m = android.graphics.Matrix()
    when (orientation) {
        android.media.ExifInterface.ORIENTATION_ROTATE_90 -> m.postRotate(90f)
        android.media.ExifInterface.ORIENTATION_ROTATE_180 -> m.postRotate(180f)
        android.media.ExifInterface.ORIENTATION_ROTATE_270 -> m.postRotate(270f)
        else -> return bmp
    }
    return Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, m, true)
}

/** Frame colour: paper on the light theme, plain white on dark themes (a white polaroid). */
@Composable
internal fun frameColors(): Pair<Color, Color> {
    val p = LocalPalette.current
    val dark = p.background.red + p.background.green + p.background.blue < 1.5f
    return if (dark) Color.White to Color.Black else p.background to p.ink
}

/**
 * A polaroid: framed photo with a caption strip. The rear photo is the main picture and the selfie a small inset in the
 * corner; tapping the inset swaps them. Photos are never cropped. [stacked] draws an outline behind the frame.
 */
@Composable
fun Polaroid(rear: File, selfie: File, caption: String, stacked: Boolean, modifier: Modifier = Modifier) {
    val p = LocalPalette.current
    val (frame, text) = frameColors()
    var swapped by rememberSaveable(rear.path) { mutableStateOf(false) }
    val main = if (swapped) selfie else rear
    val inset = if (swapped) rear else selfie
    Box(modifier.fillMaxWidth().widthIn(max = 420.dp).padding(end = if (stacked) 8.dp else 0.dp, bottom = if (stacked) 8.dp else 0.dp)) {
        if (stacked) Box(Modifier.matchParentSize().offset(8.dp, 8.dp).border(1.dp, p.ink))
        Column(Modifier.fillMaxWidth().background(frame).border(1.dp, p.ink).padding(10.dp)) {
            Box(Modifier.fillMaxWidth().aspectRatio(3f / 4f).border(1.dp, text)) {
                PhotoOrPlaceholder(main, Modifier.fillMaxSize(), text, frame)
                Box(
                    Modifier.align(Alignment.BottomEnd).padding(6.dp).size(width = 72.dp, height = 96.dp)
                        .background(frame).border(1.dp, text).padding(3.dp)
                        .clickable(role = Role.Button, onClickLabel = "Swap photos") { swapped = !swapped },
                ) { PhotoOrPlaceholder(inset, Modifier.fillMaxSize(), text, frame) }
            }
            Text(
                caption,
                fontFamily = MonoFont, fontSize = 14.sp, color = text, textAlign = TextAlign.Start, maxLines = 2,
                modifier = Modifier.fillMaxWidth().padding(top = 14.dp, bottom = 10.dp),
            )
        }
    }
}

@Composable
internal fun PhotoOrPlaceholder(file: File, modifier: Modifier, ink: Color, bg: Color) {
    val bmp by produceState<Bitmap?>(null, file.path) { value = withContext(Dispatchers.IO) { decodeCapped(file) } }
    val b = bmp
    Box(modifier.background(bg), contentAlignment = Alignment.Center) {
        if (b != null) Image(b.asImageBitmap(), contentDescription = "Moment photo", modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
        else Text("CANNOT OPEN", fontFamily = MonoFont, fontSize = 11.sp, color = ink, textAlign = TextAlign.Center, modifier = Modifier.padding(4.dp))
    }
}
