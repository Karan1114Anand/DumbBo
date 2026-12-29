package com.dumbbo.ui.moments

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import com.dumbbo.domain.moments.Group
import com.dumbbo.ui.theme.LocalPalette

/** My groups and a form for a new one. Only the admin gets add, remove, rename and delete. */
@Composable
internal fun GroupsSection(state: FriendsUiState, me: String, vm: FriendsViewModel, txt: TextStyle, bold: TextStyle) {
    var creating by rememberSaveable { mutableStateOf(false) }
    var name by rememberSaveable { mutableStateOf("") }
    var picked by rememberSaveable { mutableStateOf(emptyList<String>()) }
    var open by rememberSaveable { mutableStateOf<String?>(null) }

    Section("GROUPS", bold) {
        if (state.groups.isEmpty()) Text("NO GROUPS YET", style = txt)
        state.groups.forEach { g ->
            Column(Modifier.fillMaxWidth().border(1.dp, LocalPalette.current.ink).padding(start = 10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("${g.name.uppercase()} (${g.members.size})", style = txt, modifier = Modifier.weight(1f))
                    SmallAction(if (open == g.id) "HIDE" else "OPEN") { open = if (open == g.id) null else g.id }
                }
                if (open == g.id) GroupDetail(g, state, me, vm, txt, bold)
            }
        }
        if (!creating) {
            OutlineButton("NEW GROUP", { creating = true }, enabled = state.friends.isNotEmpty())
        } else {
            Field(name, { name = it.take(30) }, "GROUP NAME", txt)
            state.friends.forEach { f ->
                CheckLine(f.nickname, f.id in picked, txt) {
                    picked = if (f.id in picked) picked - f.id else picked + f.id
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlineButton("CREATE", {
                    vm.createGroup(name, picked.filter { id -> state.friends.any { it.id == id } }.toSet()) {
                        creating = false; name = ""; picked = emptyList()
                    }
                }, enabled = Group.sanitizeName(name).isNotEmpty() && picked.isNotEmpty() && !state.extra.busy)
                OutlineButton("CANCEL", { creating = false })
            }
        }
    }
}

@Composable
private fun GroupDetail(g: Group, state: FriendsUiState, me: String, vm: FriendsViewModel, txt: TextStyle, bold: TextStyle) {
    val admin = g.isAdmin(me)
    var confirm by rememberSaveable(g.id) { mutableStateOf<String?>(null) }
    var newName by rememberSaveable(g.id) { mutableStateOf(g.name) }

    g.members.forEach { m ->
        Row(verticalAlignment = Alignment.CenterVertically) {
            val role = if (g.isAdmin(m.id)) " (ADMIN)" else if (m.id == me) " (YOU)" else ""
            Text("${m.name.uppercase()}  @${m.username}$role", style = txt, modifier = Modifier.weight(1f).padding(vertical = 6.dp))
            if (admin && m.id != me) SmallAction("REMOVE") { confirm = m.id }
        }
        if (confirm == m.id) Confirm("REMOVE ${m.name.uppercase()}?", txt, { confirm = null }) { vm.removeMember(g.id, m.id) }
    }
    if (admin) {
        val outside = state.friends.filter { f -> g.members.none { it.id == f.id } }
        if (outside.isNotEmpty() && g.members.size < Group.MAX_MEMBERS) {
            Text("ADD A FRIEND", style = bold)
            outside.forEach { f ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(f.nickname.uppercase(), style = txt, modifier = Modifier.weight(1f))
                    SmallAction("ADD", enabled = !state.extra.busy) { vm.addMember(g.id, f.id) }
                }
            }
        }
        Field(newName, { newName = it.take(30) }, "GROUP NAME", txt, Modifier.padding(end = 10.dp))
        SmallAction("RENAME", enabled = newName != g.name && !state.extra.busy) { vm.renameGroup(g.id, newName) }
    }
    Row {
        SmallAction("LEAVE") { confirm = "leave" }
        if (admin) SmallAction("DELETE") { confirm = "delete" }
    }
    if (confirm == "leave") Confirm("LEAVE ${g.name.uppercase()}?", txt, { confirm = null }) { vm.leaveGroup(g.id) }
    if (confirm == "delete") Confirm("DELETE FOR EVERYONE?", txt, { confirm = null }) { vm.deleteGroup(g.id) }
}
