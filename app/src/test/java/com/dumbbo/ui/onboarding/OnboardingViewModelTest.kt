package com.dumbbo.ui.onboarding

import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.dumbbo.data.DEFAULT_SETTINGS
import com.dumbbo.data.Settings
import com.dumbbo.data.SettingsRepository
import com.dumbbo.domain.AppEntry
import com.dumbbo.testing.FakeAppSource
import com.dumbbo.testing.catalogStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import com.dumbbo.domain.StepsResult
import com.dumbbo.domain.StepsSource
import com.dumbbo.domain.ManualPresence
import com.dumbbo.domain.Presence
import com.dumbbo.ui.theme.AppTheme
import java.io.IOException
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

private class FakeSettings(initial: Settings = DEFAULT_SETTINGS) : SettingsRepository {
    val flow = MutableStateFlow(initial)
    var updateCalls = 0
    var failWrites = false
    override val settings: Flow<Settings> = flow
    override suspend fun update(transform: (Settings) -> Settings) {
        updateCalls++
        if (failWrites) throw IOException("disk full")
        flow.value = transform(flow.value)
    }
}

private fun FakeApps(apps: List<AppEntry>, sms: Set<String> = emptySet()) =
    FakeAppSource(apps, defaultSms = sms.singleOrNull())

private class FakeStepsSource(var result: StepsResult?) : StepsSource {
    override suspend fun today(now: ZonedDateTime): StepsResult = result ?: throw IllegalStateException("boom")
    override fun permission() = "android.permission.health.READ_STEPS"
}

@OptIn(ExperimentalCoroutinesApi::class)
class OnboardingViewModelTest {
    private fun app(pkg: String, label: String = pkg) = AppEntry(pkg, label, "$pkg.Main")
    private val wa = app("com.whatsapp", "WhatsApp")
    private val game = app("com.game", "Game")
    private val sms = app("com.sms", "Messages")
    private val store = ViewModelStore()
    private var loadDispatcher: kotlinx.coroutines.CoroutineDispatcher = UnconfinedTestDispatcher()

    @Before fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After fun tearDown() {
        store.clear()
        Dispatchers.resetMain()
    }

    private fun vm(
        repo: FakeSettings = FakeSettings(),
        apps: FakeAppSource = FakeApps(listOf(wa, game, sms), setOf("com.sms")),
        steps: StepsSource = FakeStepsSource(StepsResult.NeedsPermission),
    ) =
        ViewModelProvider(store, viewModelFactory { initializer { OnboardingViewModel(repo, catalogStore(apps, loadDispatcher), steps) } })[OnboardingViewModel::class.java]

    private fun OnboardingViewModel.goTo(step: OnboardingStep) {
        while (state.value.step != step) next()
    }

    @Test fun nameBlank_blocksNext() {
        val v = vm()
        assertFalse(v.state.value.canNext)
        v.next()
        assertEquals(OnboardingStep.NAME, v.state.value.step)
        v.setName("   ")
        assertFalse(v.state.value.canNext)
        v.next()
        assertEquals(OnboardingStep.NAME, v.state.value.step)
        v.setName("Asha")
        assertTrue(v.state.value.canNext)
        v.next()
        assertEquals(OnboardingStep.WAKE, v.state.value.step)
    }

    @Test fun nameTrimmed_onFinish() {
        val repo = FakeSettings()
        val v = vm(repo)
        v.setName("  Asha  ")
        v.goTo(OnboardingStep.DONE)
        v.finish()
        assertEquals("Asha", repo.flow.value.name)
    }

    @Test fun stepsAdvanceInOrder_andBackGoesBack() {
        val v = vm()
        v.setName("A")
        val order = mutableListOf(v.state.value.step)
        while (v.state.value.step != OnboardingStep.DONE) {
            v.next()
            order += v.state.value.step
        }
        assertEquals(
            listOf(
                OnboardingStep.NAME, OnboardingStep.WAKE, OnboardingStep.BEDTIME, OnboardingStep.WATER,
                OnboardingStep.APPS, OnboardingStep.PERMISSIONS, OnboardingStep.DONE,
            ),
            order.distinct(), // four permission screens (none granted) show as one repeated step
        )
        v.back() // DONE -> last permission
        assertEquals(OnboardingStep.PERMISSIONS, v.state.value.step)
        v.back(); v.back(); v.back() // to first permission (four screens)
        v.back() // APPS
        assertEquals(OnboardingStep.APPS, v.state.value.step)
        v.back(); v.back(); v.back(); v.back()
        assertEquals(OnboardingStep.NAME, v.state.value.step)
        v.back()
        assertEquals(OnboardingStep.NAME, v.state.value.step)
    }

    @Test fun defaultsPreTicked_fromDefaultAllowed() {
        val v = vm()
        val ticked = v.state.value.apps.filter { it.allowed }.map { it.app.packageName }
        assertEquals(listOf("com.whatsapp"), ticked)
        v.toggleApp("com.game")
        assertEquals(setOf("com.whatsapp", "com.game"), v.state.value.apps.filter { it.allowed }.map { it.app.packageName }.toSet())
        v.toggleApp("com.whatsapp")
        assertEquals(listOf("com.game"), v.state.value.apps.filter { it.allowed }.map { it.app.packageName })
    }

    @Test fun smsApps_neverOfferedForTicking() {
        val repo = FakeSettings()
        val v = vm(repo)
        assertFalse(v.state.value.apps.any { it.app.packageName == "com.sms" })
        v.toggleApp("com.sms")
        v.setName("A")
        v.goTo(OnboardingStep.DONE)
        v.finish()
        assertEquals(setOf("com.whatsapp"), repo.flow.value.allowedPackages)
    }

    @Test fun finish_writesAllFieldsAtomically_andSetsOnboardingDone() {
        val repo = FakeSettings()
        val v = vm(repo)
        v.setName("Asha")
        v.stepWakeHours(1)        // 07:30
        v.stepBedtimeMinutes(-30) // 22:30
        v.stepWater(2)            // 4
        v.toggleApp("com.game")
        v.goTo(OnboardingStep.DONE)
        assertEquals(0, repo.updateCalls)
        v.finish()
        assertEquals(1, repo.updateCalls)
        val s = repo.flow.value
        assertEquals("Asha", s.name)
        assertEquals(LocalTime.of(7, 30), s.schedule.wake)
        assertEquals(LocalTime.of(22, 30), s.schedule.bedtime)
        assertEquals(4, s.waterIntervalHours)
        assertEquals(setOf("com.whatsapp", "com.game"), s.allowedPackages)
        assertTrue(s.onboardingDone)
        v.finish()
        assertEquals(1, repo.updateCalls)
    }

    @Test fun quittingBeforeFinish_writesNothing() {
        val repo = FakeSettings()
        val v = vm(repo)
        v.setName("Asha")
        v.stepWater(3)
        v.toggleApp("com.game")
        v.goTo(OnboardingStep.PERMISSIONS)
        v.back()
        store.clear()
        assertEquals(0, repo.updateCalls)
        assertEquals(DEFAULT_SETTINGS, repo.flow.value)
    }

    @Test fun finish_beforeDone_orBlankName_doesNothing() {
        val repo = FakeSettings()
        val v = vm(repo)
        v.finish()
        assertEquals(0, repo.updateCalls)
    }

    @Test fun permissionsStep_listsOnlyRemaining_andSkipAdvances() {
        val v = vm()
        v.setName("A")
        v.setGranted(setOf(PermissionStep.HOME_ROLE))
        v.goTo(OnboardingStep.PERMISSIONS)
        assertEquals(PermissionStep.NOTIFICATIONS, v.state.value.permission)
        v.next() // skip
        assertEquals(PermissionStep.HEALTH_CONNECT, v.state.value.permission)
        v.next() // skip
        assertEquals(PermissionStep.NOTIFICATION_ACCESS, v.state.value.permission)
        v.next() // skip
        assertEquals(OnboardingStep.DONE, v.state.value.step)
    }

    @Test fun permissionsStep_bothRemaining_orderedAndSkippable() {
        val v = vm()
        v.setName("A")
        v.goTo(OnboardingStep.PERMISSIONS)
        assertEquals(PermissionStep.HOME_ROLE, v.state.value.permission)
        v.next()
        assertEquals(OnboardingStep.PERMISSIONS, v.state.value.step)
        assertEquals(PermissionStep.NOTIFICATIONS, v.state.value.permission)
        v.back()
        assertEquals(PermissionStep.HOME_ROLE, v.state.value.permission)
    }

    @Test fun permissionsStep_allGranted_skipsToDone() {
        val v = vm()
        v.setName("A")
        v.setGranted(PermissionStep.values().toSet())
        v.goTo(OnboardingStep.APPS)
        v.next()
        assertEquals(OnboardingStep.DONE, v.state.value.step)
        v.back()
        assertEquals(OnboardingStep.APPS, v.state.value.step)
    }

    @Test fun waterInterval_clampedTo1to12() {
        val v = vm()
        assertEquals(2, v.state.value.waterHours)
        repeat(20) { v.stepWater(1) }
        assertEquals(12, v.state.value.waterHours)
        repeat(20) { v.stepWater(-1) }
        assertEquals(1, v.state.value.waterHours)
    }

    @Test fun timeSteppers_wrapAcrossMidnight() {
        val v = vm()
        // defaults: wake 06:30, bedtime 23:00
        v.stepBedtimeHours(1)
        assertEquals(LocalTime.of(0, 0), v.state.value.bedtime)
        v.stepBedtimeMinutes(-1)
        assertEquals(LocalTime.of(23, 59), v.state.value.bedtime)
        v.stepWakeHours(-7)
        assertEquals(LocalTime.of(23, 30), v.state.value.wake)
        v.stepWakeMinutes(30)
        assertEquals(LocalTime.of(0, 0), v.state.value.wake)
    }

    @Test fun finish_keepsThemePresenceAndOriginalLauncher() {
        val manual = ManualPresence(Presence.SLEEP, ZonedDateTime.of(2026, 12, 14, 9, 0, 0, 0, ZoneId.of("UTC")))
        val repo = FakeSettings(
            DEFAULT_SETTINGS.copy(
                name = "old", theme = AppTheme.AMOLED, manualPresence = manual, originalLauncher = "com.orig",
                stepGoal = 12_000,
            ),
        )
        val v = vm(repo)
        v.setName("Asha")
        v.stepWater(1)
        v.goTo(OnboardingStep.DONE)
        v.finish()
        val s = repo.flow.value
        assertEquals(AppTheme.AMOLED, s.theme)
        assertEquals(manual, s.manualPresence)
        assertEquals("com.orig", s.originalLauncher)
        assertEquals(12_000, s.stepGoal)
        assertEquals("Asha", s.name)
        assertEquals(3, s.waterIntervalHours)
        assertEquals(setOf("com.whatsapp"), s.allowedPackages)
        assertTrue(s.onboardingDone)
    }

    @Test fun load_queriesAppSourceOnce_andRunsOnInjectedDispatcher() {
        val sched = kotlinx.coroutines.test.StandardTestDispatcher()
        loadDispatcher = sched
        val apps = FakeApps(listOf(wa, game, sms), setOf("com.sms"))
        val v = vm(apps = apps)
        assertTrue(v.state.value.loading)
        assertEquals(0, apps.launchableCalls)
        sched.scheduler.advanceUntilIdle()
        assertFalse(v.state.value.loading)
        assertEquals(1, apps.launchableCalls)
        assertEquals(listOf("com.whatsapp"), v.state.value.apps.filter { it.allowed }.map { it.app.packageName })
    }

    @Test fun finish_writeFailure_surfaced_andRetryable() {
        val repo = FakeSettings()
        val v = vm(repo)
        v.setName("Asha")
        v.goTo(OnboardingStep.DONE)
        repo.failWrites = true
        v.finish()
        assertTrue(v.state.value.saveFailed)
        assertFalse(repo.flow.value.onboardingDone)
        repo.failWrites = false
        v.finish()
        assertFalse(v.state.value.saveFailed)
        assertTrue(repo.flow.value.onboardingDone)
        assertEquals("Asha", repo.flow.value.name)
    }

    private fun OnboardingViewModel.skipToHealth() {
        setName("A")
        goTo(OnboardingStep.PERMISSIONS)
        repeat(5) { if (state.value.permission != PermissionStep.HEALTH_CONNECT) next() }
        assertEquals(PermissionStep.HEALTH_CONNECT, state.value.permission)
    }

    @Test fun healthStepUnavailable_isSkippable() {
        val v = vm(steps = FakeStepsSource(StepsResult.Unavailable))
        v.skipToHealth()
        v.refreshHealth()
        assertTrue(v.state.value.healthUnavailable)
        assertFalse(PermissionStep.HEALTH_CONNECT in v.state.value.granted)
        v.next()
        assertEquals(PermissionStep.NOTIFICATION_ACCESS, v.state.value.permission)
        v.next()
        assertEquals(OnboardingStep.DONE, v.state.value.step)
    }

    @Test fun healthStepGranted_whenCount() {
        val v = vm(steps = FakeStepsSource(StepsResult.Count(5)))
        v.refreshHealth()
        assertTrue(PermissionStep.HEALTH_CONNECT in v.state.value.granted)
        v.setGranted(emptySet()) // the system re-check never knows about Health Connect
        assertTrue(PermissionStep.HEALTH_CONNECT in v.state.value.granted)
    }

    @Test fun healthStepNeedsPermissionOrThrows_notGrantedAndSkippable() {
        for (r in listOf(StepsResult.NeedsPermission, StepsResult.Failed, null)) {
            store.clear() // a fresh view model per case; the store would otherwise reuse the first
            val v = vm(steps = FakeStepsSource(r))
            v.skipToHealth()
            v.refreshHealth()
            assertFalse(PermissionStep.HEALTH_CONNECT in v.state.value.granted)
            assertFalse(v.state.value.healthUnavailable)
            v.next()
            assertEquals(PermissionStep.NOTIFICATION_ACCESS, v.state.value.permission)
            v.next()
            assertEquals(OnboardingStep.DONE, v.state.value.step)
        }
    }

    @Test fun notificationAccessStep_isLast_skippable_andGrantedBySystemCheck() {
        val v = vm()
        v.setName("A")
        v.setGranted(setOf(PermissionStep.HOME_ROLE, PermissionStep.NOTIFICATIONS, PermissionStep.HEALTH_CONNECT))
        v.goTo(OnboardingStep.PERMISSIONS)
        assertEquals(PermissionStep.NOTIFICATION_ACCESS, v.state.value.permission)
        v.setGranted(PermissionStep.values().toSet())
        assertTrue(PermissionStep.NOTIFICATION_ACCESS in v.state.value.granted)
        v.setGranted(emptySet())
        v.next()
        assertEquals(OnboardingStep.DONE, v.state.value.step)
    }
}
