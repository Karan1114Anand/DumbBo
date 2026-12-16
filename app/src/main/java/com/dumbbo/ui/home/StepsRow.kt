package com.dumbbo.ui.home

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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dumbbo.domain.StepDots
import com.dumbbo.domain.StepsResult
import com.dumbbo.ui.theme.LocalPalette
import com.dumbbo.ui.theme.Type

internal fun stepsText(steps: StepsResult?, goal: Int): String = when (steps) {
    null -> "STEPS: ..."
    StepsResult.NeedsPermission -> "STEPS: TAP TO ALLOW"
    StepsResult.Unavailable -> "STEPS: UNAVAILABLE"
    StepsResult.Failed -> "STEPS: --"
    is StepsResult.Count -> StepDots.label(steps.steps, goal)
}

private val DOT = 12.dp

/** `HABITS: done / scheduled today   STREAK: best`; null when no habit is scheduled today. */
internal fun habitsLine(rows: List<HabitRow>): String? {
    val scheduled = rows.filter { it.dots.lastOrNull().let { d -> d != null && d != com.dumbbo.domain.DotState.OFF } }
    if (scheduled.isEmpty()) return null
    val done = scheduled.count { it.dots.last() == com.dumbbo.domain.DotState.DONE }
    return "HABITS: $done / ${scheduled.size}   STREAK: ${rows.maxOf { it.streak }}"
}

@Composable
fun StepsRow(steps: StepsResult?, goal: Int, onRequestPermission: () -> Unit, modifier: Modifier = Modifier) {
    val p = LocalPalette.current
    val filled = if (steps is StepsResult.Count) StepDots.filled(steps.steps, goal) else 0
    val needsPermission = steps is StepsResult.NeedsPermission
    Column(
        modifier.fillMaxWidth().let {
            if (needsPermission) it.heightIn(min = 48.dp).clickable(onClick = onRequestPermission) else it
        },
        horizontalAlignment = Alignment.Start,
        verticalArrangement = Arrangement.Center,
    ) {
        Row(Modifier.fillMaxWidth()) {
            repeat(StepDots.COUNT) { i ->
                // Equal weighted cells, dot centred in each, so any width works.
                Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                    Box(
                        Modifier.size(DOT).border(1.dp, p.ink, CircleShape)
                            .background(if (i < filled) p.ink else p.background, CircleShape),
                    )
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(stepsText(steps, goal), style = Type.body, color = p.ink, maxLines = 1)
    }
}
