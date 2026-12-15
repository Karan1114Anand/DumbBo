package com.dumbbo.ui.moments

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dumbbo.ui.theme.LocalPalette
import com.dumbbo.ui.theme.MonoFont

/** Full-screen friends: my code, add by code, requests, friends (CLOSE, REMOVE) and the custom list. Back is handled by the caller. */
@Composable
fun FriendsScreen(state: FriendsUiState, vm: FriendsViewModel, onBack: () -> Unit) {
    val p = LocalPalette.current
    val ctx = LocalContext.current
    LaunchedEffect(Unit) { vm.load() }
    val txt = TextStyle(fontFamily = MonoFont, fontSize = 13.sp, color = p.ink)
    val bold = txt.copy(fontWeight = FontWeight.Bold)
    var pasted by rememberSaveable { mutableStateOf("") }
    var confirmRemove by rememberSaveable { mutableStateOf<String?>(null) }

    Column(Modifier.fillMaxSize().background(p.background).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlineButton("‹ BACK", onBack, description = "Back")
            Text("FRIENDS", style = bold.copy(fontSize = 18.sp), modifier = Modifier.weight(1f).padding(start = 12.dp))
        }
        state.message?.let { Text(it, style = bold) }

        Section("MY CODE", bold) {
            val code = state.code
            if (code != null) {
                Text(FriendsLogic.groupCode(code), style = txt, modifier = Modifier.fillMaxWidth().border(1.dp, p.ink).padding(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlineButton("COPY", { copyToClipboard(ctx, code) })
                    OutlineButton("SHARE", { shareText(ctx, code) })
                }
            } else {
                Text(state.codeMessage ?: "LOADING...", style = txt)
                if (state.codeMessage != null) OutlineButton("RETRY", vm::load)
            }
        }

        Section("ADD FRIEND", bold) {
            BasicTextField(
                value = pasted, onValueChange = { pasted = it.take(800) },
                textStyle = txt, cursorBrush = SolidColor(p.ink), maxLines = 4,
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).border(1.dp, p.ink).padding(10.dp),
                decorationBox = { inner -> Box { if (pasted.isEmpty()) Text("PASTE FRIEND CODE", style = txt); inner() } },
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlineButton("PASTE", { clipboardText(ctx)?.let { pasted = it.take(800) } })
                OutlineButton("ADD", { vm.add(pasted); pasted = "" }, enabled = pasted.isNotBlank() && !state.busy)
            }
        }

        Section("PENDING REQUESTS", bold) {
            state.requestsMessage?.let { Text(it, style = txt); OutlineButton("RETRY", vm::load) }
            if (state.requests.isEmpty() && state.requestsMessage == null) Text("NONE", style = txt)
            state.requests.forEach { r ->
                Row(Modifier.fillMaxWidth().border(1.dp, p.ink).padding(start = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(r.nickname.uppercase(), style = txt, maxLines = 1, modifier = Modifier.weight(1f))
                    SmallAction("ACCEPT", enabled = !state.busy) { vm.accept(r.userId) }
                    SmallAction("IGNORE") { vm.ignore(r.userId) }
                }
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
                    if (confirmRemove == f.id) Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("REMOVE ${f.nickname.uppercase()}?", style = txt, modifier = Modifier.weight(1f))
                        SmallAction("YES") { confirmRemove = null; vm.remove(f.id) }
                        SmallAction("NO") { confirmRemove = null }
                    }
                }
            }
        }

        if (state.friends.isNotEmpty()) Section("CUSTOM LIST", bold) {
            Text("PICKED FRIENDS FOR AUDIENCE: CUSTOM", style = txt)
            state.friends.forEach { f ->
                val on = f.id in state.customIds
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 48.dp)
                        .clickable(role = Role.Checkbox, onClickLabel = "Toggle ${f.nickname}") { vm.setCustom(FriendsLogic.toggle(state.customIds, f.id)) },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.size(22.dp).border(1.dp, p.ink), contentAlignment = Alignment.Center) { if (on) Text("X", style = bold) }
                    Text(f.nickname.uppercase(), style = txt, modifier = Modifier.padding(start = 12.dp))
                }
            }
        }
    }
}

@Composable
private fun Section(title: String, style: TextStyle, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title, style = style)
        content()
    }
}

@Composable
private fun SmallAction(label: String, enabled: Boolean = true, onClick: () -> Unit) {
    Box(
        Modifier.heightIn(min = 48.dp).widthIn(min = 48.dp).clickable(enabled = enabled, role = Role.Button, onClick = onClick).padding(horizontal = 10.dp),
        contentAlignment = Alignment.Center,
    ) { Text(label, fontFamily = MonoFont, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = LocalPalette.current.ink) }
}

private fun copyToClipboard(ctx: Context, text: String) {
    runCatching { (ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("friend code", text)) }
}

private fun clipboardText(ctx: Context): String? = runCatching {
    (ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).primaryClip?.getItemAt(0)?.coerceToText(ctx)?.toString()
}.getOrNull()

private fun shareText(ctx: Context, text: String) {
    runCatching {
        val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, "My DumbBo friend code: $text")
        ctx.startActivity(Intent.createChooser(send, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}
