package com.dumbbo.ui.mood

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
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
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
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dumbbo.domain.CheckIn
import com.dumbbo.ui.theme.LocalPalette
import com.dumbbo.ui.theme.MonoFont
import java.time.LocalDate
import java.time.ZoneId

/** Mood history: DAY / WEEK / MONTH tabs, a row per period, and the gentle suggestion with DISMISS on top. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MoodHistoryScreen(
    checkIns: List<CheckIn>,
    zone: ZoneId,
    today: LocalDate,
    suggestion: String?,
    onDismissSuggestion: () -> Unit,
    onBack: () -> Unit,
) {
    val p = LocalPalette.current
    var tab by rememberSaveable { mutableStateOf(HistoryPeriod.DAY.name) }
    val period = MoodHistoryLogic.decodePeriod(tab)
    // Only recomputed when the check-ins, the zone, the day or the tab change (not on the 1 s tick).
    val hasData = remember(checkIns) { MoodHistoryLogic.hasData(checkIns) }
    val rows = remember(checkIns, zone, today, period) { MoodHistoryLogic.rows(period, checkIns, zone, today) }
    Column(Modifier.fillMaxSize().background(p.background).padding(horizontal = 20.dp, vertical = 16.dp)) {
        Text(
            "← MOOD HISTORY",
            style = MaterialTheme.typography.labelLarge,
            color = p.ink,
            modifier = Modifier.heightIn(min = 48.dp)
                .clickable(role = Role.Button, onClick = onBack)
                .wrapContentHeight(Alignment.CenterVertically),
        )
        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState())) {
            if (suggestion != null) {
                Column(Modifier.fillMaxWidth().border(1.dp, p.ink).padding(12.dp)) {
                    Text(suggestion, style = MaterialTheme.typography.bodyMedium, color = p.ink)
                    Spacer(Modifier.height(4.dp))
                    OutlinePill("DISMISS", onClick = onDismissSuggestion)
                }
                Spacer(Modifier.height(12.dp))
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                HistoryPeriod.entries.forEach { e ->
                    OutlinePill(e.label, filled = e == period) { tab = e.name }
                }
            }
            Spacer(Modifier.height(16.dp))
            if (!hasData) {
                Text(MoodUiLogic.EMPTY, style = MaterialTheme.typography.bodyLarge, color = p.ink)
            } else {
                rows.forEach { r ->
                    HistoryRowView(r)
                    Spacer(Modifier.height(12.dp))
                }
            }
        }
    }
}

@Composable
private fun HistoryRowView(r: HistoryRow) {
    val p = LocalPalette.current
    val mono = TextStyle(fontFamily = MonoFont, fontSize = 13.sp)
    Column(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(r.label, style = MaterialTheme.typography.labelMedium, color = p.ink, modifier = Modifier.weight(1f))
            Text(r.word ?: "--", style = MaterialTheme.typography.labelMedium, color = p.ink)
            Spacer(Modifier.width(10.dp))
            Text(
                if (r.word == null) " " else MoodHistoryLogic.trendGlyph(r.trend),
                style = mono, color = p.ink,
            )
            Spacer(Modifier.width(10.dp))
            Text("x${r.checkIns}", style = mono, color = p.ink)
        }
        Spacer(Modifier.height(4.dp))
        val fraction = MoodHistoryLogic.barFraction(r.score)
        Box(Modifier.fillMaxWidth().height(8.dp).border(1.dp, p.ink)) {
            if (fraction > 0f) Box(Modifier.fillMaxWidth(fraction).fillMaxHeight().background(p.ink))
        }
    }
}
