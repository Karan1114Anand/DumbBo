package com.dumbbo.data

import androidx.datastore.core.CorruptionException
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import com.dumbbo.domain.MascotCharacter
import com.dumbbo.domain.ManualPresence
import com.dumbbo.domain.Presence
import com.dumbbo.domain.SleepSchedule
import com.dumbbo.ui.theme.AppTheme
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

@OptIn(ExperimentalCoroutinesApi::class)
class SettingsRepositoryTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun TestScope.newStore(file: File = File(tmp.root, "s.preferences_pb")) =
        PreferenceDataStoreFactory.create(scope = backgroundScope, produceFile = { file })

    @Test fun emptyStore_returnsDefaults() = runTest {
        val repo = DataStoreSettingsRepository(newStore())
        assertEquals(DEFAULT_SETTINGS, repo.settings.first())
        assertEquals(AppTheme.PAPER, DEFAULT_SETTINGS.theme)
        assertEquals(SleepSchedule(LocalTime.of(23, 0), LocalTime.of(6, 30)), DEFAULT_SETTINGS.schedule)
        assertEquals(2, DEFAULT_SETTINGS.waterIntervalHours)
    }

    @Test fun character_defaultsToPikachuAndPersists() = runTest {
        val store = newStore()
        val repo = DataStoreSettingsRepository(store)
        assertEquals(MascotCharacter.PIKACHU, repo.settings.first().character)
        repo.update { it.copy(character = MascotCharacter.ROBOT) }
        assertEquals(MascotCharacter.ROBOT, DataStoreSettingsRepository(store).settings.first().character)
    }

    @Test fun update_persistsAndEmits() = runTest {
        val store = newStore()
        val repo = DataStoreSettingsRepository(store)
        repo.update {
            it.copy(
                name = "Ada", theme = AppTheme.AMOLED,
                schedule = SleepSchedule(LocalTime.of(22, 15), LocalTime.of(7, 0)),
                originalLauncher = "com.other.launcher", waterIntervalHours = 3, onboardingDone = true,
            )
        }
        val expected = DEFAULT_SETTINGS.copy(
            name = "Ada", theme = AppTheme.AMOLED,
            schedule = SleepSchedule(LocalTime.of(22, 15), LocalTime.of(7, 0)),
            originalLauncher = "com.other.launcher", waterIntervalHours = 3, onboardingDone = true,
        )
        assertEquals(expected, repo.settings.first())
        assertEquals(expected, DataStoreSettingsRepository(store).settings.first())
    }

    @Test fun stepGoal_defaultsTo10000() = runTest {
        assertEquals(10_000, DEFAULT_SETTINGS.stepGoal)
        assertEquals(10_000, DataStoreSettingsRepository(newStore()).settings.first().stepGoal)
    }

    @Test fun stepGoal_roundTrips() = runTest {
        val store = newStore()
        DataStoreSettingsRepository(store).update { it.copy(stepGoal = 7_500) }
        assertEquals(7_500, DataStoreSettingsRepository(store).settings.first().stepGoal)
    }

    @Test fun stepGoal_corruptValueFallsBackTo10000() = runTest {
        for (bad in listOf(0, -5, 1_000_000)) {
            val store = newStore(File(tmp.root, "bad$bad.preferences_pb"))
            store.edit { it[intPreferencesKey("step_goal")] = bad }
            assertEquals(10_000, DataStoreSettingsRepository(store).settings.first().stepGoal)
        }
    }

    @Test fun manualPresence_roundTrips() = runTest {
        val repo = DataStoreSettingsRepository(newStore())
        val mp = ManualPresence(Presence.SLEEP, ZonedDateTime.of(2026, 3, 1, 14, 5, 0, 0, ZoneId.of("Europe/Berlin")))
        repo.update { it.copy(manualPresence = mp) }
        val got = repo.settings.first().manualPresence!!
        assertEquals(mp.presence, got.presence)
        assertEquals(mp.setAt.toInstant(), got.setAt.toInstant())
        assertEquals(mp.setAt.zone, got.setAt.zone)
        repo.update { it.copy(manualPresence = null) }
        assertNull(repo.settings.first().manualPresence)
    }

    @Test fun allowedPackages_roundTrips() = runTest {
        val repo = DataStoreSettingsRepository(newStore())
        repo.update { it.copy(allowedPackages = setOf("com.a", "com.b")) }
        assertEquals(setOf("com.a", "com.b"), repo.settings.first().allowedPackages)
        repo.update { it.copy(allowedPackages = emptySet()) }
        assertEquals(emptySet<String>(), repo.settings.first().allowedPackages)
    }

    @Test fun corruptedValues_fallBackSafely() = runTest {
        val store = newStore()
        store.edit {
            it[stringPreferencesKey("theme")] = "NEON"
            it[stringPreferencesKey("manual_presence")] = "BOGUS"
            it[longPreferencesKey("manual_presence_at")] = 1L
            it[stringPreferencesKey("manual_presence_zone")] = "Not/AZone"
            it[stringPreferencesKey("schedule_bedtime")] = "garbage"
        }
        val s = DataStoreSettingsRepository(store).settings.first()
        assertEquals(AppTheme.PAPER, s.theme)
        assertNull(s.manualPresence)
        assertEquals(DEFAULT_SETTINGS.schedule, s.schedule)
    }

    /** A store whose file cannot be read or written (disk error, or corruption without a handler). */
    private class BrokenStore : DataStore<Preferences> {
        override val data: Flow<Preferences> = flow { throw IOException("disk") }
        override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences =
            throw IOException("disk")
    }

    @Test fun readError_emitsFinishedDefaults_neverOnboardingAgain() = runTest {
        val s = DataStoreSettingsRepository(BrokenStore()).settings.first()
        assertEquals(DEFAULT_SETTINGS.copy(onboardingDone = true), s)
        assertTrue(s.onboardingDone)
    }

    @Test fun corruptionReadError_alsoFallsBack() = runTest {
        val corrupt = object : DataStore<Preferences> {
            override val data: Flow<Preferences> = flow { throw CorruptionException("bad proto") }
            override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences =
                throw CorruptionException("bad proto")
        }
        assertTrue(DataStoreSettingsRepository(corrupt).settings.first().onboardingDone)
    }

    @Test fun corruptFile_replacedWithFinishedDefaults_andWritableAgain() = runTest {
        val file = File(tmp.root, "corrupt.preferences_pb").apply { writeBytes(byteArrayOf(0x7f, 0x00, 0x13, 0x37, 0x42)) }
        val store = PreferenceDataStoreFactory.create(
            corruptionHandler = DataStoreSettingsRepository.corruptionHandler(),
            scope = backgroundScope,
            produceFile = { file },
        )
        val repo = DataStoreSettingsRepository(store)
        assertEquals(READ_ERROR_SETTINGS, repo.settings.first())
        assertTrue(repo.tryUpdate { it.copy(name = "Asha") })
        assertEquals("Asha", repo.settings.first().name)
        assertTrue(repo.settings.first().onboardingDone)
    }

    @Test fun tryUpdate_writeError_returnsFalse_noThrow() = runTest {
        assertEquals(false, DataStoreSettingsRepository(BrokenStore()).tryUpdate { it.copy(name = "x") })
    }
}
