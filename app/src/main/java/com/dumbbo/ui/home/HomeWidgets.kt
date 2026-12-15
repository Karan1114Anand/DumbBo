package com.dumbbo.ui.home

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

private val RAIL_BOX = 56.dp

/** Left column of small icons: habits, the playing art (opens the Walkman page) and Google search. */
@Composable
internal fun SideRail(art: Bitmap?, onHabits: () -> Unit, onWalkman: () -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    Column(modifier, verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(12.dp)) {
        RailBox("Habits", onHabits) { Text("●●●", fontSize = 12.sp, color = LocalPalette.current.ink, letterSpacing = 1.sp) }
        RailBox("Open Walkman", onWalkman) {
            if (art != null) Image(art.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            else Text("♪", fontSize = 22.sp, color = LocalPalette.current.ink)
        }
        RailBox("Google search", { openGoogle(context) }) {
            Text("G", fontSize = 24.sp, fontWeight = FontWeight.Bold, color = LocalPalette.current.ink)
        }
    }
}

@Composable
private fun RailBox(description: String, onClick: () -> Unit, content: @Composable () -> Unit) {
    val p = LocalPalette.current
    Box(
        Modifier.size(RAIL_BOX).border(1.dp, p.ink).clickable(role = Role.Button, onClickLabel = description, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { content() }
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

/** Tall Pikachu-style face whose expression follows [score] (the recent average mood). Tap opens the check-in. */
@Composable
internal fun MoodWidget(score: Double?, prompt: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val p = LocalPalette.current
    val level = moodLevel(score)
    Column(
        modifier.border(1.dp, p.ink).clickable(role = Role.Button, onClick = onClick).padding(8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            Canvas(Modifier.fillMaxWidth().padding(2.dp).size(100.dp)) { drawFace(level, p.ink) }
        }
        Text(
            com.dumbbo.ui.mood.MoodUiLogic.moodButtonLabel(prompt),
            style = MaterialTheme.typography.labelSmall, color = p.ink, textAlign = TextAlign.Center,
        )
    }
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawFace(level: Int, ink: Color) {
    val w = size.width.coerceAtMost(size.height)
    val ox = (size.width - w) / 2f
    val oy = (size.height - w) / 2f
    fun x(f: Float) = ox + f * w
    fun y(f: Float) = oy + f * w
    val yellow = Color(0xFFF6D44C)
    val line = Stroke(width = w * 0.025f)
    // ears
    for (side in listOf(-1, 1)) {
        val cx = x(0.5f + side * 0.28f)
        rotate(side * 22f, Offset(cx, y(0.2f))) {
            drawOval(yellow, Offset(cx - w * 0.07f, y(0.02f)), Size(w * 0.14f, w * 0.3f))
            drawOval(ink, Offset(cx - w * 0.07f, y(0.02f)), Size(w * 0.14f, w * 0.3f), style = line)
            drawOval(ink, Offset(cx - w * 0.07f, y(0.02f)), Size(w * 0.14f, w * 0.09f))
        }
    }
    // head
    drawOval(yellow, Offset(x(0.08f), y(0.2f)), Size(w * 0.84f, w * 0.72f))
    drawOval(ink, Offset(x(0.08f), y(0.2f)), Size(w * 0.84f, w * 0.72f), style = line)
    // cheeks
    drawCircle(Color(0xFFE8503A), w * 0.075f, Offset(x(0.2f), y(0.68f)))
    drawCircle(Color(0xFFE8503A), w * 0.075f, Offset(x(0.8f), y(0.68f)))
    // eyes
    for (ex in listOf(0.33f, 0.67f)) {
        if (level == 4) {
            val arc = Path().apply { moveTo(x(ex - 0.06f), y(0.52f)); quadraticTo(x(ex), y(0.43f), x(ex + 0.06f), y(0.52f)) }
            drawPath(arc, ink, style = Stroke(width = w * 0.03f))
        } else {
            drawCircle(ink, w * if (level == 2) 0.045f else 0.04f, Offset(x(ex), y(0.5f)))
        }
    }
    // brows for the low levels
    if (level <= 1) {
        val tilt = if (level == 0) 0.07f else 0.04f
        drawLine(ink, Offset(x(0.26f), y(0.4f - tilt)), Offset(x(0.4f), y(0.4f)), w * 0.025f)
        drawLine(ink, Offset(x(0.74f), y(0.4f - tilt)), Offset(x(0.6f), y(0.4f)), w * 0.025f)
    }
    if (level == 0) drawCircle(Color(0xFF5BA4E6), w * 0.03f, Offset(x(0.33f), y(0.62f)))
    // nose and mouth
    drawCircle(ink, w * 0.012f, Offset(x(0.5f), y(0.58f)))
    val curve = floatArrayOf(-0.09f, -0.04f, 0f, 0.05f, 0.1f)[level]
    val my = y(0.72f)
    val mouth = Path().apply { moveTo(x(0.4f), my); quadraticTo(x(0.5f), my + w * curve * 2f, x(0.6f), my) }
    if (level == 4) {
        val open = Path().apply { moveTo(x(0.4f), my); quadraticTo(x(0.5f), my + w * 0.2f, x(0.6f), my); close() }
        drawPath(open, Color(0xFF8B2E2E))
    }
    drawPath(mouth, ink, style = Stroke(width = w * 0.03f))
}

/** Tall photo frame: shows the picked photos in turn; tap = next (or add when empty), long-press = pick a new set. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun PhotoWidget(store: PhotoStore, modifier: Modifier = Modifier) {
    val p = LocalPalette.current
    val scope = rememberCoroutineScope()
    var files by remember { mutableStateOf(store.list()) }
    var index by remember { mutableIntStateOf(0) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(PhotoStore.MAX)) { uris ->
        if (uris.isNotEmpty()) scope.launch {
            files = withContext(Dispatchers.IO) { store.replace(uris) }
            index = 0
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
    Box(
        modifier.border(1.dp, p.ink).combinedClickable(
            role = Role.Button,
            onClick = { if (files.size > 1) index = (index + 1) % files.size else pick() },
            onLongClick = pick,
        ),
        contentAlignment = Alignment.Center,
    ) {
        val b = bitmap
        if (b != null) Image(b.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        else Text("TAP TO ADD PHOTOS", style = MaterialTheme.typography.labelSmall, color = p.ink, textAlign = TextAlign.Center, modifier = Modifier.padding(8.dp))
    }
}
