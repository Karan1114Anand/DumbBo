package com.dumbbo.ui.moments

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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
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
import com.dumbbo.data.moments.AccountState
import com.dumbbo.data.moments.RemoteProfile
import com.dumbbo.data.moments.UserSummary
import com.dumbbo.domain.moments.Group
import com.dumbbo.ui.theme.LocalPalette
import com.dumbbo.ui.theme.MonoFont

/**
 * Full-screen friends: sign-in and profile when needed, then search, requests, friends, the custom list, groups and
 * the account. Back is handled by the caller.
 */
@Composable
fun FriendsScreen(state: FriendsUiState, vm: FriendsViewModel, onBack: () -> Unit) {
    val p = LocalPalette.current
    LaunchedEffect(Unit) { vm.load() }
    val txt = TextStyle(fontFamily = MonoFont, fontSize = 13.sp, color = p.ink)
    val bold = txt.copy(fontWeight = FontWeight.Bold)

    Column(
        Modifier.fillMaxSize().background(p.background).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlineButton("‹ BACK", onBack, description = "Back")
            Text("FRIENDS", style = bold.copy(fontSize = 18.sp), modifier = Modifier.weight(1f).padding(start = 12.dp))
        }
        state.extra.message?.let { Text(it, style = bold) }

        when (val a = state.account) {
            AccountState.Loading -> Text("LOADING...", style = txt)
            AccountState.Unreachable -> {
                Text("NO CONNECTION", style = txt)
                OutlineButton("RETRY", vm::load)
            }
            AccountState.SignedOut -> AuthForm(state.extra, vm, txt, bold)
            AccountState.NeedsProfile -> {
                ProfileForm(null, state.extra, vm, txt, bold) {}
                OutlineButton("SIGN OUT", vm::signOut, enabled = !state.extra.busy)
            }
            is AccountState.Ready -> SignedIn(state, a.profile, vm, txt, bold)
        }
    }
}

@Composable
private fun SignedIn(state: FriendsUiState, me: RemoteProfile, vm: FriendsViewModel, txt: TextStyle, bold: TextStyle) {
    val p = LocalPalette.current
    val e = state.extra
    var query by rememberSaveable { mutableStateOf("") }
    var confirmRemove by rememberSaveable { mutableStateOf<String?>(null) }
    var editing by rememberSaveable { mutableStateOf(false) }

    Section("ADD FRIEND", bold) {
        Field(query, { query = it.take(254) }, "USERNAME, EMAIL OR PHONE", txt)
        OutlineButton("SEARCH", { vm.search(query) }, enabled = query.isNotBlank() && !e.busy)
        e.results?.let { found ->
            if (found.isEmpty()) Text("NOBODY FOUND - IT MUST MATCH EXACTLY", style = txt)
            found.forEach { u ->
                UserRow(u, txt) {
                    if (state.friends.any { it.id == u.userId }) Text("FRIEND", style = txt, modifier = Modifier.padding(end = 10.dp))
                    else SmallAction("SEND REQUEST", enabled = !e.busy) { vm.sendRequest(u.userId) }
                }
            }
        }
    }

    Section("REQUESTS", bold) {
        if (e.incoming.isEmpty() && e.outgoing.isEmpty()) Text("NONE", style = txt)
        e.incoming.forEach { u ->
            UserRow(u, txt) {
                SmallAction("ACCEPT", enabled = !e.busy) { vm.accept(u.userId) }
                SmallAction("DECLINE", enabled = !e.busy) { vm.decline(u.userId) }
            }
        }
        e.outgoing.forEach { u ->
            UserRow(u, txt) { SmallAction("CANCEL", enabled = !e.busy) { vm.cancel(u.userId) } }
        }
    }

    Section(FriendsLogic.capText(state.friends.size), bold) {
        if (state.friends.isEmpty()) Text("NO FRIENDS YET", style = txt)
        state.friends.forEach { f ->
            Column(Modifier.fillMaxWidth().border(1.dp, p.ink).padding(start = 10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(f.nickname.uppercase(), style = txt, maxLines = 1, modifier = Modifier.weight(1f))
                    SmallAction(if (f.close) "CLOSE: ON" else "CLOSE: OFF") { vm.setClose(f.id, !f.close) }
                    SmallAction("REMOVE") { confirmRemove = f.id }
                }
                if (confirmRemove == f.id) Confirm("REMOVE ${f.nickname.uppercase()}?", txt, { confirmRemove = null }) { vm.remove(f.id) }
            }
        }
    }

    if (state.friends.isNotEmpty()) Section("CUSTOM LIST", bold) {
        Text("PICKED FRIENDS FOR AUDIENCE: CUSTOM", style = txt)
        state.friends.forEach { f ->
            CheckLine(f.nickname, f.id in state.customIds, txt) { vm.setCustom(FriendsLogic.toggle(state.customIds, f.id)) }
        }
    }

    GroupsSection(state, me.userId, vm, txt, bold)

    Section("MY ACCOUNT", bold) {
        if (editing) {
            ProfileForm(me, e, vm, txt, bold) { editing = false }
            OutlineButton("CANCEL", { editing = false })
        } else {
            Text("@${me.username}", style = bold)
            Text(listOfNotNull(me.name, me.email.ifBlank { null }, me.phone).joinToString("\n"), style = txt)
            Text(if (me.searchable) "OTHERS CAN SEARCH FOR YOU" else "HIDDEN FROM SEARCH", style = txt)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlineButton("EDIT", { editing = true })
                OutlineButton("SIGN OUT", vm::signOut, enabled = !e.busy)
            }
        }
    }
}

@Composable
private fun UserRow(u: UserSummary, style: TextStyle, actions: @Composable () -> Unit) {
    Column(Modifier.fillMaxWidth().border(1.dp, LocalPalette.current.ink).padding(start = 10.dp, top = 6.dp)) {
        Text("${u.name.uppercase()}  @${u.username}", style = style)
        Row(verticalAlignment = Alignment.CenterVertically) { actions() }
    }
}

@Composable
internal fun Confirm(question: String, style: TextStyle, onDone: () -> Unit, onYes: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(question, style = style, modifier = Modifier.weight(1f))
        SmallAction("YES") { onDone(); onYes() }
        SmallAction("NO") { onDone() }
    }
}

@Composable
internal fun CheckLine(name: String, on: Boolean, style: TextStyle, onToggle: () -> Unit) {
    val p = LocalPalette.current
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(role = Role.Checkbox, onClickLabel = "Toggle $name", onClick = onToggle),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(22.dp).border(1.dp, p.ink), contentAlignment = Alignment.Center) {
            if (on) Text("X", style = style.copy(fontWeight = FontWeight.Bold))
        }
        Text(name.uppercase(), style = style, modifier = Modifier.padding(start = 12.dp))
    }
}

@Composable
internal fun Section(title: String, style: TextStyle, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title, style = style)
        content()
    }
}

@Composable
internal fun SmallAction(label: String, enabled: Boolean = true, onClick: () -> Unit) {
    Box(
        Modifier.heightIn(min = 48.dp).widthIn(min = 48.dp).clickable(enabled = enabled, role = Role.Button, onClick = onClick).padding(horizontal = 10.dp),
        contentAlignment = Alignment.Center,
    ) { Text(label, fontFamily = MonoFont, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = LocalPalette.current.ink) }
}
