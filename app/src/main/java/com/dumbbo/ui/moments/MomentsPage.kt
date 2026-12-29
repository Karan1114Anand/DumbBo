package com.dumbbo.ui.moments

import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.offset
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
 * Pager page 3. [active] is true only while this page is the one showing (refresh and seen-marking wait for it).
 * [onPost] opens the camera flow (Task 3); while null a dashed `COMING NEXT` button stands in. [onUnsend] gets the id of
 * the owner's last Moment; the page asks for a YES/NO confirm first (Task 3 may replace it with an audience picker).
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
    /** The Home clock (same as the Walkman page), shown only when the page is tall enough. */
    header: (@Composable () -> Unit)? = null,
    modifier: Modifier = Modifier,
    nowMillis: () -> Long = System::currentTimeMillis,
) {
    val p = LocalPalette.current
    LaunchedEffect(active, state.enabled, state.configured) { if (active) onRefresh() }
    // Like the Walkman page: the clock header only when there is room and the font is not enlarged; the page scrolls.
    androidx.compose.foundation.layout.BoxWithConstraints(modifier.fillMaxSize()) {
        val showHeader = header != null && maxHeight >= 520.dp && androidx.compose.ui.platform.LocalDensity.current.fontScale <= 1.3f
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
            if (showHeader) Box(Modifier.padding(top = com.dumbbo.ui.home.CLOCK_TOP_OFFSET).align(Alignment.CenterHorizontally)) { header!!() }
            Spacer(Modifier.height(if (showHeader) 16.dp else 8.dp))
            Column(
                Modifier.fillMaxWidth().cameraBody()
                    .padding(start = CAM_PAD, end = CAM_DIAL + CAM_PAD, top = CAM_TOP_DECO + 6.dp, bottom = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                CameraPanelTop()
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("MOMENTS", fontFamily = MonoFont, fontWeight = FontWeight.Bold, fontSize = 18.sp, color = p.ink, modifier = Modifier.weight(1f))
                    if (state.configured && state.enabled) CamPill("Friends", "FRIENDS", true, onOpenFriends)
                }
                when {
                    !state.configured -> Text("MOMENTS IS NOT SET UP IN THIS BUILD.", style = body(), color = p.ink)
                    !state.enabled -> {
                        Text(
                            "MOMENTS: share a selfie + rear photo with close friends. Photos are encrypted. Needs internet and camera.".uppercase(),
                            style = body(), color = p.ink,
                        )
                        CamPill("Turn on Moments", "TURN ON", true, onTurnOn, Modifier.fillMaxWidth())
                    }
                    else -> EnabledContent(state, active, onOpenFriends, onSeen, onPost, onUnsend, onResetIdentity, onRefresh, nowMillis, recipients, onLoadRecipients, onCloseRecipients, asleep)
                }
            }
            Spacer(Modifier.height(8.dp))
        }
    }
}

@Composable
internal fun body() = androidx.compose.ui.text.TextStyle(fontFamily = MonoFont, fontSize = 13.sp)

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun androidx.compose.foundation.layout.ColumnScope.EnabledContent(
    state: MomentsUiState,
    active: Boolean,
    onOpenFriends: () -> Unit,
    onSeen: (String) -> Unit,
    onPost: (() -> Unit)?,
    onUnsend: (String, UnsendTarget) -> Unit,
    onResetIdentity: () -> Unit,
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
    val index = if (order.isEmpty()) 0 else {
        val i = currentId?.let { order.indexOf(it) } ?: -1
        if (i >= 0) i else MomentsLogic.startIndex(order.mapNotNull { byId[it]?.moment })
    }
    val current = order.getOrNull(index)?.let { byId[it] }
    // Mark seen only when it has really been shown for a second, once.
    // Only while the activity is RESUMED (screen off or app switched = not seen).
    val owner = androidx.compose.ui.platform.LocalContext.current as? androidx.activity.ComponentActivity
    var resumed by remember { mutableStateOf(owner?.lifecycle?.currentState?.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED) ?: true) }
    androidx.compose.runtime.DisposableEffect(owner) {
        val obs = androidx.lifecycle.LifecycleEventObserver { _, e ->
            if (e == androidx.lifecycle.Lifecycle.Event.ON_RESUME) resumed = true
            if (e == androidx.lifecycle.Lifecycle.Event.ON_PAUSE) resumed = false
        }
        owner?.lifecycle?.addObserver(obs)
        onDispose { owner?.lifecycle?.removeObserver(obs) }
    }
    LaunchedEffect(current?.moment?.id, current?.moment?.seenAtMillis == null, active, resumed) {
        val c = current
        if (active && resumed && c != null && c.moment.seenAtMillis == null) {
            delay(SEEN_AFTER_MS)
            onSeen(c.moment.id)
        }
    }

    state.status?.let { msg ->
        Text(msg, style = body().copy(fontWeight = FontWeight.Bold), color = p.ink)
        if (state.sessionLost) CamPill("Sign in", "SIGN IN", true, onOpenFriends) else CamPill("Retry", "RETRY", true, onRefresh)
    }

    // The polaroid comes out of the slot, slightly overlapping it.
    PhotoSlot()
    if (current == null) {
        Text(if (state.refreshing) "LOADING..." else "NO MOMENTS YET", style = body(), color = p.ink, modifier = Modifier.padding(vertical = 12.dp))
    } else {
        val unseenCount = state.moments.count { it.moment.seenAtMillis == null }
        Polaroid(
            rear = current.rear, selfie = current.selfie,
            caption = MomentsLogic.caption(current.senderNickname, now - current.moment.createdAtMillis, current.groupName),
            stacked = unseenCount > 1,
            modifier = Modifier.align(Alignment.CenterHorizontally).offset(y = (-14).dp),
        )
    }

    // Controls: previous, the big round shutter, next; the counter sits under them.
    val postOn = !asleep && onPost != null
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        CamPill("Previous moment", "‹", index > 0 && current != null, { currentId = order[(index - 1).coerceAtLeast(0)] })
        ShutterButton("POST", "Post a moment", postOn, { onPost?.invoke() })
        CamPill("Next moment", "›", current != null && index < order.lastIndex, { currentId = order[(index + 1).coerceAtMost(order.lastIndex)] })
    }
    Text(
        if (asleep) PostLogic.SLEEP_TEXT else MomentsLogic.counter(index, order.size),
        style = body().copy(fontWeight = if (asleep) FontWeight.Bold else FontWeight.Normal), color = p.ink,
        textAlign = androidx.compose.ui.text.style.TextAlign.Center, modifier = Modifier.fillMaxWidth(),
    )

    // Film strip: one outlined square per friend, ● when that friend has something unseen.
    if (state.friends.isNotEmpty()) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            state.friends.forEach { f ->
                val unseen = state.unseenByFriend[f.id] == true
                val target = state.moments.filter { it.moment.senderId == f.id }.let { l ->
                    l.firstOrNull { it.moment.seenAtMillis == null } ?: l.lastOrNull()
                }
                Box(
                    Modifier.heightIn(min = 48.dp).widthIn(min = 48.dp).border(1.dp, p.ink)
                        .clickable(enabled = target != null, role = Role.Button) { currentId = target?.moment?.id }
                        .padding(horizontal = 8.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(f.nickname.uppercase() + if (unseen) " ●" else "", style = body(), color = p.ink, maxLines = 1)
                }
            }
        }
    }

    state.ownLast?.let { own ->
        var picking by rememberSaveable(own.moment.id) { mutableStateOf(false) }
        Row(Modifier.fillMaxWidth().border(1.dp, p.ink, androidx.compose.foundation.shape.RoundedCornerShape(8.dp)).padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(MomentsLogic.yourLastText(now - own.moment.createdAtMillis), style = body(), color = p.ink, modifier = Modifier.weight(1f))
            TextAction("UNSEND") { picking = true; onLoadRecipients(own.moment.id) }
        }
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
    Column(Modifier.fillMaxWidth().border(1.dp, p.ink).padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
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
        Modifier.heightIn(min = 48.dp).border(1.dp, p.ink).background(if (selected) p.ink else p.background)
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
    Box(Modifier.heightIn(min = 48.dp).widthIn(min = 48.dp).clickable(role = Role.Button, onClick = onClick).padding(horizontal = 12.dp), contentAlignment = Alignment.Center) {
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
        drawRect(p.ink, size = Size(size.width, size.height), style = Stroke(1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f))))
    } else Modifier.border(1.dp, p.ink)
    Box(
        modifier.heightIn(min = minHeight).widthIn(min = minWidth).then(outline)
            .then(if (description != null) Modifier.semantics { contentDescription = description } else Modifier)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick).padding(horizontal = 14.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, fontFamily = MonoFont, fontSize = 14.sp, fontWeight = FontWeight.Bold, color = p.ink, textAlign = TextAlign.Center)
    }
}
