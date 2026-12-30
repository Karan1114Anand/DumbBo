package com.dumbbo.ui.moments

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.dumbbo.data.moments.VisibleMoment
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dumbbo.ui.theme.LocalPalette
import com.dumbbo.ui.theme.MonoFont
import kotlinx.coroutines.delay

/** A Moment must be on screen this long before it counts as seen. */
private const val SEEN_AFTER_MS = 1_000L

/**
 * Pager page 3: the camera with the current Moment coming out of it, `‹ POST ›`, previews of friends' Moments and
 * the owner's last one. [active] is true only while this page is the one showing (refresh and seen-marking wait
 * for it). [onUnsend] gets the id of the owner's last Moment.
 */
@Composable
fun MomentsPage(
    state: MomentsUiState,
    active: Boolean,
    onTurnOn: () -> Unit,
    onRefresh: () -> Unit,
    onSeen: (String) -> Unit,
    onOpenFriends: () -> Unit,
    onPost: (() -> Unit)?,
    onUnsend: (String, UnsendTarget) -> Unit,
    onResetIdentity: () -> Unit,
    recipients: RecipientsUi = RecipientsUi.Idle,
    onLoadRecipients: (String) -> Unit = {},
    onCloseRecipients: () -> Unit = {},
    /** True in Sleep: receiving and viewing only. */
    asleep: Boolean = false,
    modifier: Modifier = Modifier,
    nowMillis: () -> Long = System::currentTimeMillis,
) {
    val p = LocalPalette.current
    LaunchedEffect(active, state.enabled, state.configured) { if (active) onRefresh() }
    Column(
        modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(Modifier.fillMaxWidth().heightIn(min = 48.dp), contentAlignment = Alignment.Center) {
            Text("MOMENTS", fontFamily = MonoFont, fontWeight = FontWeight.Bold, fontSize = 20.sp, color = p.ink)
            if (state.configured && state.enabled) FriendsPill(onOpenFriends, Modifier.align(Alignment.CenterEnd))
        }
        when {
            !state.configured -> CameraBox { Text("MOMENTS IS NOT SET UP IN THIS BUILD.", style = body(), color = p.ink) }
            !state.enabled -> CameraBox {
                Text(
                    "MOMENTS: share a selfie + rear photo with close friends. Photos are encrypted. Needs internet and camera.".uppercase(),
                    style = body(), color = p.ink, textAlign = TextAlign.Center,
                )
                OutlineButton("TURN ON", onTurnOn, Modifier.fillMaxWidth(), description = "Turn on Moments")
            }
            else -> EnabledContent(state, active, onOpenFriends, onSeen, onPost, onUnsend, onRefresh, nowMillis, recipients, onLoadRecipients, onCloseRecipients, asleep)
        }
    }
}

@Composable
internal fun body() = androidx.compose.ui.text.TextStyle(fontFamily = MonoFont, fontSize = 13.sp)

private val CARD = RoundedCornerShape(12.dp)

@Composable
private fun FriendsPill(onClick: () -> Unit, modifier: Modifier = Modifier) {
    val ink = LocalPalette.current.ink
    Box(
        modifier.heightIn(min = 48.dp).clickable(role = Role.Button, onClickLabel = "Friends", onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            "FRIENDS", style = body().copy(fontSize = 11.sp), color = ink, maxLines = 1,
            modifier = Modifier.border(1.dp, ink, RoundedCornerShape(50)).padding(horizontal = 12.dp, vertical = 6.dp),
        )
    }
}

/** Space under the camera outline that the polaroid hangs into. */
private val OVERHANG = 32.dp

/** The instant camera: a rounded outline with its name, finder, lens and photo slot, then [content]. */
@Composable
private fun CameraBox(content: @Composable ColumnScope.() -> Unit) {
    val ink = LocalPalette.current.ink
    val paper = LocalPalette.current.background
    Column(
        Modifier.fillMaxWidth().widthIn(max = 420.dp)
            .drawBehind {
                // Bold outline over a solid drop shadow, so the camera stands off the page.
                val sw = 3.dp.toPx()
                val lift = 6.dp.toPx()
                val body = Size(size.width - lift - sw, size.height - OVERHANG.toPx() - lift - sw)
                val corner = CornerRadius(28.dp.toPx())
                drawRoundRect(ink, Offset(sw / 2 + lift, sw / 2 + lift), body, corner)
                drawRoundRect(paper, Offset(sw / 2, sw / 2), body, corner)
                drawRoundRect(ink, Offset(sw / 2, sw / 2), body, corner, style = Stroke(sw))
            }
            .padding(horizontal = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(Modifier.fillMaxWidth().padding(top = 14.dp).clearAndSetSemantics { }, verticalAlignment = Alignment.CenterVertically) {
            Spacer(Modifier.weight(1f))
            Spacer(Modifier.size(14.dp).border(1.5.dp, ink, CircleShape))
        }
        Spacer(
            Modifier.size(76.dp).clearAndSetSemantics { }.drawBehind {
                val line = Stroke(1.5.dp.toPx())
                drawCircle(ink, size.width / 2 - line.width, style = line)
                drawCircle(ink, size.width * 0.31f, style = line)
                drawCircle(ink, size.width * 0.11f)
            },
        )
        Spacer(Modifier.fillMaxWidth(0.82f).height(7.dp).background(ink, RoundedCornerShape(50)))
        content()
        Spacer(Modifier.height(OVERHANG + 4.dp))
    }
}

@Composable
private fun rememberResumed(): Boolean {
    val owner = androidx.compose.ui.platform.LocalContext.current as? androidx.activity.ComponentActivity
    var resumed by remember { mutableStateOf(owner?.lifecycle?.currentState?.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED) ?: true) }
    DisposableEffect(owner) {
        val obs = androidx.lifecycle.LifecycleEventObserver { _, e ->
            if (e == androidx.lifecycle.Lifecycle.Event.ON_RESUME) resumed = true
            if (e == androidx.lifecycle.Lifecycle.Event.ON_PAUSE) resumed = false
        }
        owner?.lifecycle?.addObserver(obs)
        onDispose { owner?.lifecycle?.removeObserver(obs) }
    }
    return resumed
}

/** Marks [moment] seen once it has really been shown for a second while the activity is RESUMED. */
@Composable
private fun MarkSeen(moment: VisibleMoment?, showing: Boolean, onSeen: (String) -> Unit) {
    val resumed = rememberResumed()
    LaunchedEffect(moment?.moment?.id, moment?.moment?.seenAtMillis == null, showing, resumed) {
        if (showing && resumed && moment != null && moment.moment.seenAtMillis == null) {
            delay(SEEN_AFTER_MS)
            onSeen(moment.moment.id)
        }
    }
}

/** A Moment large over everything; tap the small photo to swap, Back or CLOSE to leave. */
@Composable
private fun LargeMoment(moment: VisibleMoment, caption: String, onClose: () -> Unit) {
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        val p = LocalPalette.current
        Column(
            Modifier.fillMaxWidth().padding(16.dp).background(p.background, CARD).border(1.dp, p.ink, CARD)
                .verticalScroll(rememberScrollState()).padding(12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Polaroid(moment.rear, moment.selfie, caption, stacked = false)
            OutlineButton("CLOSE", onClose)
        }
    }
}

@Composable
private fun PostRow(canPrevious: Boolean, canNext: Boolean, canPost: Boolean, counter: String, onPrevious: () -> Unit, onNext: () -> Unit, onPost: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        RowKey("‹", "Previous moment", canPrevious, onPrevious)
        RowKey("POST", "Post a moment", canPost, onPost)
        RowKey("›", "Next moment", canNext, onNext)
        Text(counter, style = body().copy(fontSize = 15.sp, fontWeight = FontWeight.Bold), color = LocalPalette.current.ink, modifier = Modifier.padding(start = 8.dp))
    }
}

/** Bare text button, 48dp target; faint when it cannot be used. */
@Composable
private fun RowKey(label: String, description: String, enabled: Boolean, onClick: () -> Unit) {
    val ink = LocalPalette.current.ink
    Box(
        Modifier.heightIn(min = 48.dp).widthIn(min = 48.dp)
            .clickable(enabled = enabled, role = Role.Button, onClickLabel = description, onClick = onClick)
            .semantics { contentDescription = description }
            .padding(horizontal = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, style = body().copy(fontSize = 17.sp, fontWeight = FontWeight.Bold), color = if (enabled) ink else ink.copy(alpha = 0.3f))
    }
}

/** One box per friend Moment (rear photo, sender, ● when unseen), empty boxes up to four; scrolls sideways. */
@Composable
private fun PreviewRow(order: List<String>, byId: Map<String, VisibleMoment>, onOpen: (String) -> Unit) {
    val p = LocalPalette.current
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val gap = 8.dp
        val width = (maxWidth - gap * (MomentsLogic.PREVIEW_BOXES - 1)) / MomentsLogic.PREVIEW_BOXES
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(gap)) {
            MomentsLogic.previewSlots(order).forEach { id ->
                val m = id?.let { byId[it] }
                Column(Modifier.width(width), horizontalAlignment = Alignment.CenterHorizontally) {
                    val shape = RoundedCornerShape(8.dp)
                    Box(
                        Modifier.fillMaxWidth().aspectRatio(3f / 4f).border(1.dp, p.ink, shape).clip(shape)
                            .then(if (m == null) Modifier else Modifier.clickable(role = Role.Button, onClickLabel = "Open moment") { onOpen(m.moment.id) })
                            .padding(3.dp),
                    ) {
                        if (m != null) PhotoOrPlaceholder(m.rear, Modifier.fillMaxSize(), p.ink, p.background, maxSide = 320)
                    }
                    if (m != null) Text(
                        m.senderNickname.ifBlank { "FRIEND" }.uppercase() + if (m.moment.seenAtMillis == null) " ●" else "",
                        style = body().copy(fontSize = 10.sp), color = p.ink, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun EnabledContent(
    state: MomentsUiState,
    active: Boolean,
    onOpenFriends: () -> Unit,
    onSeen: (String) -> Unit,
    onPost: (() -> Unit)?,
    onUnsend: (String, UnsendTarget) -> Unit,
    onRefresh: () -> Unit,
    nowMillis: () -> Long,
    recipients: RecipientsUi,
    onLoadRecipients: (String) -> Unit,
    onCloseRecipients: () -> Unit,
    asleep: Boolean,
) {
    val p = LocalPalette.current
    // Ages are re-read every 30 s; the base time is the phone's, creation times are the server's.
    val now by produceState(nowMillis()) { while (true) { delay(30_000); value = nowMillis() } }
    val byId = remember(state.moments) { state.moments.associateBy { it.moment.id } }
    val orderHolder = remember { arrayOf(emptyList<String>()) }
    val order = remember(state.moments.map { it.moment.id }) {
        MomentsLogic.stableOrder(orderHolder[0], state.moments.map { it.moment.id }).also { orderHolder[0] = it }
    }
    var currentId by rememberSaveable { mutableStateOf<String?>(null) }
    var largeId by rememberSaveable { mutableStateOf<String?>(null) }
    var viewOwn by rememberSaveable { mutableStateOf(false) }
    val index = if (order.isEmpty()) 0 else {
        val i = currentId?.let { order.indexOf(it) } ?: -1
        if (i >= 0) i else MomentsLogic.startIndex(order.mapNotNull { byId[it]?.moment })
    }
    val current = order.getOrNull(index)?.let { byId[it] }
    val large = largeId?.let { byId[it] }
    MarkSeen(current, active, onSeen)
    MarkSeen(large, active, onSeen)
    fun captionOf(m: VisibleMoment, name: String = m.senderNickname) =
        MomentsLogic.caption(name, now - m.moment.createdAtMillis, m.groupName)

    state.status?.let { msg ->
        Text(msg, style = body().copy(fontWeight = FontWeight.Bold), color = p.ink)
        if (state.sessionLost) OutlineButton("SIGN IN", onOpenFriends) else OutlineButton("RETRY", onRefresh)
    }

    CameraBox {
        if (current == null) {
            Text(if (state.refreshing) "LOADING..." else "NO MOMENTS YET", style = body(), color = p.ink, modifier = Modifier.padding(vertical = 40.dp))
        } else {
            Polaroid(
                rear = current.rear, selfie = current.selfie, caption = captionOf(current),
                stacked = state.moments.count { it.moment.seenAtMillis == null } > 1,
                modifier = Modifier.fillMaxWidth(0.62f),
            )
        }
    }

    PostRow(
        canPrevious = current != null && index > 0,
        canNext = current != null && index < order.lastIndex,
        canPost = !asleep && onPost != null,
        counter = MomentsLogic.counter(index, order.size),
        onPrevious = { currentId = order[(index - 1).coerceAtLeast(0)] },
        onNext = { currentId = order[(index + 1).coerceAtMost(order.lastIndex)] },
        onPost = { onPost?.invoke() },
    )
    if (asleep) Text(PostLogic.SLEEP_TEXT, style = body().copy(fontWeight = FontWeight.Bold), color = p.ink, textAlign = TextAlign.Center)

    PreviewRow(order, byId) { largeId = it }
    if (large != null) LargeMoment(large, captionOf(large)) { largeId = null }

    state.ownLast?.let { own ->
        var picking by rememberSaveable(own.moment.id) { mutableStateOf(false) }
        FlowRow(horizontalArrangement = Arrangement.Center, modifier = Modifier.fillMaxWidth()) {
            Text(MomentsLogic.yourLastText(now - own.moment.createdAtMillis), style = body(), color = p.ink, modifier = Modifier.align(Alignment.CenterVertically))
            TextAction("· VIEW") { viewOwn = true }
            TextAction("· UNSEND") { picking = true; onLoadRecipients(own.moment.id) }
        }
        if (viewOwn) LargeMoment(own, captionOf(own, "You")) { viewOwn = false }
        if (picking) UnsendPicker(
            recipients = recipients,
            onRetry = { onLoadRecipients(own.moment.id) },
            onConfirm = { t -> picking = false; onCloseRecipients(); onUnsend(own.moment.id, t) },
            onCancel = { picking = false; onCloseRecipients() },
        )
    }
}

/** ALL FRIENDS or PICK FRIENDS (checkboxes from the people who still hold the Moment), then a confirm. */
@Composable
private fun UnsendPicker(
    recipients: RecipientsUi,
    onRetry: () -> Unit,
    onConfirm: (UnsendTarget) -> Unit,
    onCancel: () -> Unit,
) {
    val p = LocalPalette.current
    var everyone by rememberSaveable { mutableStateOf(true) }
    var picked by rememberSaveable { mutableStateOf(emptyList<String>()) }
    var confirm by rememberSaveable { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().border(1.dp, p.ink, CARD).padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("UNSEND", style = body().copy(fontWeight = FontWeight.Bold), color = p.ink)
        when (recipients) {
            RecipientsUi.Idle, RecipientsUi.Loading -> Text("LOADING...", style = body(), color = p.ink)
            is RecipientsUi.Failed -> {
                Text(recipients.message, style = body(), color = p.ink)
                OutlineButton("RETRY", onRetry)
            }
            is RecipientsUi.Loaded -> {
                val target = UnsendLogic.target(everyone, picked.toSet(), recipients.friends)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Pill("ALL FRIENDS", everyone) { everyone = true; confirm = false }
                    Pill("PICK FRIENDS", !everyone) { everyone = false; confirm = false }
                }
                if (!everyone) {
                    if (recipients.friends.isEmpty()) Text("NO ONE LEFT TO UNSEND FROM", style = body(), color = p.ink)
                    recipients.friends.forEach { f ->
                        val on = f.id in picked
                        Row(
                            Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(role = Role.Checkbox, onClickLabel = "Toggle ${f.nickname}") {
                                picked = if (on) picked - f.id else picked + f.id; confirm = false
                            },
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(Modifier.size(22.dp).border(1.dp, p.ink), contentAlignment = Alignment.Center) {
                                if (on) Text("X", style = body().copy(fontWeight = FontWeight.Bold), color = p.ink)
                            }
                            Text(f.nickname.uppercase(), style = body(), color = p.ink, modifier = Modifier.padding(start = 12.dp))
                        }
                    }
                }
                if (!confirm) {
                    OutlineButton("UNSEND", { confirm = true }, Modifier.fillMaxWidth(), enabled = target != UnsendTarget.Nothing)
                } else {
                    Text(if (everyone) "UNSEND FOR ALL?" else "UNSEND FOR PICKED?", style = body(), color = p.ink)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlineButton("YES", { onConfirm(target) })
                        OutlineButton("NO", { confirm = false })
                    }
                }
            }
        }
        OutlineButton("CANCEL", onCancel)
    }
}

@Composable
internal fun Pill(label: String, selected: Boolean, onClick: () -> Unit) {
    val p = LocalPalette.current
    Box(
        Modifier.heightIn(min = 48.dp).border(1.dp, p.ink, RoundedCornerShape(50)).clip(RoundedCornerShape(50)).background(if (selected) p.ink else p.background)
            .clickable(role = Role.RadioButton, onClick = onClick).padding(horizontal = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, style = body().copy(fontWeight = FontWeight.Bold), color = if (selected) p.background else p.ink, textAlign = TextAlign.Center)
    }
}

@Composable
internal fun ResetIdentity(onReset: () -> Unit) {
    var confirm by rememberSaveable { mutableStateOf(false) }
    if (!confirm) OutlineButton("RESET IDENTITY", { confirm = true })
    else Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("RESET? FRIENDS GO.", style = body(), color = LocalPalette.current.ink)
        OutlineButton("YES", { confirm = false; onReset() })
        OutlineButton("NO", { confirm = false })
    }
}

@Composable
private fun TextAction(label: String, onClick: () -> Unit) {
    Box(Modifier.heightIn(min = 48.dp).widthIn(min = 48.dp).clickable(role = Role.Button, onClick = onClick).padding(horizontal = 6.dp), contentAlignment = Alignment.Center) {
        Text(label, style = body().copy(fontWeight = FontWeight.Bold), color = LocalPalette.current.ink)
    }
}

/** Thin-outline mono button, at least 48dp tall; [dashed] + not [enabled] = placeholder look. */
@Composable
internal fun OutlineButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    dashed: Boolean = false,
    minHeight: androidx.compose.ui.unit.Dp = 48.dp,
    minWidth: androidx.compose.ui.unit.Dp = 48.dp,
    description: String? = null,
) {
    val p = LocalPalette.current
    val outline = if (dashed) Modifier.drawBehind {
        drawRoundRect(p.ink, cornerRadius = CornerRadius(size.height / 2), style = Stroke(1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f))))
    } else Modifier.border(1.dp, p.ink, RoundedCornerShape(50))
    Box(
        modifier.heightIn(min = minHeight).widthIn(min = minWidth).then(outline).clip(RoundedCornerShape(50))
            .then(if (description != null) Modifier.semantics { contentDescription = description } else Modifier)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick).padding(horizontal = 14.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, fontFamily = MonoFont, fontSize = 14.sp, fontWeight = FontWeight.Bold, color = p.ink, textAlign = TextAlign.Center)
    }
}
