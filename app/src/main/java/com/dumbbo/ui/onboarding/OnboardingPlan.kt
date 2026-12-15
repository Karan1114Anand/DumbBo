package com.dumbbo.ui.onboarding

import com.dumbbo.domain.AppMode

/** Which questions a first run (or a later switch to the launcher) asks, in order. Pure. */
object OnboardingPlan {
    /**
     * [askMode]: the mode choice comes first (a fresh install). [launcherSetupOnly]: a Moments-only owner who
     * switched to the launcher; the name is already known, so only the launcher steps run.
     */
    fun steps(mode: AppMode, askMode: Boolean, launcherSetupOnly: Boolean = false): List<OnboardingStep> {
        if (launcherSetupOnly) {
            return listOf(OnboardingStep.WAKE, OnboardingStep.BEDTIME, OnboardingStep.WATER, OnboardingStep.APPS, OnboardingStep.PERMISSIONS, OnboardingStep.DONE)
        }
        val head = if (askMode) listOf(OnboardingStep.MODE) else emptyList()
        return head + when (mode) {
            AppMode.LAUNCHER -> listOf(
                OnboardingStep.NAME, OnboardingStep.WAKE, OnboardingStep.BEDTIME, OnboardingStep.WATER,
                OnboardingStep.APPS, OnboardingStep.PERMISSIONS, OnboardingStep.DONE,
            )
            AppMode.MOMENTS_ONLY -> listOf(OnboardingStep.NAME, OnboardingStep.MOMENTS, OnboardingStep.PERMISSIONS, OnboardingStep.DONE)
        }
    }
}
