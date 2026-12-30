package com.dumbbo.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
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

private val DOT = 7.dp

/** `STEPS: x / goal`, led by the step dots when [dots]; wraps when the two do not fit on one line. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun StepsRow(steps: StepsResult?, goal: Int, onRequestPermission: () -> Unit, modifier: Modifier = Modifier, dots: Boolean = true) {
    val p = LocalPalette.current
    val filled = if (steps is StepsResult.Count) StepDots.filled(steps.steps, goal) else 0
    val needsPermission = steps is StepsResult.NeedsPermission
    FlowRow(
        modifier.fillMaxWidth().let {
            if (needsPermission) it.heightIn(min = 48.dp).clickable(onClick = onRequestPermission) else it
        },
        horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
        verticalArrangement = Arrangement.Center,
    ) {
        if (dots) Row(Modifier.align(Alignment.CenterVertically), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            repeat(StepDots.COUNT) { i ->
                Box(Modifier.size(DOT).border(1.dp, p.ink, CircleShape).background(if (i < filled) p.ink else p.background, CircleShape))
            }
        }
        Text(stepsText(steps, goal), Modifier.align(Alignment.CenterVertically), style = Type.label, color = p.ink, maxLines = 1)
    }
}
