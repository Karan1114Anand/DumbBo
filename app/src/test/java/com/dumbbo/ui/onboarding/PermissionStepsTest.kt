package com.dumbbo.ui.onboarding

import org.junit.Assert.assertEquals
import org.junit.Test

class PermissionStepsTest {
    @Test fun remaining_allGranted_empty() {
        assertEquals(emptyList<PermissionStep>(), PermissionPlan.remaining(PermissionStep.values().toSet()))
    }

    @Test fun order_noneGranted_homeRoleNotificationsHealthThenNotificationAccess() {
        assertEquals(
            listOf(
                PermissionStep.HOME_ROLE, PermissionStep.NOTIFICATIONS,
                PermissionStep.HEALTH_CONNECT, PermissionStep.NOTIFICATION_ACCESS,
            ),
            PermissionPlan.remaining(emptySet()),
        )
    }

    @Test fun skipsNotificationAccessWhenGranted() {
        assertEquals(
            listOf(PermissionStep.HOME_ROLE, PermissionStep.NOTIFICATIONS, PermissionStep.HEALTH_CONNECT),
            PermissionPlan.remaining(setOf(PermissionStep.NOTIFICATION_ACCESS)),
        )
    }

    @Test fun remaining_skipsHealthWhenGranted() {
        assertEquals(
            listOf(PermissionStep.HOME_ROLE, PermissionStep.NOTIFICATIONS, PermissionStep.NOTIFICATION_ACCESS),
            PermissionPlan.remaining(setOf(PermissionStep.HEALTH_CONNECT)),
        )
    }

    @Test fun remaining_skipsGranted() {
        assertEquals(
            listOf(PermissionStep.NOTIFICATIONS, PermissionStep.HEALTH_CONNECT, PermissionStep.NOTIFICATION_ACCESS),
            PermissionPlan.remaining(setOf(PermissionStep.HOME_ROLE)),
        )
        assertEquals(
            listOf(PermissionStep.HOME_ROLE, PermissionStep.HEALTH_CONNECT, PermissionStep.NOTIFICATION_ACCESS),
            PermissionPlan.remaining(setOf(PermissionStep.NOTIFICATIONS)),
        )
    }

    @Test fun notificationAction_firstTime_requestsRuntime() {
        assertEquals(
            PermissionAction.REQUEST_RUNTIME,
            PermissionActions.notifications(permissionHeld = false, requestedBefore = false, showRationale = false),
        )
    }

    @Test fun notificationAction_deniedOnce_canStillPrompt() {
        assertEquals(
            PermissionAction.REQUEST_RUNTIME,
            PermissionActions.notifications(permissionHeld = false, requestedBefore = true, showRationale = true),
        )
    }

    @Test fun notificationAction_deniedForGood_opensAppSettings() {
        assertEquals(
            PermissionAction.OPEN_APP_NOTIFICATION_SETTINGS,
            PermissionActions.notifications(permissionHeld = false, requestedBefore = true, showRationale = false),
        )
    }

    @Test fun notificationAction_permissionHeldButDisabled_opensAppSettings() {
        assertEquals(
            PermissionAction.OPEN_APP_NOTIFICATION_SETTINGS,
            PermissionActions.notifications(permissionHeld = true, requestedBefore = false, showRationale = false),
        )
    }

    @Test fun homeRoleAction_available_requests_elseUnavailable() {
        assertEquals(PermissionAction.REQUEST_ROLE, PermissionActions.homeRole(roleAvailable = true))
        assertEquals(PermissionAction.UNAVAILABLE, PermissionActions.homeRole(roleAvailable = false))
    }

    @Test fun healthRequest_firstTwoTries_launchTheDialog() {
        assertEquals(HealthRequest.LAUNCH, HealthRequestPlan.next(denials = 0))
        assertEquals(HealthRequest.LAUNCH, HealthRequestPlan.next(denials = 1))
    }

    @Test fun healthRequest_afterTwoDenials_opensSettings() {
        assertEquals(HealthRequest.OPEN_SETTINGS, HealthRequestPlan.next(denials = 2))
        assertEquals(HealthRequest.OPEN_SETTINGS, HealthRequestPlan.next(denials = 5))
    }

    @Test fun healthRequest_denialCounter_growsOnDeny_resetsOnGrant() {
        assertEquals(1, HealthRequestPlan.afterResult(0, granted = false))
        assertEquals(2, HealthRequestPlan.afterResult(1, granted = false))
        assertEquals(0, HealthRequestPlan.afterResult(2, granted = true))
    }
}
