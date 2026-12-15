package com.dumbbo.ui.mood

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.dumbbo.ui.theme.LocalPalette

/**
 * Full-screen mood check-in: 13 words in three groups, multi-select, SAVE (needs one), HISTORY.
 * [onSubmit] reports success through its callback; on success the screen closes via [onBack].
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MoodCheckInScreen(
    onSubmit: (List<String>, (Boolean) -> Unit) -> Unit,
    onHistory: () -> Unit,
    onBack: () -> Unit,
) {
    val p = LocalPalette.current
    var selectedCsv by rememberSaveable { mutableStateOf("") }
    var message by rememberSaveable { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val selected = MoodUiLogic.decode(selectedCsv)
    Column(Modifier.fillMaxSize().background(p.background).padding(horizontal = 20.dp, vertical = 16.dp)) {
        Text(
            "← BACK",
            style = MaterialTheme.typography.labelLarge,
            color = p.ink,
            modifier = Modifier.heightIn(min = 48.dp)
                .clickable(role = Role.Button, onClick = onBack)
                .wrapContentHeight(Alignment.CenterVertically),
        )
        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState())) {
            Text(MoodUiLogic.TITLE, style = MaterialTheme.typography.titleMedium, color = p.ink)
            Spacer(Modifier.height(16.dp))
            MoodUiLogic.groups().forEach { (label, words) ->
                Text(label, style = MaterialTheme.typography.labelMedium, color = p.ink)
                Spacer(Modifier.height(8.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    words.forEach { w ->
                        TogglePill(MoodUiLogic.wordLabel(w), selected = w in selected) {
                            selectedCsv = MoodUiLogic.toggle(selectedCsv, w)
                            message = null
                        }
                    }
                }
                Spacer(Modifier.height(16.dp))
            }
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinePill("SAVE", enabled = selected.isNotEmpty() && !busy, filled = true) {
                    busy = true
                    onSubmit(selected) { ok ->
                        busy = false
                        if (ok) onBack() else message = MoodUiLogic.saveMessage(selected.size, false)
                    }
                }
                OutlinePill("HISTORY", onClick = onHistory)
            }
            val shown = message ?: if (selected.isEmpty()) MoodUiLogic.PICK_ONE else null
            if (shown != null) {
                Spacer(Modifier.height(8.dp))
                Text(shown, style = MaterialTheme.typography.labelSmall, color = p.ink)
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}
