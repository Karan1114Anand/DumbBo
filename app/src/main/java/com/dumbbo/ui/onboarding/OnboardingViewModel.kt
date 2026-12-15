package com.dumbbo.ui.onboarding

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.dumbbo.data.AppCatalogStore
import com.dumbbo.data.DEFAULT_SETTINGS
import com.dumbbo.data.SettingsRepository
import com.dumbbo.data.tryUpdate
import com.dumbbo.domain.AppEntry
import com.dumbbo.domain.SleepSchedule
import com.dumbbo.domain.StepsResult
import com.dumbbo.domain.StepsSource
import com.dumbbo.ui.settings.AppChoice
import com.dumbbo.ui.settings.TimeStepper
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.LocalTime
import java.time.ZonedDateTime

enum class OnboardingStep { NAME, WAKE, BEDTIME, WATER, APPS, PERMISSIONS, DONE }

data class OnboardingUiState(
    val step: OnboardingStep,
    val name: String,
    val wake: LocalTime,
    val bedtime: LocalTime,
    val waterHours: Int,
    val apps: List<AppChoice>,
    /** The permission being asked about while [step] is PERMISSIONS, else null. */
    val permission: PermissionStep?,
    val granted: Set<PermissionStep>,
    /** True while installed apps are still being read off the main thread. */
    val loading: Boolean = false,
    /** Finish could not write the settings (storage error); FINISH can be pressed again. */
    val saveFailed: Boolean = false,
    /** Health Connect is missing or unsupported on this phone; the step offers only Skip. */
    val healthUnavailable: Boolean = false,
) {
    val canNext: Boolean get() = step != OnboardingStep.NAME || name.isNotBlank()
    val schedule: SleepSchedule get() = SleepSchedule(bedtime = bedtime, wake = wake)
}

/**
 * First-run questions. Everything lives in memory until [finish], which writes it in a single
 * settings update; quitting earlier writes nothing, so onboarding simply restarts.
 */
class OnboardingViewModel(
    private val repo: SettingsRepository,
    private val catalog: AppCatalogStore,
    private val steps: StepsSource,
) : ViewModel() {
    private data class Draft(
        val step: OnboardingStep = OnboardingStep.NAME,
        val name: String = "",
        val wake: LocalTime = DEFAULT_SETTINGS.schedule.wake,
        val bedtime: LocalTime = DEFAULT_SETTINGS.schedule.bedtime,
        val water: Int = DEFAULT_SETTINGS.waterIntervalHours,
        val ticked: Set<String> = emptySet(),
        val granted: Set<PermissionStep> = emptySet(),
        /** Fixed on entering the permissions step so granting one does not shift the screen. */
        val queue: List<PermissionStep> = emptyList(),
        val queueIndex: Int = 0,
        val saveFailed: Boolean = false,
        /** Health Connect state, kept apart from [granted] because the system re-check cannot see it. */
        val healthGranted: Boolean = false,
        val healthUnavailable: Boolean = false,
    )

    /** Null while loading. The shared catalog reads the package manager off the main thread. */
    private val loaded = MutableStateFlow<List<AppEntry>?>(null)

    private val draft = MutableStateFlow(Draft())

    val state: StateFlow<OnboardingUiState> = MutableStateFlow(build(draft.value)).also { out ->
        viewModelScope.launch {
            // The first loaded catalog pre-ticks the defaults; later refreshes only update the list.
            catalog.catalog.filterNotNull().collect { c ->
                if (loaded.value == null) draft.update { it.copy(ticked = c.defaults) }
                loaded.value = c.choosable
            }
        }
        viewModelScope.launch { combine(draft, loaded) { d, _ -> build(d) }.collect { out.value = it } }
        catalog.refreshIfStale()
    }.asStateFlow()

    private fun build(d: Draft) = OnboardingUiState(
        step = d.step,
        name = d.name,
        wake = d.wake,
        bedtime = d.bedtime,
        waterHours = d.water,
        apps = installed().map { AppChoice(it, it.packageName in d.ticked) },
        permission = if (d.step == OnboardingStep.PERMISSIONS) d.queue.getOrNull(d.queueIndex) else null,
        granted = if (d.healthGranted) d.granted + PermissionStep.HEALTH_CONNECT else d.granted,
        healthUnavailable = d.healthUnavailable,
        loading = loaded.value == null,
        saveFailed = d.saveFailed,
    )

    private fun installed(): List<AppEntry> = loaded.value.orEmpty()

    fun setName(name: String) = draft.update { it.copy(name = name) }

    fun stepWakeHours(delta: Int) = draft.update { it.copy(wake = TimeStepper.hours(it.wake, delta)) }
    fun stepWakeMinutes(delta: Int) = draft.update { it.copy(wake = TimeStepper.minutes(it.wake, delta)) }
    fun stepBedtimeHours(delta: Int) = draft.update { it.copy(bedtime = TimeStepper.hours(it.bedtime, delta)) }
    fun stepBedtimeMinutes(delta: Int) = draft.update { it.copy(bedtime = TimeStepper.minutes(it.bedtime, delta)) }

    fun stepWater(delta: Int) = draft.update { it.copy(water = (it.water + delta).coerceIn(1, 12)) }

    fun toggleApp(pkg: String) = draft.update {
        if (installed().none { a -> a.packageName == pkg }) it
        else it.copy(ticked = if (pkg in it.ticked) it.ticked - pkg else it.ticked + pkg)
    }

    /** The screen re-checks the system and reports what is granted now (on resume and after a prompt). */
    fun setGranted(granted: Set<PermissionStep>) = draft.update { it.copy(granted = granted) }

    private var healthJob: Job? = null

    /**
     * Re-reads Health Connect access: granted only when a step count comes back. Unavailable shows
     * the skip hint; denied, failed or a throwing source just leave the step ungranted.
     */
    fun refreshHealth() {
        healthJob?.cancel() // a newer read supersedes an older, possibly slower one
        healthJob = viewModelScope.launch {
            val r = try {
                steps.today(ZonedDateTime.now())
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                StepsResult.Failed
            }
            ensureActive() // superseded while reading: never write a stale result
            draft.update { it.copy(healthGranted = r is StepsResult.Count, healthUnavailable = r == StepsResult.Unavailable) }
        }
    }

    /** Advances; on the permissions step this is also "skip". Blocked on a blank name. */
    fun next() = draft.update { d ->
        when (d.step) {
            OnboardingStep.NAME -> if (d.name.isBlank()) d else d.copy(step = OnboardingStep.WAKE)
            OnboardingStep.WAKE -> d.copy(step = OnboardingStep.BEDTIME)
            OnboardingStep.BEDTIME -> d.copy(step = OnboardingStep.WATER)
            OnboardingStep.WATER -> d.copy(step = OnboardingStep.APPS)
            OnboardingStep.APPS -> {
                val queue = PermissionPlan.remaining(if (d.healthGranted) d.granted + PermissionStep.HEALTH_CONNECT else d.granted)
                if (queue.isEmpty()) d.copy(step = OnboardingStep.DONE, queue = queue)
                else d.copy(step = OnboardingStep.PERMISSIONS, queue = queue, queueIndex = 0)
            }
            OnboardingStep.PERMISSIONS ->
                if (d.queueIndex + 1 < d.queue.size) d.copy(queueIndex = d.queueIndex + 1)
                else d.copy(step = OnboardingStep.DONE)
            OnboardingStep.DONE -> d
        }
    }

    fun back() = draft.update { d ->
        when (d.step) {
            OnboardingStep.NAME -> d
            OnboardingStep.WAKE -> d.copy(step = OnboardingStep.NAME)
            OnboardingStep.BEDTIME -> d.copy(step = OnboardingStep.WAKE)
            OnboardingStep.WATER -> d.copy(step = OnboardingStep.BEDTIME)
            OnboardingStep.APPS -> d.copy(step = OnboardingStep.WATER)
            OnboardingStep.PERMISSIONS ->
                if (d.queueIndex > 0) d.copy(queueIndex = d.queueIndex - 1) else d.copy(step = OnboardingStep.APPS)
            OnboardingStep.DONE ->
                if (d.queue.isEmpty()) d.copy(step = OnboardingStep.APPS)
                else d.copy(step = OnboardingStep.PERMISSIONS, queueIndex = d.queue.size - 1)
        }
    }

    private var finishing = false

    /** The only write: one atomic settings update. Does nothing before the DONE step. */
    fun finish() {
        val d = draft.value
        if (finishing || loaded.value == null || d.step != OnboardingStep.DONE || d.name.isBlank()) return
        finishing = true
        viewModelScope.launch {
            val saved = repo.tryUpdate {
                it.copy(
                    name = d.name.trim(),
                    schedule = SleepSchedule(bedtime = d.bedtime, wake = d.wake),
                    waterIntervalHours = d.water,
                    allowedPackages = d.ticked,
                    onboardingDone = true,
                )
            }
            // On failure stay on DONE with a message; FINISH may be pressed again.
            draft.update { it.copy(saveFailed = !saved) }
            if (!saved) finishing = false
        }
    }
}
