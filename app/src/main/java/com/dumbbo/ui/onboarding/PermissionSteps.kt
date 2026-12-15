package com.dumbbo.ui.onboarding

/** Permissions the walkthrough can ask for, in the order they are asked. Later milestones append steps. */
enum class PermissionStep { HOME_ROLE, NOTIFICATIONS, HEALTH_CONNECT, NOTIFICATION_ACCESS, CAMERA }

object PermissionPlan {
    /** The steps not yet granted, in the fixed walkthrough order. */
    fun remaining(granted: Set<PermissionStep>): List<PermissionStep> =
        LAUNCHER_STEPS.filter { it !in granted }

    private val LAUNCHER_STEPS = listOf(
        PermissionStep.HOME_ROLE, PermissionStep.NOTIFICATIONS, PermissionStep.HEALTH_CONNECT, PermissionStep.NOTIFICATION_ACCESS,
    )

    /** Moments only: camera and notifications, nothing of the launcher (no Home role, steps or notification access). */
    private val MOMENTS_STEPS = listOf(PermissionStep.CAMERA, PermissionStep.NOTIFICATIONS)

    fun forMode(mode: com.dumbbo.domain.AppMode, granted: Set<PermissionStep>): List<PermissionStep> =
        when (mode) {
            com.dumbbo.domain.AppMode.LAUNCHER -> remaining(granted)
            com.dumbbo.domain.AppMode.MOMENTS_ONLY -> MOMENTS_STEPS.filter { it !in granted }
        }
}

enum class PermissionAction { REQUEST_RUNTIME, OPEN_APP_NOTIFICATION_SETTINGS, REQUEST_ROLE, UNAVAILABLE }

/** Pure decisions for what a permission button does, so no tap is ever a silent no-op. */
object PermissionActions {
    /**
     * Prompt while the system still will (first time, or denied once and it wants a rationale);
     * otherwise (denied for good, or permission held but notifications switched off) open app settings.
     */
    fun notifications(permissionHeld: Boolean, requestedBefore: Boolean, showRationale: Boolean): PermissionAction =
        when {
            permissionHeld -> PermissionAction.OPEN_APP_NOTIFICATION_SETTINGS
            !requestedBefore || showRationale -> PermissionAction.REQUEST_RUNTIME
            else -> PermissionAction.OPEN_APP_NOTIFICATION_SETTINGS
        }

    fun homeRole(roleAvailable: Boolean): PermissionAction =
        if (roleAvailable) PermissionAction.REQUEST_ROLE else PermissionAction.UNAVAILABLE
}

enum class HealthRequest { LAUNCH, OPEN_SETTINGS }

/** Health Connect stops showing its dialog after two denials; from then on only its settings can grant. */
object HealthRequestPlan {
    const val MAX_DIALOG_DENIALS = 2

    fun next(denials: Int): HealthRequest =
        if (denials >= MAX_DIALOG_DENIALS) HealthRequest.OPEN_SETTINGS else HealthRequest.LAUNCH

    fun afterResult(denials: Int, granted: Boolean): Int = if (granted) 0 else denials + 1
}
