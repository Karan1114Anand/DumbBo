package com.dumbbo.ui.moments

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.dumbbo.data.Settings
import com.dumbbo.data.SettingsRepository
import com.dumbbo.data.tryUpdate
import com.dumbbo.domain.AppMode
import com.dumbbo.ui.settings.CheckRow
import com.dumbbo.ui.theme.LocalPalette
import com.dumbbo.ui.theme.MonoFont
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * The slim root of Moments-only mode: the Moments page (no pager, clock or steps) and routes for Friends, Post and
 * Settings. Back from the root exits the app (no handler there).
 */
@Composable
fun MomentsOnlyRoot(
    momentsState: MomentsUiState,
    recipients: RecipientsUi,
    momentsVm: MomentsViewModel,
    friendsVm: FriendsViewModel,
    postVm: PostViewModel,
    settingsVm: MomentsOnlySettingsViewModel,
    momentsConfigured: Boolean,
    /** Incremented by the activity each time an intent asks to open the post flow (widget POST, nudge). */
    postRequests: Int,
    onPostConsumed: () -> Unit,
    /** Incremented when the widget polaroid is tapped: back to the Moments page itself. */
    momentsRequests: Int,
    onMomentsConsumed: () -> Unit,
) {
    var friendsOpen by rememberSaveable { mutableStateOf(false) }
    var postOpen by rememberSaveable { mutableStateOf(false) }
    var settingsOpen by rememberSaveable { mutableStateOf(false) }
    // Consume-once: the activity resets its counters, so a recreation (counter back at 0) never blocks the next request.
    LaunchedEffect(postRequests) {
        if (postRequests > 0) {
            friendsOpen = false; settingsOpen = false
            if (!postOpen) postVm.reset()
            postOpen = true
            onPostConsumed()
        }
    }
    LaunchedEffect(momentsRequests) {
        if (momentsRequests > 0) {
            friendsOpen = false; settingsOpen = false
            if (postOpen) { postOpen = false; postVm.reset() }
            onMomentsConsumed()
        }
    }
    BackHandler(enabled = postOpen || friendsOpen || settingsOpen) {
        when {
            postOpen -> { postOpen = false; postVm.reset() }
            friendsOpen -> friendsOpen = false
            settingsOpen -> settingsOpen = false
        }
    }
    Box(Modifier.fillMaxSize()) {
        when {
            postOpen -> {
                val postState by postVm.state.collectAsState()
                PostFlow(postState, postVm, asleep = false, onResetIdentity = momentsVm::resetIdentity, onClose = { postOpen = false })
            }
            friendsOpen -> {
                val friendsState by friendsVm.state.collectAsState()
                FriendsScreen(friendsState, friendsVm, onBack = { friendsOpen = false })
            }
            settingsOpen -> {
                val st by settingsVm.settings.collectAsState()
                MomentsOnlySettingsScreen(st, settingsVm, momentsConfigured, onResetIdentity = momentsVm::resetIdentity, onBack = { settingsOpen = false })
            }
            else -> Column(Modifier.fillMaxSize()) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), horizontalArrangement = Arrangement.End) {
                    OutlineButton("SETTINGS", onClick = { settingsOpen = true }, description = "Settings")
                }
                MomentsPage(
                    state = momentsState,
                    active = true,
                    onTurnOn = momentsVm::turnOn,
                    onRefresh = momentsVm::refresh,
                    onSeen = momentsVm::markSeen,
                    onOpenFriends = { friendsOpen = true },
                    onPost = { postVm.reset(); postOpen = true },
                    onUnsend = momentsVm::unsend,
                    onResetIdentity = momentsVm::resetIdentity,
                    recipients = recipients,
                    onLoadRecipients = momentsVm::loadRecipients,
                    onCloseRecipients = momentsVm::closeRecipients,
                    asleep = false, // no Sleep mode here
                    header = null,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

class MomentsOnlySettingsViewModel(private val repo: SettingsRepository) : ViewModel() {
    val settings: StateFlow<Settings?> = repo.settings.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    private fun update(transform: (Settings) -> Settings) { viewModelScope.launch { repo.tryUpdate(transform) } }

    /** A blank field (mid-edit) keeps the stored name. */
    fun setName(name: String) { val n = name.trim(); if (n.isNotEmpty()) update { it.copy(name = n) } }
    fun setMomentsEnabled(on: Boolean) = update { it.copy(momentsEnabled = on) }
    fun setWidgetShowPhoto(on: Boolean) = update { it.copy(widgetShowPhoto = on) }
    fun setMomentsNudge(on: Boolean) = update { it.copy(momentsNudge = on) }
    /** The launcher steps (Home role, apps...) run next if they never ran: see Settings.launcherSetupPending. */
    fun useAsLauncher() = update { it.copy(appMode = AppMode.LAUNCHER) }
}

@Composable
private fun MomentsOnlySettingsScreen(
    s: Settings?, vm: MomentsOnlySettingsViewModel, momentsConfigured: Boolean, onResetIdentity: () -> Unit, onBack: () -> Unit,
) {
    val p = LocalPalette.current
    val txt = TextStyle(fontFamily = MonoFont, fontSize = 13.sp, color = p.ink)
    val bold = txt.copy(fontWeight = FontWeight.Bold)
    Column(
        Modifier.fillMaxSize().background(p.background).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlineButton("‹ BACK", onBack, description = "Back")
            Text("SETTINGS", style = bold.copy(fontSize = 18.sp), modifier = Modifier.weight(1f).padding(start = 12.dp))
        }
        if (s == null) return@Column
        Text("NAME", style = bold)
        var name by rememberSaveable { mutableStateOf(s.name) }
        BasicTextField(
            value = name,
            onValueChange = { name = it; vm.setName(it) },
            singleLine = true,
            textStyle = txt,
            cursorBrush = SolidColor(p.ink),
            modifier = Modifier.fillMaxWidth(),
            decorationBox = { inner -> Box(Modifier.border(1.dp, p.ink).padding(horizontal = 12.dp, vertical = 14.dp)) { inner() } },
        )
        if (momentsConfigured) {
            CheckRow(if (s.momentsEnabled) "MOMENTS: ON" else "MOMENTS: OFF", s.momentsEnabled) { vm.setMomentsEnabled(!s.momentsEnabled) }
        }
        CheckRow("SHOW PHOTO ON WIDGET", s.widgetShowPhoto) { vm.setWidgetShowPhoto(!s.widgetShowPhoto) }
        CheckRow("DAILY MOMENT REMINDER", s.momentsNudge) { vm.setMomentsNudge(!s.momentsNudge) }
        if (momentsConfigured) {
            var confirmReset by rememberSaveable { mutableStateOf(false) }
            if (!confirmReset) {
                OutlineButton("RESET IDENTITY", { confirmReset = true })
            } else {
                Text("RESET IDENTITY? FRIENDS AND PHOTOS GO.", style = txt)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlineButton("YES", { confirmReset = false; onResetIdentity() })
                    OutlineButton("NO", { confirmReset = false })
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        var confirmMode by rememberSaveable { mutableStateOf(false) }
        if (!confirmMode) {
            OutlineButton("USE AS LAUNCHER", { confirmMode = true })
        } else {
            Text("USE AS LAUNCHER? DUMBBO WILL ASK A FEW QUESTIONS. FRIENDS AND MOMENTS STAY.", style = txt)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlineButton("YES", { confirmMode = false; vm.useAsLauncher() })
                OutlineButton("NO", { confirmMode = false })
            }
        }
    }
}
