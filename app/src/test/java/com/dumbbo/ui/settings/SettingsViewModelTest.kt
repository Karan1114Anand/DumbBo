package com.dumbbo.ui.settings

import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.dumbbo.data.DEFAULT_SETTINGS
import com.dumbbo.data.Settings
import com.dumbbo.data.SettingsRepository
import com.dumbbo.domain.AppEntry
import com.dumbbo.domain.LauncherEntry
import com.dumbbo.domain.SleepSchedule
import com.dumbbo.testing.FakeAppSource
import com.dumbbo.testing.catalogStore
import com.dumbbo.testing.launcher
import com.dumbbo.ui.theme.AppTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.IOException
import java.time.LocalTime

private class FakeSettings(initial: Settings) : SettingsRepository {
    val flow = MutableStateFlow(initial)
    var failWrites = false
    override val settings: StateFlow<Settings> = flow
    override suspend fun update(transform: (Settings) -> Settings) {
        if (failWrites) throw IOException("disk full")
        flow.value = transform(flow.value)
    }
}

/** DataStore that has not emitted yet (first read still in flight). */
private class SlowSettings : SettingsRepository {
    val flow = MutableSharedFlow<Settings>(replay = 1)
    override val settings: Flow<Settings> = flow
    override suspend fun update(transform: (Settings) -> Settings) = error("unused")
}

@OptIn(ExperimentalCoroutinesApi::class)
class SettingsViewModelTest {
    private fun app(pkg: String, label: String = pkg) = AppEntry(pkg, label, "$pkg.Main")
    private val wa = app("com.whatsapp", "WhatsApp")
    private val game = app("com.game", "Game")
    private val sms = app("com.sms", "Messages")
    private val store = ViewModelStore()

    @Before fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After fun tearDown() {
        store.clear()
        Dispatchers.resetMain()
    }

    private lateinit var repo: FakeSettings

    private fun vm(
        settings: Settings = DEFAULT_SETTINGS.copy(onboardingDone = true),
        launchers: List<LauncherEntry> = emptyList(),
    ): SettingsViewModel {
        repo = FakeSettings(settings)
        return vmWith(repo, launchers)
    }

    private fun vmWith(r: SettingsRepository, launchers: List<LauncherEntry> = emptyList()): SettingsViewModel {
        val apps = FakeAppSource(listOf(wa, game, sms), launchers, defaultSms = "com.sms")
        val catalog = catalogStore(apps, UnconfinedTestDispatcher())
        val f = viewModelFactory { initializer { SettingsViewModel(r, catalog) } }
        return ViewModelProvider(store, f)[SettingsViewModel::class.java]
    }

    @Test fun toggleAllowed_addsAndRemovesPackage() {
        val vm = vm()
        vm.toggleAllowed("com.game")
        assertEquals(setOf("com.game"), repo.flow.value.allowedPackages)
        assertTrue(vm.state.value!!.apps.first { it.app.packageName == "com.game" }.allowed)
        vm.toggleAllowed("com.game")
        assertEquals(emptySet<String>(), repo.flow.value.allowedPackages)
    }

    @Test fun smsPackages_neverListedAsAllowedChoices() {
        val vm = vm()
        assertEquals(listOf("com.game", "com.whatsapp"), vm.state.value!!.apps.map { it.app.packageName }.sorted())
    }

    @Test fun preOnboarding_emptyAllowed_preTicksDefaults() {
        val vm = vm(DEFAULT_SETTINGS.copy(onboardingDone = false))
        val ticked = vm.state.value!!.apps.filter { it.allowed }.map { it.app.packageName }
        assertEquals(listOf("com.whatsapp"), ticked)
        vm.toggleAllowed("com.game")
        assertEquals(setOf("com.whatsapp", "com.game"), repo.flow.value.allowedPackages)
    }

    @Test fun postOnboarding_emptyAllowed_noneTicked() {
        val vm = vm()
        assertTrue(vm.state.value!!.apps.none { it.allowed })
    }

    @Test fun setOriginalLauncher_thenNone_persistsNull() {
        val vm = vm(launchers = listOf(launcher("com.a.launcher")))
        vm.setOriginalLauncher("com.a.launcher")
        assertEquals("com.a.launcher", repo.flow.value.originalLauncher)
        vm.setOriginalLauncher(null)
        assertNull(repo.flow.value.originalLauncher)
        assertNull(vm.state.value!!.settings.originalLauncher)
    }

    @Test fun launchers_humanLabels_sortedByLabel_settingsExcluded() {
        val vm = vm(
            launchers = listOf(
                launcher("com.android.settings", "Settings", "com.android.settings.FallbackHome"),
                launcher("net.oneplus.launcher", "System launcher"),
                launcher("com.teslacoilsw.launcher", "Nova Launcher"),
            ),
        )
        assertEquals(listOf("Nova Launcher", "System launcher"), vm.state.value!!.launchers.map { it.label })
        assertEquals(
            listOf("com.teslacoilsw.launcher", "net.oneplus.launcher"),
            vm.state.value!!.launchers.map { it.packageName },
        )
    }

    @Test fun state_nullUntilStoredSettingsArrive_thenShowsStoredName() {
        val slow = SlowSettings()
        val vm = vmWith(slow)
        assertNull(vm.state.value)
        slow.flow.tryEmit(DEFAULT_SETTINGS.copy(name = "Asha", theme = AppTheme.AMOLED, onboardingDone = true))
        assertEquals("Asha", vm.state.value!!.settings.name)
        assertEquals(AppTheme.AMOLED, vm.state.value!!.settings.theme)
    }

    @Test fun setName_blank_keepsStoredName() {
        val vm = vm(DEFAULT_SETTINGS.copy(name = "Asha", onboardingDone = true))
        vm.setName("   ")
        assertEquals("Asha", repo.flow.value.name)
        vm.setName("")
        assertEquals("Asha", repo.flow.value.name)
    }

    @Test fun writeFailure_surfacedWithoutCrash_andClearedOnNextSuccess() {
        val vm = vm()
        repo.failWrites = true
        vm.setTheme(AppTheme.AMOLED)
        assertTrue(vm.state.value!!.saveFailed)
        assertEquals(AppTheme.PAPER, repo.flow.value.theme)
        repo.failWrites = false
        vm.setTheme(AppTheme.AMOLED)
        assertFalse(vm.state.value!!.saveFailed)
        assertEquals(AppTheme.AMOLED, repo.flow.value.theme)
    }

    @Test fun setSchedule_roundTrips() {
        val vm = vm()
        vm.setBedtime(LocalTime.of(22, 15))
        vm.setWake(LocalTime.of(7, 5))
        assertEquals(SleepSchedule(LocalTime.of(22, 15), LocalTime.of(7, 5)), repo.flow.value.schedule)
        assertEquals(LocalTime.of(22, 15), vm.state.value!!.settings.schedule.bedtime)
    }

    @Test fun theme_toggle_updatesSettings() {
        val vm = vm()
        vm.setTheme(AppTheme.AMOLED)
        assertEquals(AppTheme.AMOLED, repo.flow.value.theme)
        vm.setTheme(AppTheme.PAPER)
        assertEquals(AppTheme.PAPER, repo.flow.value.theme)
    }

    @Test fun waterInterval_clampedTo1to12() {
        val vm = vm()
        vm.setWaterInterval(0)
        assertEquals(1, repo.flow.value.waterIntervalHours)
        vm.setWaterInterval(99)
        assertEquals(12, repo.flow.value.waterIntervalHours)
        vm.setWaterInterval(5)
        assertEquals(5, repo.flow.value.waterIntervalHours)
    }

    @Test fun stepStepGoal_plus1_adds500() {
        val vm = vm()
        vm.stepStepGoal(1)
        assertEquals(10_500, repo.flow.value.stepGoal)
        vm.stepStepGoal(-3)
        assertEquals(9_000, repo.flow.value.stepGoal)
    }

    @Test fun stepStepGoal_clampsAt1000And50000() {
        val vm = vm(DEFAULT_SETTINGS.copy(stepGoal = 1_000, onboardingDone = true))
        vm.stepStepGoal(-1)
        assertEquals(1_000, repo.flow.value.stepGoal)
        vm.stepStepGoal(1_000)
        assertEquals(50_000, repo.flow.value.stepGoal)
        vm.stepStepGoal(1)
        assertEquals(50_000, repo.flow.value.stepGoal)
    }

    @Test fun stepStepGoal_rapidTapsBothCount() {
        val vm = vm()
        vm.stepStepGoal(1)
        vm.stepStepGoal(1)
        assertEquals(11_000, repo.flow.value.stepGoal)
    }

    @Test fun name_trimmed_andStored() {
        val vm = vm()
        vm.setName("  Bo  ")
        assertEquals("Bo", repo.flow.value.name)
        assertFalse(repo.flow.value.name.isEmpty())
    }

    @Test fun stepWater_rapidTwice_appliesBoth() {
        val vm = vm(DEFAULT_SETTINGS.copy(waterIntervalHours = 2, onboardingDone = true))
        vm.stepWater(1)
        vm.stepWater(1)
        assertEquals(4, repo.flow.value.waterIntervalHours)
    }

    @Test fun stepWater_clampsAtBounds() {
        val vm = vm(DEFAULT_SETTINGS.copy(waterIntervalHours = 1, onboardingDone = true))
        vm.stepWater(-1)
        assertEquals(1, repo.flow.value.waterIntervalHours)
        vm.stepWater(50)
        vm.stepWater(1)
        assertEquals(12, repo.flow.value.waterIntervalHours)
    }

    @Test fun stepBedtimeMinutes_rapidTwice_addsTwo() {
        val vm = vm()
        val before = repo.flow.value.schedule.bedtime
        vm.stepBedtimeMinutes(1)
        vm.stepBedtimeMinutes(1)
        assertEquals(before.plusMinutes(2), repo.flow.value.schedule.bedtime)
    }

    @Test fun stepBedtimeMinutes_wrapsAcrossMidnight() {
        val vm = vm(DEFAULT_SETTINGS.copy(schedule = SleepSchedule(LocalTime.of(23, 59), LocalTime.of(6, 0)), onboardingDone = true))
        vm.stepBedtimeMinutes(1)
        assertEquals(LocalTime.of(0, 0), repo.flow.value.schedule.bedtime)
    }

    @Test fun stepWakeHours_rapidTwice_andWrap() {
        val vm = vm(DEFAULT_SETTINGS.copy(schedule = SleepSchedule(LocalTime.of(23, 0), LocalTime.of(0, 10)), onboardingDone = true))
        vm.stepWakeHours(-1)
        vm.stepWakeHours(-1)
        assertEquals(LocalTime.of(22, 10), repo.flow.value.schedule.wake)
    }

    @Test fun stepBedtimeHours_andWakeMinutes_applyDelta() {
        val vm = vm(DEFAULT_SETTINGS.copy(schedule = SleepSchedule(LocalTime.of(23, 0), LocalTime.of(6, 30)), onboardingDone = true))
        vm.stepBedtimeHours(1)
        vm.stepWakeMinutes(-1)
        assertEquals(SleepSchedule(LocalTime.of(0, 0), LocalTime.of(6, 29)), repo.flow.value.schedule)
    }
}
