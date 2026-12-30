package com.dumbbo.ui.home

import com.dumbbo.ui.apps.LocalCharacter
import com.dumbbo.ui.apps.drawableRes
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.shape.RoundedCornerShape
import com.dumbbo.domain.HomeLayoutMath
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dumbbo.data.PhotoStore
import com.dumbbo.ui.theme.LocalPalette
import com.dumbbo.ui.theme.Tokens
import com.dumbbo.ui.theme.Type
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Mood level 0 (very low) .. 4 (very good) from an average on the -2..2 scale; null = no data = neutral. */
internal fun moodLevel(score: Double?): Int = when {
    score == null -> 2
    score >= 1.2 -> 4
    score >= 0.4 -> 3
    score > -0.4 -> 2
    score > -1.2 -> 1
    else -> 0
}


/** Row of small icons: habits, the playing art (opens the Walkman page), Moments and Google search. */
@Composable
internal fun NavRow(art: Bitmap?, onHabits: () -> Unit, onWalkman: () -> Unit, onMoments: () -> Unit, momentsNew: Boolean, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    Row(modifier.fillMaxWidth()) {
        val cell = Modifier.weight(1f)
        RailBox("Habits", cell, onHabits) { Text("●●●", style = Type.label, color = LocalPalette.current.ink) }
        RailBox("Open Walkman", cell, onWalkman) {
            if (art != null) Image(art.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            else Text("♪", fontSize = Tokens.Glyph, color = LocalPalette.current.ink)
        }
        RailBox(if (momentsNew) "Moments, new" else "Moments", cell, onMoments) { MomentsRailIcon(momentsNew) }
        RailBox("Google search", cell, { openGoogle(context) }) {
            Text("G", fontSize = Tokens.Glyph, fontWeight = FontWeight.Bold, color = LocalPalette.current.ink)
        }
    }
}

/** Outlined-square content: a mono `M`, the tiny chosen character (full colour) and a `●` while something is new. */
@Composable
internal fun MomentsRailIcon(isNew: Boolean) {
    val ink = LocalPalette.current.ink
    Box(Modifier.fillMaxSize()) {
        Row(Modifier.align(Alignment.Center), verticalAlignment = Alignment.CenterVertically) {
            Text("M", fontFamily = com.dumbbo.ui.theme.MonoFont, fontSize = Tokens.Glyph, fontWeight = FontWeight.Bold, color = ink)
            Image(androidx.compose.ui.res.painterResource(LocalCharacter.current.drawableRes), null, Modifier.size(16.dp), contentScale = ContentScale.Fit)
        }
        if (isNew) Text("●", style = Type.label, color = ink, modifier = Modifier.align(Alignment.TopEnd).padding(top = 3.dp, end = 4.dp))
    }
}

@Composable
private fun RailBox(description: String, modifier: Modifier, onClick: () -> Unit, content: @Composable () -> Unit) {
    val p = LocalPalette.current
    val shape = RoundedCornerShape(Tokens.TileCorner)
    Box(modifier, contentAlignment = Alignment.Center) {
        Box(
            Modifier.size(48.dp).border(Tokens.Hairline, p.ink, shape).clip(shape)
                .clickable(role = Role.Button, onClickLabel = description, onClick = onClick),
            contentAlignment = Alignment.Center,
        ) { content() }
    }
}

private fun openGoogle(context: Context) {
    val search = Intent(Intent.ACTION_WEB_SEARCH).setPackage("com.google.android.googlequicksearchbox").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    try {
        context.startActivity(search)
    } catch (_: ActivityNotFoundException) {
        runCatching {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    } catch (_: SecurityException) {
    }
}

/** Habit tracker as a left-edge overlay: tap the dimmed area, swipe it left or press Back to close. */
@Composable
internal fun SlideOverlay(visible: Boolean, onClose: () -> Unit, content: @Composable () -> Unit) {
    val p = LocalPalette.current
    AnimatedVisibility(visible, enter = slideInHorizontally { -it }, exit = slideOutHorizontally { -it }) {
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.35f)).clickable(onClick = onClose)) {
            var drag by remember { mutableStateOf(0f) }
            Column(
                Modifier.fillMaxHeight().fillMaxWidth(0.88f).background(p.background).border(1.dp, p.ink)
                    .clickable(enabled = false) {}
                    .pointerInput(Unit) {
                        detectHorizontalDragGestures(
                            onDragEnd = { drag = 0f },
                            onDragCancel = { drag = 0f },
                        ) { _, delta ->
                            drag += delta
                            if (drag < -80f) { drag = 0f; onClose() }
                        }
                    }
                    .verticalScroll(rememberScrollState()).padding(16.dp),
            ) { content() }
        }
    }
}

/** Square character widget whose colour and caption follow [score] (the latest day's average mood). Tap opens the check-in. */
@Composable
internal fun MoodWidget(score: Double?, prompt: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val p = LocalPalette.current
    val level = moodLevel(score)
    Column(
        modifier.border(Tokens.Hairline, p.ink, RoundedCornerShape(Tokens.TileCorner)).clip(RoundedCornerShape(Tokens.TileCorner))
            .clickable(role = Role.Button, onClick = onClick).padding(8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            Image(
                androidx.compose.ui.res.painterResource(LocalCharacter.current.drawableRes),
                contentDescription = null,
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize(0.6f),
                // One picture, so the mood shows as colour: fully bright when good, washed out when low.
                colorFilter = androidx.compose.ui.graphics.ColorFilter.colorMatrix(
                    androidx.compose.ui.graphics.ColorMatrix().apply { setToSaturation(floatArrayOf(0.15f, 0.5f, 0.8f, 1f, 1f)[level]) },
                ),
                alpha = floatArrayOf(0.6f, 0.75f, 0.9f, 1f, 1f)[level],
            )
        }
        Text(
            (if (score == null) "MOOD" else com.dumbbo.domain.MoodMath.nearestWord(score).name.uppercase()) + (if (prompt) " ●" else ""),
            style = Type.bodyStrong, color = p.ink, textAlign = TextAlign.Center, maxLines = 1,
        )
    }
}

/**
 * Photo frame in the picture's own shape (see [HomeLayoutMath.photoFrame]): shows the picked photos in turn;
 * tap = next (or add when empty), long-press = pick a new set.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun PhotoWidget(store: PhotoStore, contentWidth: Float, rowHeight: Float, modifier: Modifier = Modifier) {
    val p = LocalPalette.current
    val ctx = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    var files by remember { mutableStateOf(store.list()) }
    var index by remember { mutableIntStateOf(0) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(PhotoStore.MAX)) { uris ->
        if (uris.isNotEmpty()) scope.launch {
            files = withContext(Dispatchers.IO) { store.replace(uris) }
            index = 0
            com.dumbbo.ui.widgets.WidgetRefresher.request(ctx, setOf(com.dumbbo.ui.widgets.WidgetKind.PHOTO))
        }
    }
    val pick = { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
    LaunchedEffect(files) {
        while (files.size > 1) {
            delay(15_000)
            index = (index + 1) % files.size
        }
    }
    val current = files.getOrNull(index % files.size.coerceAtLeast(1))
    val bitmap by produceState<Bitmap?>(null, current) { value = current?.let { withContext(Dispatchers.IO) { PhotoStore.decode(it) } } }
    val b = bitmap
    val frame = HomeLayoutMath.photoFrame(contentWidth, rowHeight, b?.let { it.width.toFloat() / it.height })
    val shape = RoundedCornerShape(Tokens.TileCorner)
    Box(
        modifier.size(frame.width.dp, frame.height.dp).border(Tokens.Hairline, p.ink, shape).clip(shape).combinedClickable(
            role = Role.Button,
            onClick = { if (files.size > 1) index = (index + 1) % files.size else pick() },
            onLongClick = pick,
        ),
        contentAlignment = Alignment.Center,
    ) {
        if (b != null) Image(b.asImageBitmap(), null, Modifier.fillMaxSize().padding(HomeLayoutMath.PHOTO_PAD.dp), contentScale = ContentScale.Fit)
        else Text("TAP TO ADD PHOTOS", style = Type.label, color = p.ink, textAlign = TextAlign.Center, modifier = Modifier.padding(8.dp))
    }
}
