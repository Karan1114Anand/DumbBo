package com.dumbbo.ui.onboarding

import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.dumbbo.data.DEFAULT_SETTINGS
import com.dumbbo.data.Settings
import com.dumbbo.data.SettingsRepository
import com.dumbbo.domain.AppEntry
import com.dumbbo.domain.AppMode
import com.dumbbo.domain.StepsResult
import com.dumbbo.domain.StepsSource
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
import java.time.ZonedDateTime

private class Repo(initial: Settings = DEFAULT_SETTINGS) : SettingsRepository {
    val flow = MutableStateFlow(initial)
    override val settings: Flow<Settings> = flow
    override suspend fun update(transform: (Settings) -> Settings) { flow.value = transform(flow.value) }
}

private class CountingSteps : StepsSource {
    var calls = 0
    override suspend fun today(now: ZonedDateTime): StepsResult { calls++; return StepsResult.NeedsPermission }
    override fun permission() = "p"
}

class OnboardingPlanTest {
    private val s = OnboardingStep.values().toSet()

    @Test fun launcherStepsMatchTheOldFlow() = assertEquals(
        listOf(OnboardingStep.NAME, OnboardingStep.WAKE, OnboardingStep.BEDTIME, OnboardingStep.WATER, OnboardingStep.APPS, OnboardingStep.PERMISSIONS, OnboardingStep.DONE),
        OnboardingPlan.steps(AppMode.LAUNCHER, askMode = false),
    )

    @Test fun freshInstallAsksModeFirst() {
        assertEquals(OnboardingStep.MODE, OnboardingPlan.steps(AppMode.LAUNCHER, askMode = true).first())
        assertEquals(OnboardingStep.MODE, OnboardingPlan.steps(AppMode.MOMENTS_ONLY, askMode = true).first())
    }

    @Test fun momentsOnlySkipsEveryLauncherStep() {
        val steps = OnboardingPlan.steps(AppMode.MOMENTS_ONLY, askMode = true)
        assertEquals(listOf(OnboardingStep.MODE, OnboardingStep.NAME, OnboardingStep.MOMENTS, OnboardingStep.PERMISSIONS, OnboardingStep.DONE), steps)
        assertTrue(steps.none { it in setOf(OnboardingStep.WAKE, OnboardingStep.BEDTIME, OnboardingStep.WATER, OnboardingStep.APPS) })
    }

    @Test fun laterSwitchRunsOnlyLauncherStepsWithoutNameOrMode() = assertEquals(
        listOf(OnboardingStep.WAKE, OnboardingStep.BEDTIME, OnboardingStep.WATER, OnboardingStep.APPS, OnboardingStep.PERMISSIONS, OnboardingStep.DONE),
        OnboardingPlan.steps(AppMode.LAUNCHER, askMode = false, launcherSetupOnly = true),
    )

    @Test fun permissionsPerMode() {
        assertEquals(listOf(PermissionStep.CAMERA, PermissionStep.NOTIFICATIONS), PermissionPlan.forMode(AppMode.MOMENTS_ONLY, emptySet()))
        assertEquals(listOf(PermissionStep.NOTIFICATIONS), PermissionPlan.forMode(AppMode.MOMENTS_ONLY, setOf(PermissionStep.CAMERA)))
        assertEquals(
            listOf(PermissionStep.HOME_ROLE, PermissionStep.NOTIFICATIONS, PermissionStep.HEALTH_CONNECT, PermissionStep.NOTIFICATION_ACCESS),
            PermissionPlan.forMode(AppMode.LAUNCHER, emptySet()),
        )
        assertTrue(PermissionPlan.forMode(AppMode.MOMENTS_ONLY, emptySet()).none { it == PermissionStep.HOME_ROLE || it == PermissionStep.NOTIFICATION_ACCESS || it == PermissionStep.HEALTH_CONNECT })
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class OnboardingModeFlowTest {
    private val store = ViewModelStore()
    private val steps = CountingSteps()
    private val repo = Repo()

    @Before fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())
    @After fun tearDown() { store.clear(); Dispatchers.resetMain() }

    private fun vm(r: Repo = repo) = ViewModelProvider(
        store,
        viewModelFactory {
            initializer {
                OnboardingViewModel(r, catalogStore(FakeAppSource(listOf(AppEntry("com.whatsapp", "WhatsApp", "x"))), UnconfinedTestDispatcher()), steps)
            }
        },
    )[OnboardingViewModel::class.java]

    @Test fun momentsOnlyPathWritesModeNameAndMomentsOnWithoutLauncherData() {
        val v = vm()
        v.beginFresh()
        assertEquals(OnboardingStep.MODE, v.state.value.step)
        assertFalse(v.state.value.canBack)
        v.chooseMode(AppMode.MOMENTS_ONLY)
        assertEquals(OnboardingStep.NAME, v.state.value.step)
        assertTrue(v.state.value.canBack)
        v.setName("  Anu ")
        v.next()
        assertEquals(OnboardingStep.MOMENTS, v.state.value.step)
        v.next()
        assertEquals(OnboardingStep.PERMISSIONS, v.state.value.step)
        assertEquals(PermissionStep.CAMERA, v.state.value.permission)
        v.next()
        assertEquals(PermissionStep.NOTIFICATIONS, v.state.value.permission)
        v.next()
        assertEquals(OnboardingStep.DONE, v.state.value.step)
        v.finish()
        val s = repo.flow.value
        assertEquals(AppMode.MOMENTS_ONLY, s.appMode)
        assertEquals("Anu", s.name)
        assertTrue(s.momentsEnabled)
        assertTrue(s.onboardingDone)
        assertTrue(s.launcherSetupPending)
        assertTrue(s.allowedPackages.isEmpty())
        assertEquals(0, steps.calls) // Health Connect never touched
    }

    @Test fun momentsCanBeLeftOff() {
        val v = vm()
        v.beginFresh(); v.chooseMode(AppMode.MOMENTS_ONLY); v.setName("A"); v.next()
        v.setMomentsOn(false)
        while (v.state.value.step != OnboardingStep.DONE) v.next()
        v.finish()
        assertFalse(repo.flow.value.momentsEnabled)
    }

    @Test fun launcherChoiceRunsTheOldSteps() {
        val v = vm()
        v.beginFresh()
        v.chooseMode(AppMode.LAUNCHER)
        assertEquals(OnboardingStep.NAME, v.state.value.step)
        v.setName("A")
        v.next()
        assertEquals(OnboardingStep.WAKE, v.state.value.step)
        while (v.state.value.step != OnboardingStep.DONE) v.next()
        v.finish()
        assertEquals(AppMode.LAUNCHER, repo.flow.value.appMode)
        assertFalse(repo.flow.value.launcherSetupPending)
        assertTrue(repo.flow.value.onboardingDone)
    }

    @Test fun beginFreshIsIdempotentSoRotationKeepsProgress() {
        val v = vm()
        v.beginFresh(); v.chooseMode(AppMode.MOMENTS_ONLY); v.setName("A")
        v.beginFresh()
        assertEquals(OnboardingStep.NAME, v.state.value.step)
        assertEquals("A", v.state.value.name)
    }

    @Test fun backWalksTheMomentsOnlyPath() {
        val v = vm()
        v.beginFresh(); v.chooseMode(AppMode.MOMENTS_ONLY); v.setName("A")
        v.next(); v.next() // PERMISSIONS (camera)
        v.back()
        assertEquals(OnboardingStep.MOMENTS, v.state.value.step)
        v.back()
        assertEquals(OnboardingStep.NAME, v.state.value.step)
        v.back()
        assertEquals(OnboardingStep.MODE, v.state.value.step)
    }

    @Test fun laterSwitchToLauncherRunsLauncherStepsAndKeepsName() {
        val r = Repo(DEFAULT_SETTINGS.copy(name = "Anu", onboardingDone = true, appMode = AppMode.LAUNCHER, launcherSetupPending = true))
        val v = vm(r)
        v.startLauncherSetup("Anu")
        assertEquals(OnboardingStep.WAKE, v.state.value.step)
        assertTrue(v.state.value.canBack)
        while (v.state.value.step != OnboardingStep.DONE) v.next()
        v.finish()
        val s = r.flow.value
        assertEquals("Anu", s.name)
        assertFalse(s.launcherSetupPending)
        assertEquals(AppMode.LAUNCHER, s.appMode)
        assertTrue(s.onboardingDone)
    }

    @Test fun backAtFirstLauncherSetupStepCancelsToMomentsOnly() {
        val r = Repo(DEFAULT_SETTINGS.copy(name = "Anu", onboardingDone = true, appMode = AppMode.LAUNCHER, launcherSetupPending = true))
        val v = vm(r)
        v.startLauncherSetup("Anu")
        v.back()
        assertEquals(AppMode.MOMENTS_ONLY, r.flow.value.appMode)
        assertTrue(r.flow.value.launcherSetupPending)
    }

    @Test fun healthConnectNotReadBeforeModeChosen() {
        val v = vm()
        v.beginFresh()
        v.refreshHealth()
        assertEquals(0, steps.calls)
    }
}
