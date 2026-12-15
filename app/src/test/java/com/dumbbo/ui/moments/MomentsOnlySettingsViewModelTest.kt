package com.dumbbo.ui.moments

import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.dumbbo.data.DEFAULT_SETTINGS
import com.dumbbo.data.Settings
import com.dumbbo.data.SettingsRepository
import com.dumbbo.domain.AppMode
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

@OptIn(ExperimentalCoroutinesApi::class)
class MomentsOnlySettingsViewModelTest {
    private val store = ViewModelStore()
    private val flow = MutableStateFlow(DEFAULT_SETTINGS.copy(name = "Anu", onboardingDone = true, appMode = AppMode.MOMENTS_ONLY, launcherSetupPending = true, momentsEnabled = true))
    private val repo = object : SettingsRepository {
        override val settings: Flow<Settings> = flow
        override suspend fun update(transform: (Settings) -> Settings) { flow.value = transform(flow.value) }
    }

    @Before fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())
    @After fun tearDown() { store.clear(); Dispatchers.resetMain() }

    private fun vm() = ViewModelProvider(store, viewModelFactory { initializer { MomentsOnlySettingsViewModel(repo) } })[MomentsOnlySettingsViewModel::class.java]

    @Test fun togglesWrite() {
        val v = vm()
        v.setWidgetShowPhoto(false); v.setMomentsNudge(false); v.setMomentsEnabled(false)
        assertFalse(flow.value.widgetShowPhoto); assertFalse(flow.value.momentsNudge); assertFalse(flow.value.momentsEnabled)
    }

    @Test fun blankNameKeepsStoredName() {
        val v = vm()
        v.setName("   ")
        assertEquals("Anu", flow.value.name)
        v.setName(" Bo ")
        assertEquals("Bo", flow.value.name)
    }

    @Test fun useAsLauncherSwitchesModeButKeepsPendingSetupAndData() {
        val v = vm()
        v.useAsLauncher()
        assertEquals(AppMode.LAUNCHER, flow.value.appMode)
        assertTrue(flow.value.launcherSetupPending) // the launcher questions still have to run
        assertEquals("Anu", flow.value.name)
        assertTrue(flow.value.momentsEnabled)
    }
}
