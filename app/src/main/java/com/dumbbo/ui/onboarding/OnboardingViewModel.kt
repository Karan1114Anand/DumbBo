package com.dumbbo.ui.onboarding

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.dumbbo.data.AppCatalogStore
import com.dumbbo.data.DEFAULT_SETTINGS
import com.dumbbo.data.SettingsRepository
import com.dumbbo.data.tryUpdate
import com.dumbbo.domain.AppEntry
import com.dumbbo.domain.AppMode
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

enum class OnboardingStep { MODE, NAME, WAKE, BEDTIME, WATER, APPS, MOMENTS, PERMISSIONS, DONE }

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
    val mode: AppMode = AppMode.LAUNCHER,
    /** Moments-only: turn Moments on at the end (default yes). */
    val momentsOn: Boolean = true,
    /** BACK is offered (not on the first screen of the flow). */
    val canBack: Boolean = false,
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
        val mode: AppMode = AppMode.LAUNCHER,
        /** The mode choice screen comes first (set by [beginFresh]; tests and the old flow start at NAME). */
        val askMode: Boolean = false,
        /** A Moments-only owner switching to the launcher: only the launcher steps. */
        val launcherOnly: Boolean = false,
        val momentsOn: Boolean = true,
    ) {
        val plan: List<OnboardingStep> get() = OnboardingPlan.steps(mode, askMode, launcherOnly)
    }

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
        loading = loaded.value == null && d.mode == AppMode.LAUNCHER,
        saveFailed = d.saveFailed,
        mode = d.mode,
        momentsOn = d.momentsOn,
        canBack = d.step != d.plan.first() || d.launcherOnly,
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
        // Moments only never touches Health Connect (and nothing is known before the mode is chosen).
        if (draft.value.step == OnboardingStep.MODE || draft.value.mode != AppMode.LAUNCHER) return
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

    /** First run on a fresh install: starts at the mode choice. */
    private var begun = false
    private var setupStarted = false

    /** Idempotent: a recomposition or rotation must not send the owner back to the first screen. */
    fun beginFresh() {
        if (begun) return
        begun = true
        draft.update { it.copy(step = OnboardingStep.MODE, askMode = true) }
    }

    /** A Moments-only owner switched to the launcher: only the launcher steps, the stored [name] kept. */
    fun startLauncherSetup(name: String) {
        if (setupStarted) return
        setupStarted = true
        finishing = false
        val ticked = catalog.catalog.value?.defaults.orEmpty()
        draft.value = if (name.isBlank()) {
            Draft(step = OnboardingStep.NAME, ticked = ticked)
        } else {
            Draft(step = OnboardingStep.WAKE, name = name, ticked = ticked, launcherOnly = true)
        }
    }

    fun chooseMode(mode: AppMode) = draft.update {
        if (it.step != OnboardingStep.MODE) it
        else {
            val plan = OnboardingPlan.steps(mode, it.askMode, false)
            it.copy(mode = mode, step = plan[plan.indexOf(OnboardingStep.MODE) + 1])
        }
    }.also { if (mode == AppMode.LAUNCHER) refreshHealth() }

    fun setMomentsOn(on: Boolean) = draft.update { it.copy(momentsOn = on) }

    /** Advances; on the permissions step this is also "skip". Blocked on a blank name. */
    fun next() = draft.update { d ->
        val plan = d.plan
        when (d.step) {
            OnboardingStep.MODE -> d // only chooseMode leaves it
            OnboardingStep.PERMISSIONS ->
                if (d.queueIndex + 1 < d.queue.size) d.copy(queueIndex = d.queueIndex + 1)
                else d.copy(step = OnboardingStep.DONE)
            OnboardingStep.DONE -> d
            else -> {
                if (d.step == OnboardingStep.NAME && d.name.isBlank()) return@update d
                val target = plan.getOrNull(plan.indexOf(d.step) + 1) ?: return@update d
                if (target == OnboardingStep.PERMISSIONS) {
                    val queue = PermissionPlan.forMode(d.mode, if (d.healthGranted) d.granted + PermissionStep.HEALTH_CONNECT else d.granted)
                    if (queue.isEmpty()) d.copy(step = OnboardingStep.DONE, queue = queue)
                    else d.copy(step = OnboardingStep.PERMISSIONS, queue = queue, queueIndex = 0)
                } else d.copy(step = target)
            }
        }
    }

    /** BACK at the first launcher-setup step: cancel and stay Moments only. */
    fun back() {
        val d = draft.value
        if (d.launcherOnly && d.step == d.plan.first()) {
            setupStarted = false
            viewModelScope.launch { repo.tryUpdate { it.copy(appMode = AppMode.MOMENTS_ONLY) } }
            return
        }
        backStep()
    }

    private fun backStep() = draft.update { d ->
        val plan = d.plan
        val before = plan.getOrNull(plan.indexOf(OnboardingStep.PERMISSIONS) - 1) ?: return@update d
        when (d.step) {
            OnboardingStep.PERMISSIONS ->
                if (d.queueIndex > 0) d.copy(queueIndex = d.queueIndex - 1) else d.copy(step = before)
            OnboardingStep.DONE ->
                if (d.queue.isEmpty()) d.copy(step = before)
                else d.copy(step = OnboardingStep.PERMISSIONS, queueIndex = d.queue.size - 1)
            else -> plan.getOrNull(plan.indexOf(d.step) - 1)?.let { d.copy(step = it) } ?: d
        }
    }

    private var finishing = false

    /** The only write: one atomic settings update. Does nothing before the DONE step. */
    fun finish() {
        val d = draft.value
        if (finishing || (loaded.value == null && d.mode == AppMode.LAUNCHER) || d.step != OnboardingStep.DONE || d.name.isBlank()) return
        finishing = true
        viewModelScope.launch {
            val saved = repo.tryUpdate {
                when {
                    // Moments only: no schedule, apps or permissions of the launcher; they run if the owner switches later.
                    d.mode == AppMode.MOMENTS_ONLY -> it.copy(
                        name = d.name.trim(),
                        appMode = AppMode.MOMENTS_ONLY,
                        momentsEnabled = d.momentsOn,
                        launcherSetupPending = true,
                        onboardingDone = true,
                    )
                    d.launcherOnly -> it.copy(
                        schedule = SleepSchedule(bedtime = d.bedtime, wake = d.wake),
                        waterIntervalHours = d.water,
                        allowedPackages = d.ticked,
                        appMode = AppMode.LAUNCHER,
                        launcherSetupPending = false,
                    )
                    else -> it.copy(
                        name = d.name.trim(),
                        schedule = SleepSchedule(bedtime = d.bedtime, wake = d.wake),
                        waterIntervalHours = d.water,
                        allowedPackages = d.ticked,
                        appMode = AppMode.LAUNCHER,
                        launcherSetupPending = false,
                        onboardingDone = true,
                    )
                }
            }
            // On failure stay on DONE with a message; FINISH may be pressed again.
            draft.update { it.copy(saveFailed = !saved) }
            if (!saved) finishing = false
        }
    }
}
