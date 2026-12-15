package com.dumbbo.ui.home

import com.dumbbo.domain.StepsResult
import org.junit.Assert.assertEquals
import androidx.compose.ui.unit.dp
import org.junit.Test

class StepsRowTextTest {
    @Test fun count_formatsLabel() = assertEquals("STEPS: 4,250 / 10,000", stepsText(StepsResult.Count(4250), 10000))
    @Test fun null_isLoadingDots() = assertEquals("STEPS: ...", stepsText(null, 10000))
    @Test fun needsPermission_saysTapToAllow() = assertEquals("STEPS: TAP TO ALLOW", stepsText(StepsResult.NeedsPermission, 10000))
    @Test fun unavailable_text() = assertEquals("STEPS: UNAVAILABLE", stepsText(StepsResult.Unavailable, 10000))
    @Test fun failed_text() = assertEquals("STEPS: --", stepsText(StepsResult.Failed, 10000))
}

class PillLeftTest {
    private val w = 280.dp
    private val pill = 36.dp
    @Test fun atZero_clampedToZero() = assertEquals(0.dp, pillLeft(0f, w, pill))
    @Test fun atOne_clampedToRightEdge() = assertEquals(w - pill, pillLeft(1f, w, pill))
    @Test fun atHalf_centred() = assertEquals(w / 2 - pill / 2, pillLeft(0.5f, w, pill))
}
