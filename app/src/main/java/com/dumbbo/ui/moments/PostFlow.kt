package com.dumbbo.ui.moments

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.view.CameraController
import androidx.camera.view.LifecycleCameraController
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.graphics.toArgb
import com.dumbbo.data.GallerySaver
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.dumbbo.domain.moments.AudienceKind
import com.dumbbo.ui.theme.LocalPalette
import com.dumbbo.ui.theme.MonoFont
import kotlinx.coroutines.delay
import java.io.ByteArrayOutputStream

private fun cameraGranted(ctx: Context) =
    ContextCompat.checkSelfPermission(ctx, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED

/**
 * Full-screen post flow: selfie, rear (auto-advance about 1 s after the selfie), audience + SEND.
 * The camera permission is asked only here. [onClose] leaves (also after a successful send).
 */
@Composable
fun PostFlow(state: PostUiState, vm: PostViewModel, asleep: Boolean, onResetIdentity: () -> Unit, onClose: () -> Unit) {
    val p = LocalPalette.current
    val ctx = LocalContext.current
    val activity = ctx as? ComponentActivity
    var granted by remember { mutableStateOf(cameraGranted(ctx)) }
    var asked by rememberSaveable { mutableStateOf(false) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted = it }
    LaunchedEffect(Unit) { if (!granted && !asked) { asked = true; launcher.launch(Manifest.permission.CAMERA) } }
    // Permission changed in system settings (grant or revoke) while we were away.
    DisposableEffect(activity) {
        val obs = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_RESUME) granted = cameraGranted(ctx) }
        activity?.lifecycle?.addObserver(obs)
        onDispose { activity?.lifecycle?.removeObserver(obs) }
    }
    LaunchedEffect(state.send.phase) { if (state.send.phase == SendPhase.DONE) { vm.reset(); onClose() } }
    val sending = state.send.phase == SendPhase.SENDING
    // Leaving mid-send would look like a cancel while the post still completes: Back waits.
    BackHandler { if (!sending) { vm.reset(); onClose() } }

    val txt = body().copy(color = p.ink)
    val bold = txt.copy(fontWeight = FontWeight.Bold)
    Column(
        Modifier.fillMaxSize().background(p.background).safeDrawingPadding().verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlineButton(
                if (state.step == CaptureStep.REVIEW) "‹ BACK" else "✕ CANCEL", { if (!sending) { vm.reset(); onClose() } },
                description = if (state.step == CaptureStep.REVIEW) "Back" else "Cancel", enabled = !sending,
            )
            Text("POST A MOMENT", style = bold.copy(fontSize = 16.sp), modifier = Modifier.weight(1f).padding(start = 12.dp))
        }
        if (asleep) Text(PostLogic.SLEEP_TEXT, style = bold)
        when (state.step) {
            CaptureStep.SELFIE, CaptureStep.REAR -> {
                if (asleep) {
                    Text("NO PHOTOS WHILE ASLEEP.", style = txt)
                } else if (!granted) {
                    Text("CAMERA NEEDS PERMISSION TO TAKE A MOMENT.", style = txt)
                    OutlineButton("ALLOW CAMERA", { launcher.launch(Manifest.permission.CAMERA) }, Modifier.fillMaxWidth())
                    OutlineButton("OPEN SETTINGS", {
                        runCatching {
                            ctx.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", ctx.packageName, null)))
                        }
                    }, Modifier.fillMaxWidth())
                } else CaptureStepView(state.step, vm, txt, bold)
            }
            CaptureStep.REVIEW -> ReviewStep(state, vm, asleep, onResetIdentity, txt, bold)
        }
    }
}

/** Polaroid-style frame: [content] is the picture window, below it a caption strip with the step marks. */
@Composable
private fun InstantFrame(step: CaptureStep, caption: String, bold: androidx.compose.ui.text.TextStyle, content: @Composable () -> Unit) {
    val (frame, ink) = frameColors()
    val p = LocalPalette.current
    Column(Modifier.fillMaxWidth().widthIn(max = 420.dp).background(frame).border(1.dp, p.ink).padding(10.dp)) {
        Box(Modifier.fillMaxWidth().aspectRatio(3f / 4f).border(1.dp, ink).background(Color.Black)) { content() }
        Row(Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(caption, style = bold.copy(color = ink), modifier = Modifier.weight(1f))
            val done = PostLogic.stepsDone(step)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for (i in 1..2) Box(Modifier.size(12.dp).border(1.dp, ink).background(if (i <= done) ink else frame))
            }
        }
    }
}

@Composable
private fun CaptureStepView(step: CaptureStep, vm: PostViewModel, txt: androidx.compose.ui.text.TextStyle, bold: androidx.compose.ui.text.TextStyle) {
    val ctx = LocalContext.current
    val hasFront = remember { ctx.packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_FRONT) }
    val hasAny = remember { ctx.packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY) }
    if (!hasAny) {
        Text("NO CAMERA ON THIS PHONE.", style = bold)
        return
    }
    // Selfie held for ~1 s before moving on so it can be retaken; keyed by step so rotation keeps it only in this composition.
    var pending by remember(step) { mutableStateOf<ByteArray?>(null) }
    var error by remember(step) { mutableStateOf<String?>(null) }
    val front = CaptureSteps.cameraFor(step) == true && hasFront
    if (step == CaptureStep.SELFIE && !hasFront) Text("NO FRONT CAMERA: USING THE BACK ONE.", style = txt)
    val held = pending
    val ink = LocalPalette.current.ink
    if (held != null && step == CaptureStep.SELFIE) {
        LaunchedEffect(held) { delay(CaptureSteps.AUTO_ADVANCE_MS); vm.onCaptured(step, held) }
        val progress = remember(held) { androidx.compose.animation.core.Animatable(0f) }
        LaunchedEffect(held) {
            progress.animateTo(1f, androidx.compose.animation.core.tween(CaptureSteps.AUTO_ADVANCE_MS.toInt(), easing = androidx.compose.animation.core.LinearEasing))
        }
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            InstantFrame(step, "SELFIE TAKEN. REAR NEXT...", bold) {
                Thumb(held, Modifier.fillMaxSize())
                Box(Modifier.align(Alignment.BottomStart).fillMaxWidth(progress.value).height(4.dp).background(Color.White))
            }
        }
        OutlineButton("RETAKE SELFIE", { pending = null }, Modifier.fillMaxWidth(), minHeight = 56.dp)
    } else {
        CameraView(step, front, error, { jpeg -> if (step == CaptureStep.SELFIE) pending = jpeg else vm.onCaptured(step, jpeg) }, { error = it }, bold)
    }
}

@Composable
private fun CameraView(step: CaptureStep, front: Boolean, error: String?, onJpeg: (ByteArray) -> Unit, onError: (String) -> Unit, bold: androidx.compose.ui.text.TextStyle) {
    val p = LocalPalette.current
    val ctx = LocalContext.current
    val activity = ctx as? ComponentActivity
    if (activity == null) { Text("CAMERA UNAVAILABLE.", style = body(), color = p.ink); return }
    val controller = remember(front) {
        LifecycleCameraController(ctx).apply {
            setEnabledUseCases(CameraController.IMAGE_CAPTURE)
            cameraSelector = if (front) androidx.camera.core.CameraSelector.DEFAULT_FRONT_CAMERA else androidx.camera.core.CameraSelector.DEFAULT_BACK_CAMERA
        }
    }
    var capturing by remember(front) { mutableStateOf(false) }
    // Released when the step changes, the flow closes, or the activity stops (lifecycle-bound).
    DisposableEffect(controller) {
        runCatching { controller.bindToLifecycle(activity) }.onFailure { onError("CAMERA FAILED - GO BACK AND TRY AGAIN") }
        onDispose { runCatching { controller.unbind() } }
    }
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        InstantFrame(step, PostLogic.stepLabel(step), bold) {
            AndroidView(
                factory = { c -> PreviewView(c).apply { scaleType = PreviewView.ScaleType.FIT_CENTER; this.controller = controller } },
                modifier = Modifier.fillMaxSize(),
            )
            // Capture feedback: the window flashes to a thick white edge while the shot is taken.
            if (capturing) Box(Modifier.fillMaxSize().border(6.dp, Color.White))
        }
    }
    error?.let { Text(it, style = body().copy(fontWeight = FontWeight.Bold), color = p.ink) }
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        ShutterButton(
            if (capturing) "..." else "SNAP", "Take photo", !capturing,
            {
                if (!capturing) {
                    capturing = true
                    val out = ByteArrayOutputStream()
                    try {
                        controller.takePicture(
                            ImageCapture.OutputFileOptions.Builder(out).build(),
                            ContextCompat.getMainExecutor(ctx),
                            object : ImageCapture.OnImageSavedCallback {
                                override fun onImageSaved(r: ImageCapture.OutputFileResults) {
                                    capturing = false
                                    val b = out.toByteArray()
                                    if (b.isEmpty()) onError("COULD NOT TAKE PHOTO - TRY AGAIN") else onJpeg(b)
                                }
                                override fun onError(e: ImageCaptureException) {
                                    capturing = false
                                    onError("COULD NOT TAKE PHOTO - TRY AGAIN")
                                }
                            },
                        )
                    } catch (_: Exception) {
                        capturing = false
                        onError("COULD NOT TAKE PHOTO - TRY AGAIN")
                    }
                }
            },
            diameter = 96.dp,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ReviewStep(
    state: PostUiState, vm: PostViewModel, asleep: Boolean, onResetIdentity: () -> Unit,
    txt: androidx.compose.ui.text.TextStyle, bold: androidx.compose.ui.text.TextStyle,
) {
    val p = LocalPalette.current
    val (frame, ink) = frameColors()
    val sending = state.send.phase == SendPhase.SENDING
    val photos = remember(state.step, state.swapped) { vm.photos() }
    val check = state.check
    LaunchedEffect(Unit) { vm.loadGroups() }
    val names = remember(state.audience, state.friends, state.customIds, state.group, state.myId) {
        if (state.group != null) state.groupOthers.map { it.name.uppercase() }
        else if (state.groupGone) emptyList()
        else PostLogic.recipientNames(state.audience, state.friends, state.customIds)
    }
    // Polaroid preview: the "rear" slot is the picture, the "selfie" slot a small inset (as on the Moments page).
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        Column(Modifier.fillMaxWidth().widthIn(max = 420.dp).background(frame).border(1.dp, p.ink).padding(10.dp)) {
            Box(Modifier.fillMaxWidth().aspectRatio(3f / 4f).border(1.dp, ink).background(frame)) {
                photos.second?.let { Thumb(it, Modifier.fillMaxSize()) }
                photos.first?.let {
                    Box(Modifier.align(Alignment.BottomEnd).padding(6.dp).fillMaxWidth(PostLogic.INSET_WIDTH).aspectRatio(3f / 4f).background(frame).border(1.dp, ink).padding(3.dp)) {
                        Thumb(it, Modifier.fillMaxSize())
                    }
                }
            }
            Text(
                if (names.isEmpty()) "TO: NO ONE YET" else "TO: " + PostLogic.namesLine(names),
                style = bold.copy(color = ink), modifier = Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 4.dp),
            )
        }
    }
    PhotoActions(photos, state, vm, frame, ink, bold)
    Text("AUDIENCE", style = bold)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf(AudienceKind.ALL to "ALL", AudienceKind.CLOSE to "CLOSE", AudienceKind.CUSTOM to "CUSTOM").forEach { (k, label) ->
            Pill(label, state.groupId == null && state.audience == k) { vm.setAudience(k) }
        }
        state.groups.forEach { g -> Pill(g.name.uppercase(), state.group?.id == g.id) { vm.setGroup(g.id) } }
    }
    if (state.groupId == null && state.audience == AudienceKind.CUSTOM) {
        if (state.friends.isEmpty()) Text("NO FRIENDS YET - ADD ONE FIRST", style = txt)
        state.friends.forEach { f ->
            val on = f.id in state.customIds
            Row(
                Modifier.fillMaxWidth().heightIn(min = 48.dp).border(1.dp, p.ink).clickable(role = Role.Checkbox, onClickLabel = "Toggle ${f.nickname}") {
                    vm.setCustom(FriendsLogic.toggle(state.customIds, f.id))
                }.padding(horizontal = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(22.dp).border(1.dp, p.ink), contentAlignment = Alignment.Center) { if (on) Text("X", style = bold) }
                Text(f.nickname.uppercase(), style = txt, modifier = Modifier.padding(start = 12.dp))
            }
        }
    } else if (names.isNotEmpty()) {
        Text(names.joinToString(", "), style = txt)
    }
    check.message?.let { Text(it, style = bold) }
    state.send.message?.let { Text(it, style = bold) }
        val canSend = check.canSend && !sending && !asleep
    val label = if (asleep) PostLogic.SLEEP_TEXT else PostLogic.sendButtonLabel(state.send.phase, check.canSend, check.count)
    // Prominent SEND: inverted (filled) when active, dashed when not.
    val on = canSend
    Box(
        Modifier.fillMaxWidth().heightIn(min = 64.dp).then(if (on) Modifier.background(p.ink) else Modifier)
            .border(1.dp, p.ink).clickable(enabled = canSend, role = Role.Button, onClick = { vm.send(asleep) }).padding(12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, style = bold.copy(fontSize = 16.sp), color = if (on) p.background else p.ink, textAlign = TextAlign.Center)
    }
    OutlineButton("RETAKE", { vm.retakeAll() }, Modifier.fillMaxWidth(), enabled = !sending)
}

/** SWAP (large picture and inset) and SAVE (the preview as shown, to the gallery). */
@Composable
private fun PhotoActions(
    photos: Pair<ByteArray?, ByteArray?>, state: PostUiState, vm: PostViewModel,
    frame: Color, ink: Color, bold: androidx.compose.ui.text.TextStyle,
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var saving by remember { mutableStateOf(false) }
    var saved by remember(state.swapped) { mutableStateOf<Boolean?>(null) }
    val (inset, large) = photos
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlineButton("SWAP", { vm.swap() }, Modifier.weight(1f), enabled = PostLogic.canSwap(state.step, state.send.phase))
        OutlineButton(if (saving) "SAVING..." else "SAVE", {
            if (!saving && inset != null && large != null) {
                saving = true
                saved = null
                scope.launch {
                    saved = withContext(Dispatchers.IO) { GallerySaver(ctx).save(large, inset, frame.toArgb(), ink.toArgb()) }
                    saving = false
                }
            }
        }, Modifier.weight(1f), enabled = !saving && inset != null && large != null)
    }
    saved?.let { Text(if (it) "SAVED" else "COULD NOT SAVE", style = bold) }
}

@Composable
private fun Thumb(bytes: ByteArray, modifier: Modifier) {
    val bmp by androidx.compose.runtime.produceState<android.graphics.Bitmap?>(null, bytes) {
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { decodeJpegCapped(bytes, 1024) }
    }
    val b = bmp
    if (b != null) Image(b.asImageBitmap(), "Photo preview", modifier, contentScale = ContentScale.Fit)
    else Text("PHOTO TAKEN", style = body(), color = LocalPalette.current.ink)
}
