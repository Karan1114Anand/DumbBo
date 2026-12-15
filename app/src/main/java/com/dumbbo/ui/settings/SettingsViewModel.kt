package com.dumbbo.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.dumbbo.data.AppCatalogStore
import com.dumbbo.data.Settings
import com.dumbbo.data.SettingsRepository
import com.dumbbo.data.tryUpdate
import com.dumbbo.domain.AppCatalog
import com.dumbbo.domain.AppEntry
import com.dumbbo.domain.LauncherEntry
import com.dumbbo.ui.theme.AppTheme
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.LocalTime

data class AppChoice(val app: AppEntry, val allowed: Boolean)

data class SettingsUiState(
    val settings: Settings,
    val apps: List<AppChoice>,
    /** Selectable original launchers with their labels (DumbBo and Settings' FallbackHome excluded). */
    val launchers: List<LauncherEntry>,
    /** The last write failed (storage error); shown on screen, cleared by the next good write. */
    val saveFailed: Boolean = false,
)

class SettingsViewModel(
    private val repo: SettingsRepository,
    private val catalog: AppCatalogStore,
) : ViewModel() {
    private val saveFailed = MutableStateFlow(false)

    /** The latest stored settings, null until DataStore has emitted (so nothing shows defaults first). */
    private val stored: StateFlow<Settings?> = repo.settings.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /** Re-reads installed apps in the background if anything changed. Call when the screen opens. */
    fun reload() {
        catalog.refreshIfStale()
    }

    /**
     * Null until the stored settings have arrived, so the screen never shows (or lets the owner type
     * over) the DEFAULT_SETTINGS placeholder: the name field starts from the real stored name.
     */
    val state: StateFlow<SettingsUiState?> =
        combine(stored, catalog.catalog, saveFailed) { s, c, failed -> s?.let { build(it, c ?: AppCatalog.EMPTY, failed) } }
            .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    init {
        catalog.refreshIfStale()
    }

    private fun currentCatalog(): AppCatalog = catalog.catalog.value ?: AppCatalog.EMPTY

    private fun effectiveAllowed(s: Settings, c: AppCatalog): Set<String> =
        if (s.allowedPackages.isEmpty() && !s.onboardingDone) c.defaults else s.allowedPackages

    private fun build(s: Settings, c: AppCatalog, failed: Boolean): SettingsUiState {
        val allowed = effectiveAllowed(s, c)
        return SettingsUiState(s, c.choosable.map { AppChoice(it, it.packageName in allowed) }, c.launchers, failed)
    }

    private fun update(transform: (Settings) -> Settings) {
        viewModelScope.launch { saveFailed.value = !repo.tryUpdate(transform) }
    }

    fun setTheme(theme: AppTheme) = update { it.copy(theme = theme) }

    fun toggleAllowed(pkg: String) = update { s ->
        val cur = effectiveAllowed(s, currentCatalog())
        s.copy(allowedPackages = if (pkg in cur) cur - pkg else cur + pkg)
    }

    fun setBedtime(t: LocalTime) = update { it.copy(schedule = it.schedule.copy(bedtime = t)) }

    fun setWake(t: LocalTime) = update { it.copy(schedule = it.schedule.copy(wake = t)) }

    /** Null means NONE: no original launcher. */
    fun setOriginalLauncher(pkg: String?) = update { it.copy(originalLauncher = pkg) }

    fun setWaterInterval(hours: Int) = update { it.copy(waterIntervalHours = hours.coerceIn(1, 12)) }

    fun stepWater(delta: Int) = update { it.copy(waterIntervalHours = (it.waterIntervalHours + delta).coerceIn(1, 12)) }

    /** The owner's Moments switch; the app-level hook (re)schedules or cancels the sync worker. */
    fun setMomentsEnabled(on: Boolean) = update { it.copy(momentsEnabled = on) }

    fun setWidgetShowPhoto(on: Boolean) = update { it.copy(widgetShowPhoto = on) }

    fun setMomentsNudge(on: Boolean) = update { it.copy(momentsNudge = on) }

    /** Switching never deletes friends, keys or Moments; the app-level hooks drop launcher alarms and re-arm the nudge. */
    fun setAppMode(mode: com.dumbbo.domain.AppMode) = update { it.copy(appMode = mode) }

    /** Null means NONE: no UPI app on Home. */
    fun setUpiApp(pkg: String?) = update { it.copy(upiPackage = pkg) }

    fun stepStepGoal(delta: Int) = update { it.copy(stepGoal = (it.stepGoal + delta * 500).coerceIn(1_000, 50_000)) }

    fun stepBedtimeHours(delta: Int) = update { it.copy(schedule = it.schedule.copy(bedtime = TimeStepper.hours(it.schedule.bedtime, delta))) }

    fun stepBedtimeMinutes(delta: Int) = update { it.copy(schedule = it.schedule.copy(bedtime = TimeStepper.minutes(it.schedule.bedtime, delta))) }

    fun stepWakeHours(delta: Int) = update { it.copy(schedule = it.schedule.copy(wake = TimeStepper.hours(it.schedule.wake, delta))) }

    fun stepWakeMinutes(delta: Int) = update { it.copy(schedule = it.schedule.copy(wake = TimeStepper.minutes(it.schedule.wake, delta))) }

    /** Stores the trimmed name; a blank field (mid-edit) keeps the stored name rather than erasing it. */
    fun setName(name: String) {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return
        update { it.copy(name = trimmed) }
    }
}
