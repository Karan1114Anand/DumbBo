package com.dumbbo.data

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.dumbbo.domain.AppMode
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

@OptIn(ExperimentalCoroutinesApi::class)
class SettingsModeTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun TestScope.repo(file: File = File(tmp.root, "m.preferences_pb")) =
        DataStoreSettingsRepository(PreferenceDataStoreFactory.create(scope = backgroundScope, produceFile = { file }))

    @Test fun defaultsAreLauncherWithWidgetPhotoAndNudgeOn() {
        assertEquals(AppMode.LAUNCHER, DEFAULT_SETTINGS.appMode)
        assertTrue(DEFAULT_SETTINGS.widgetShowPhoto)
        assertTrue(DEFAULT_SETTINGS.momentsNudge)
        assertFalse(DEFAULT_SETTINGS.launcherSetupPending)
        assertNull(DEFAULT_SETTINGS.lastNudgeDay)
        assertNull(DEFAULT_SETTINGS.lastPostDay)
    }

    @Test fun roundTripsTheNewFields() = runTest {
        val r = repo()
        r.update { it.copy(appMode = AppMode.MOMENTS_ONLY, widgetShowPhoto = false, momentsNudge = false, launcherSetupPending = true, lastNudgeDay = 20_000L, lastPostDay = 20_001L) }
        val s = r.settings.first()
        assertEquals(AppMode.MOMENTS_ONLY, s.appMode)
        assertFalse(s.widgetShowPhoto)
        assertFalse(s.momentsNudge)
        assertTrue(s.launcherSetupPending)
        assertEquals(20_000L, s.lastNudgeDay)
        assertEquals(20_001L, s.lastPostDay)
        r.update { it.copy(lastNudgeDay = null) }
        assertNull(r.settings.first().lastNudgeDay)
    }

    @Test fun existingOwnerWithoutNewKeysIsLauncherAndNotReOnboarded() = runTest {
        val r = repo()
        // An owner who finished onboarding before M7d: only the old fields exist.
        r.update { it.copy(name = "Ada", onboardingDone = true) }
        val s = r.settings.first()
        assertEquals(AppMode.LAUNCHER, s.appMode)
        assertTrue(s.onboardingDone)
        assertFalse(s.launcherSetupPending)
        assertTrue(launcherFeaturesEnabled(s))
    }

    @Test fun readErrorSettingsKeepLauncherFeaturesOn() = assertTrue(launcherFeaturesEnabled(READ_ERROR_SETTINGS))

    @Test fun launcherFeaturesOnlyInLauncherModeAfterItsSetup() {
        assertTrue(launcherFeaturesEnabled(DEFAULT_SETTINGS))
        assertFalse(launcherFeaturesEnabled(DEFAULT_SETTINGS.copy(appMode = AppMode.MOMENTS_ONLY)))
        // Switched from Moments only but the launcher questions are still pending: nothing launcher-ish runs yet.
        assertFalse(launcherFeaturesEnabled(DEFAULT_SETTINGS.copy(launcherSetupPending = true)))
        assertFalse(launcherFeaturesEnabled(DEFAULT_SETTINGS.copy(appMode = AppMode.MOMENTS_ONLY, launcherSetupPending = true)))
    }

    @Test fun switchingModeKeepsEverythingElse() = runTest {
        val r = repo()
        r.update { it.copy(name = "Ada", momentsEnabled = true, onboardingDone = true) }
        r.update { it.copy(appMode = AppMode.MOMENTS_ONLY) }
        r.update { it.copy(appMode = AppMode.LAUNCHER) }
        val s = r.settings.first()
        assertEquals("Ada", s.name)
        assertTrue(s.momentsEnabled)
    }
}
