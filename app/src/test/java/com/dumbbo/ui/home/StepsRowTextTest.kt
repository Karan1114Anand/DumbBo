package com.dumbbo.ui.home

import com.dumbbo.domain.StepsResult
import org.junit.Assert.assertEquals
import org.junit.Test

class StepsRowTextTest {
    @Test fun count_formatsLabel() = assertEquals("STEPS: 4,250 / 10,000", stepsText(StepsResult.Count(4250), 10000))
    @Test fun null_isLoadingDots() = assertEquals("STEPS: ...", stepsText(null, 10000))
    @Test fun needsPermission_saysTapToAllow() = assertEquals("STEPS: TAP TO ALLOW", stepsText(StepsResult.NeedsPermission, 10000))
    @Test fun unavailable_text() = assertEquals("STEPS: UNAVAILABLE", stepsText(StepsResult.Unavailable, 10000))
    @Test fun failed_text() = assertEquals("STEPS: --", stepsText(StepsResult.Failed, 10000))
}

class KnobCentreTest {
    @Test fun atZero_staysInside() = assertEquals(7f, knobCentre(0f, 280f, 7f), 0f)
    @Test fun atOne_staysInside() = assertEquals(273f, knobCentre(1f, 280f, 7f), 0f)
    @Test fun atHalf_centred() = assertEquals(140f, knobCentre(0.5f, 280f, 7f), 0f)
}
