package com.dumbbo.app

import com.dumbbo.data.DEFAULT_SETTINGS
import com.dumbbo.data.Settings
import com.dumbbo.domain.AppMode
import com.dumbbo.domain.ManualPresence
import com.dumbbo.domain.Presence
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

class MomentsNudgeSchedulerTest {
    private val zone = ZoneId.of("UTC")
    private fun at(h: Int, m: Int) = ZonedDateTime.of(LocalDate.of(2026, 12, 15), LocalTime.of(h, m), zone)
    private val on: Settings = DEFAULT_SETTINGS.copy(momentsEnabled = true, momentsNudge = true, onboardingDone = true)
    private fun fire(s: Settings = on, now: ZonedDateTime = at(12, 0), configured: Boolean = true, normal: Boolean = false, granted: Boolean = true) =
        MomentsNudgeScheduler.shouldNotify(configured, s, now, normal, granted)

    @Test fun firesWhenEverythingAllows() = assertTrue(fire())

    @Test fun armOnlyWhenConfiguredEnabledAndSettingOn() {
        assertTrue(MomentsNudgeScheduler.shouldArm(true, on))
        assertFalse(MomentsNudgeScheduler.shouldArm(false, on))
        assertFalse(MomentsNudgeScheduler.shouldArm(true, on.copy(momentsEnabled = false)))
        assertFalse(MomentsNudgeScheduler.shouldArm(true, on.copy(momentsNudge = false)))
    }

    @Test fun silentWhenSettingOffOrNotConfiguredOrNoPermission() {
        assertFalse(fire(on.copy(momentsNudge = false)))
        assertFalse(fire(configured = false))
        assertFalse(fire(on.copy(momentsEnabled = false)))
        assertFalse(fire(granted = false))
    }

    @Test fun silentWhileAsleep() {
        assertFalse(fire(now = at(2, 0)))
        assertFalse(fire(on.copy(manualPresence = ManualPresence(Presence.SLEEP, at(11, 0)))))
    }

    @Test fun silentWhenAlreadyPostedToday() {
        val today = LocalDate.of(2026, 12, 15).toEpochDay()
        assertFalse(fire(on.copy(lastPostDay = today)))
        assertTrue(fire(on.copy(lastPostDay = today - 1)))
    }

    @Test fun launcherNormalFocusIsSilentButMomentsOnlyIgnoresFocus() {
        assertFalse(fire(normal = true))
        assertTrue(fire(on.copy(appMode = AppMode.MOMENTS_ONLY), normal = true))
    }
}
