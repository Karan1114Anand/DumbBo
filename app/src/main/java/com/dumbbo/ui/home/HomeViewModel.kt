package com.dumbbo.ui.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.dumbbo.data.AppCatalogStore
import com.dumbbo.data.DEFAULT_SETTINGS
import com.dumbbo.data.MediaSource
import com.dumbbo.data.HabitStore
import com.dumbbo.data.MoodStore
import com.dumbbo.data.Pending
import com.dumbbo.data.PendingStore
import com.dumbbo.domain.CheckIn
import com.dumbbo.domain.CheckInPlanner
import com.dumbbo.domain.MoodMath
import com.dumbbo.app.ReminderRearmer
import com.dumbbo.domain.DotState
import com.dumbbo.domain.Habit
import com.dumbbo.domain.HabitMath
import com.dumbbo.domain.ReminderPlanner
import com.dumbbo.domain.MonthCell
import java.time.YearMonth
import java.util.UUID
import android.graphics.Bitmap
import android.os.SystemClock
import com.dumbbo.domain.ProgressMath
import com.dumbbo.domain.ReelAnimation
import com.dumbbo.domain.WalkmanState
import com.dumbbo.data.Settings
import com.dumbbo.data.SettingsRepository
import com.dumbbo.data.tryUpdate
import com.dumbbo.domain.AppCatalog
import com.dumbbo.domain.AppEntry
import com.dumbbo.domain.AppVisibility
import com.dumbbo.domain.Dock
import com.dumbbo.domain.DockItem
import com.dumbbo.domain.FocusController
import com.dumbbo.domain.FocusMode
import com.dumbbo.domain.FocusState
import com.dumbbo.domain.HomeAction
import com.dumbbo.domain.HomeRouter
import com.dumbbo.domain.ManualPresence
import com.dumbbo.domain.Presence
import com.dumbbo.domain.PresenceResolver
import com.dumbbo.domain.StepsResult
import com.dumbbo.domain.StepsSource
import com.dumbbo.domain.Timeline
import com.dumbbo.domain.TimelineGeometry
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.flow.collectLatest
import com.dumbbo.ui.theme.AppTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.Clock
import java.time.LocalDate
import java.time.ZonedDateTime

data class HomeUiState(
    val now: ZonedDateTime,
    val focus: FocusState,
    val presence: Presence,
    val visibleApps: List<AppEntry>,
    val dock: List<DockItem>,
    val theme: AppTheme,
    val name: String,
    /** The last settings write (the AWAKE/SLEEP toggle) failed. */
    val saveFailed: Boolean = false,
    /** Today's steps; null until the first read finishes. */
    val steps: StepsResult? = null,
    val stepGoal: Int = DEFAULT_SETTINGS.stepGoal,
    /** The chosen UPI app, if it is installed. */
    val upiApp: AppEntry? = null,
    val timeline: Timeline = TimelineGeometry.build(DEFAULT_SETTINGS.schedule, now),
    val walkman: WalkmanState = WalkmanState.Idle,
    val reelAngle: Float = 0f,
    /** Fraction played in 0..1; null when nothing is active or the length is unknown. */
    val progress: Float? = null,
    val positionText: String = "0:00",
    val durationText: String = "--:--",
    val habits: List<HabitRow> = emptyList(),
    /** False until the habit store has emitted once; keeps the UI from flashing the empty state. */
    val habitsLoaded: Boolean = false,
    /** Today's reminder positions on the day bar (fractions 0..1, sorted, de-duplicated). */
    val reminderDots: List<Float> = emptyList(),
    /** A mood check-in is waiting and the owner is awake. */
    val moodPrompt: Boolean = false,
    /** A water reminder is waiting and the owner is awake. */
    val waterPopup: Boolean = false,
    /** The gentle suggestion line, or null. */
    val suggestion: String? = null,
)

const val SUGGESTION_TEXT = "Been heavy lately? Maybe talk to someone you trust."

private data class MoodUi(val moodPrompt: Boolean, val waterPopup: Boolean, val suggestion: String?)

/** One habit as the home shows it: seven dots (oldest first, last is today) and the current streak. */
data class HabitRow(val id: String, val name: String, val dots: List<DotState>, val streak: Int)

sealed interface AddOutcome {
    data class Added(val id: String) : AddOutcome
    data object EmptyName : AddOutcome
    data object TooMany : AddOutcome
    data object SaveFailed : AddOutcome
}

sealed interface RenameOutcome {
    data object Renamed : RenameOutcome
    data object EmptyName : RenameOutcome
    data object NotFound : RenameOutcome
    data object SaveFailed : RenameOutcome
}

/** Rows plus whether the store has emitted yet. */
private data class HabitsUi(val rows: List<HabitRow>, val loaded: Boolean, val dots: List<Float> = emptyList())

sealed interface ReminderOutcome {
    data object Saved : ReminderOutcome
    data object OutsideWaking : ReminderOutcome
    data object NotFound : ReminderOutcome
    data object SaveFailed : ReminderOutcome
}

private data class MediaUi(
    val walkman: WalkmanState,
    val reelAngle: Float,
    val progress: Float?,
    val positionText: String,
    val durationText: String,
)

/** What the home shows from the app catalog; recomputed only when its inputs change, not every tick. */
private data class HomeApps(val visible: List<AppEntry>, val dock: List<DockItem>, val upi: AppEntry? = null)

class HomeViewModel(
    private val settings: SettingsRepository,
    private val catalog: AppCatalogStore,
    private val focus: FocusController,
    private val clock: Clock,
    private val stepsSource: StepsSource,
    private val media: MediaSource,
    private val habitStore: HabitStore,
    /** Same time base as [com.dumbbo.domain.NowPlaying.positionUpdatedAtMs] (elapsed realtime). */
    private val elapsedRealtimeMs: () -> Long = { SystemClock.elapsedRealtime() },
    private val reminders: ReminderRearmer = ReminderRearmer { },
    private val moodStore: MoodStore,
    private val pendingStore: PendingStore,
    /** Re-arms the mood and water alarms after an answer. */
    private val moodWater: ReminderRearmer = ReminderRearmer { },
    /** Called after the owner answers in-app, so the matching already-posted notification can be cancelled. */
    private val onAnswered: (com.dumbbo.app.MoodWaterKind) -> Unit = {},
) : ViewModel() {

    private val apps: StateFlow<AppCatalog> =
        catalog.catalog.map { it ?: AppCatalog.EMPTY }
            .stateIn(viewModelScope, SharingStarted.Eagerly, catalog.catalog.value ?: AppCatalog.EMPTY)

    private val latestSettings: StateFlow<Settings> =
        settings.settings.stateIn(viewModelScope, SharingStarted.Eagerly, DEFAULT_SETTINGS)

    private val saveFailed = MutableStateFlow(false)

    /** The current time once per second (aligned to the second); each tick also advances the countdown. */
    private val now: StateFlow<ZonedDateTime> = flow {
        while (true) {
            focus.tick()
            emit(ZonedDateTime.now(clock))
            delay(1_000L - clock.millis() % 1_000L)
        }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, ZonedDateTime.now(clock))

    private val presence: StateFlow<Presence> =
        combine(latestSettings, now) { s, n -> presenceOf(s, n) }
            .distinctUntilChanged()
            .stateIn(viewModelScope, SharingStarted.Eagerly, presenceOf(latestSettings.value, now.value))

    private val mode = focus.state.map { modeOf(it) }.distinctUntilChanged()

    private val homeApps: StateFlow<HomeApps> =
        combine(latestSettings, mode, presence, apps) { s, m, p, a -> homeAppsOf(s, m, p, a) }
            .distinctUntilChanged()
            .stateIn(
                viewModelScope,
                SharingStarted.Eagerly,
                homeAppsOf(latestSettings.value, modeOf(focus.state.value), presence.value, apps.value),
            )

    /** Null until the store's first emission. */
    private val habitListOrNull: StateFlow<List<Habit>?> =
        habitStore.habits.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /** Today as an epoch day in the clock's zone; changes at local midnight (DST-safe via LocalDate). */
    private val todayEpoch: StateFlow<Long> =
        now.map { it.toLocalDate().toEpochDay() }.distinctUntilChanged()
            .stateIn(viewModelScope, SharingStarted.Eagerly, now.value.toLocalDate().toEpochDay())

    private val habitRows: StateFlow<HabitsUi> =
        combine(habitListOrNull, todayEpoch) { l, t -> habitsUiOf(l, t) }
            .stateIn(viewModelScope, SharingStarted.Eagerly, habitsUiOf(habitListOrNull.value, todayEpoch.value))

    private val pending: StateFlow<Pending> =
        pendingStore.state.stateIn(viewModelScope, SharingStarted.Eagerly, Pending())

    /** All saved check-ins; the history screen derives its rows from this, never from the 1 s state. */
    val checkIns: StateFlow<List<CheckIn>> =
        moodStore.checkIns.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    /** The zone that splits check-ins into local days. */
    val zone: java.time.ZoneId get() = clock.zone

    /** Day the suggestion was dismissed, kept in memory so it hides at once even if the write fails. */
    private val dismissedDay = MutableStateFlow<Long?>(null)

    private val moodUi: StateFlow<MoodUi> =
        combine(pending, checkIns, presence, todayEpoch, dismissedDay) { p, c, pr, today, d -> moodUiOf(p, c, pr, today, d) }
            .distinctUntilChanged()
            .stateIn(
                viewModelScope, SharingStarted.Eagerly,
                moodUiOf(pending.value, checkIns.value, presence.value, todayEpoch.value, null),
            )

    private fun moodUiOf(p: Pending, c: List<CheckIn>, pr: Presence, today: Long, memDay: Long?): MoodUi {
        val awake = pr == Presence.AWAKE
        val date = LocalDate.ofEpochDay(today)
        val dismissed = today == memDay || today == p.suggestionDismissedDay
        val heavy = !dismissed && MoodMath.lowStreak(MoodMath.dailyWords(MoodMath.dailyScores(c, clock.zone)), date)
        return MoodUi(awake && p.moodPending, awake && p.waterPending, if (heavy) SUGGESTION_TEXT else null)
    }

    private val steps = MutableStateFlow<StepsResult?>(null)

    /** Whether the home screen is resumed; the 60 s step cadence only runs while it is. */
    private val screenActive = MutableStateFlow(true)

    /** True while Home pages 1 or 2 are showing and no other screen covers Home. */
    private val mediaOnScreen = MutableStateFlow(false)

    private val reelAngle = MutableStateFlow(0f)

    private val mediaUi: StateFlow<MediaUi> =
        combine(media.state, reelAngle) { w, a -> mediaUiOf(w, a) }
            .stateIn(viewModelScope, SharingStarted.Eagerly, mediaUiOf(media.state.value, 0f))

    /** The current album art, for the Walkman page. */
    val albumArt: StateFlow<Bitmap?> get() = media.albumArt

    private var readJob: Job? = null
    private var readDay: LocalDate? = null
    private var readId = 0

    val state: StateFlow<HomeUiState> =
        combine(now, focus.state, presence, homeApps, latestSettings) { n, f, p, h, s -> build(n, f, p, h, s) }
            .combine(saveFailed) { st, failed -> st.copy(saveFailed = failed) }
            .combine(steps) { st, r -> st.copy(steps = r) }
            .combine(habitRows) { st, h -> st.copy(habits = h.rows, habitsLoaded = h.loaded, reminderDots = h.dots) }
            .combine(moodUi) { st, m -> st.copy(moodPrompt = m.moodPrompt, waterPopup = m.waterPopup, suggestion = m.suggestion) }
            .combine(mediaUi) { st, m ->
                st.copy(
                    walkman = m.walkman, reelAngle = m.reelAngle, progress = m.progress,
                    positionText = m.positionText, durationText = m.durationText,
                )
            }
            .stateIn(
                viewModelScope,
                SharingStarted.Eagerly,
                build(now.value, focus.state.value, presence.value, homeApps.value, latestSettings.value)
                    .withMedia(mediaUi.value).copy(
                        moodPrompt = moodUi.value.moodPrompt, waterPopup = moodUi.value.waterPopup,
                        suggestion = moodUi.value.suggestion,
                    ).copy(habits = habitRows.value.rows, habitsLoaded = habitRows.value.loaded,
                        reminderDots = habitRows.value.dots),
            )

    init {
        catalog.refreshIfStale()
        // Reads once on (re)activation, then every 60 s; cancelled while the screen is not resumed.
        viewModelScope.launch {
            screenActive.collectLatest { active ->
                if (!active) return@collectLatest
                while (true) {
                    refreshSteps()
                    delay(STEPS_REFRESH_MS)
                }
            }
        }
        // The reel ticks once a second, only while resumed, on screen and playing.
        viewModelScope.launch {
            combine(screenActive, mediaOnScreen, media.state) { active, onScreen, w ->
                active && onScreen && (w as? WalkmanState.Active)?.nowPlaying?.isPlaying == true
            }.distinctUntilChanged().collectLatest { run ->
                if (!run) return@collectLatest
                while (true) {
                    delay(MEDIA_TICK_MS)
                    reelAngle.value = ReelAnimation.advance(reelAngle.value, MEDIA_TICK_MS, true)
                }
            }
        }
    }

    private fun habitsUiOf(l: List<Habit>?, today: Long) = HabitsUi(
        rowsOf(l ?: emptyList(), today), l != null,
        TimelineGeometry.reminderDots(l ?: emptyList(), LocalDate.ofEpochDay(today), clock.zone),
    )

    private fun rowsOf(l: List<Habit>, today: Long) =
        l.map { HabitRow(it.id, it.name, HabitMath.lastSevenDots(it, today), HabitMath.streak(it, today)) }

    /**
     * Runs [transform] atomically in the store, in viewModelScope (so a closing dialog cannot cancel
     * it). Returns whether the write succeeded and sets [saveFailed] like [togglePresence]; never throws.
     */
    private suspend fun writeHabits(transform: (List<Habit>) -> List<Habit>): Boolean {
        val ok = try {
            habitStore.update(transform)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            false
        }
        saveFailed.value = !ok
        if (ok) runCatching { reminders.rearm() }
        return ok
    }

    private fun mutateHabits(transform: (List<Habit>) -> List<Habit>) {
        viewModelScope.launch { writeHabits(transform) }
    }

    /**
     * Snapshot of the habit as last emitted by the store, or null. Not reactive: the editor must
     * redraw from [HomeUiState.habits] (and re-query) after each change.
     */
    fun habitById(id: String): Habit? = habitListOrNull.value?.firstOrNull { it.id == id }

    /** Toggles the VM's current day, which follows the 1 s ticker (up to 1 s behind the wall clock at midnight). */
    fun onSwapDock(a: String, b: String) {
        viewModelScope.launch { settings.tryUpdate { it.copy(dockOrder = Dock.swapped(it.dockOrder, a, b)) } }
    }

    fun onToggleHabitToday(id: String) {
        val today = todayEpoch.value
        mutateHabits { l -> l.map { if (it.id == id) HabitMath.toggle(it, today, today) else it } }
    }

    /**
     * Flips one day (epoch day) of a habit, e.g. from the editor's month grid. Days after the VM's
     * current day are ignored (also re-checked inside the atomic transform).
     */
    fun onToggleHabitDay(id: String, epochDay: Long) {
        val today = todayEpoch.value
        if (epochDay > today) return
        mutateHabits { l -> l.map { if (it.id == id) HabitMath.toggle(it, epochDay, today) else it } }
    }

    /**
     * Adds a habit (with [weekdays], max 12) in one write. The outcome is decided inside the atomic transform and
     * reported after the write completes, so concurrent adds cannot both report success.
     */
    fun onAddHabit(name: String, weekdays: Int = Habit.ALL_DAYS, onResult: (AddOutcome) -> Unit = {}) {
        // An invalid schedule (0 or out of range) falls back to every day.
        val mask = if (weekdays in 1..Habit.ALL_DAYS) weekdays else Habit.ALL_DAYS
        val clean = HabitMath.sanitizeName(name) ?: return onResult(AddOutcome.EmptyName)
        viewModelScope.launch {
            var outcome: AddOutcome = AddOutcome.TooMany
            val ok = writeHabits { l ->
                if (l.size >= MAX_HABITS) {
                    outcome = AddOutcome.TooMany
                    l
                } else {
                    val id = UUID.randomUUID().toString()
                    outcome = AddOutcome.Added(id)
                    l + Habit(id, clean, emptySet(), mask)
                }
            }
            onResult(if (ok) outcome else AddOutcome.SaveFailed)
        }
    }

    /** Renames after sanitizing; the outcome is decided inside the atomic transform and reported after the write. */
    fun onRenameHabit(id: String, name: String, onResult: (RenameOutcome) -> Unit = {}) {
        val clean = HabitMath.sanitizeName(name) ?: return onResult(RenameOutcome.EmptyName)
        viewModelScope.launch {
            var outcome: RenameOutcome = RenameOutcome.NotFound
            val ok = writeHabits { l ->
                if (l.none { it.id == id }) {
                    outcome = RenameOutcome.NotFound
                    l
                } else {
                    outcome = RenameOutcome.Renamed
                    l.map { if (it.id == id) it.copy(name = clean) else it }
                }
            }
            onResult(if (ok) outcome else RenameOutcome.SaveFailed)
        }
    }

    fun onDeleteHabit(id: String) = mutateHabits { l -> l.filter { it.id != id } }

    /** Moves the habit by [delta] places (negative = up), clamped to the list bounds. */
    fun onMoveHabit(id: String, delta: Int) = mutateHabits { l ->
        val from = l.indexOfFirst { it.id == id }
        if (from < 0) return@mutateHabits l
        val to = (from.toLong() + delta).coerceIn(0L, (l.size - 1).toLong()).toInt()
        if (to == from) l else l.toMutableList().also { it.add(to, it.removeAt(from)) }
    }

    /** [mask] must be 1..127 (bit 0 = Monday); anything else is ignored. */
    fun onSetHabitWeekdays(id: String, mask: Int) {
        if (mask !in 1..Habit.ALL_DAYS) return
        mutateHabits { l -> l.map { if (it.id == id) it.copy(weekdays = mask) else it } }
    }

    /** The current waking-hours schedule (for the editor's default reminder time). */
    val schedule: com.dumbbo.domain.SleepSchedule get() = latestSettings.value.schedule

    /**
     * Sets or clears ([minute] null) the habit's reminder. The waking-hours check uses the settings
     * schedule and is decided inside the atomic transform; the outcome is reported after the write.
     */
    fun onSetHabitReminder(id: String, minute: Int?, onResult: (ReminderOutcome) -> Unit = {}) {
        viewModelScope.launch {
            var outcome: ReminderOutcome = ReminderOutcome.NotFound
            val ok = writeHabits { l ->
                val schedule = latestSettings.value.schedule
                if (l.none { it.id == id }) {
                    outcome = ReminderOutcome.NotFound
                    l
                } else if (minute != null && !ReminderPlanner.insideWaking(minute, schedule)) {
                    outcome = ReminderOutcome.OutsideWaking
                    l
                } else {
                    outcome = ReminderOutcome.Saved
                    l.map { if (it.id == id) it.copy(reminderMinute = minute) else it }
                }
            }
            onResult(if (ok) outcome else ReminderOutcome.SaveFailed)
        }
    }

    private suspend fun writePending(transform: (Pending) -> Pending): Boolean {
        val ok = try {
            pendingStore.update(transform)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            false
        }
        saveFailed.value = !ok
        runCatching { moodWater.rearm() }
        return ok
    }

    /**
     * Saves a check-in for the VM's current time and clears the prompt. [onResult] gets false for an empty
     * selection (nothing written) or a failed write (also sets [HomeUiState.saveFailed]). Never throws.
     */
    fun onSubmitMood(words: List<String>, onResult: (Boolean) -> Unit = {}) {
        if (words.isEmpty()) return onResult(false)
        viewModelScope.launch {
            val at = clock.millis()
            val saved = try {
                moodStore.add(CheckIn(at, words))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                false
            }
            if (!saved) {
                // Unknown words or a failed write: only a failure is worth flagging.
                saveFailed.value = words.any { com.dumbbo.domain.MoodWords.byName(it) != null }
                return@launch onResult(false)
            }
            // The check-in is stored: a failed flag write must not report failure (a retry would duplicate it).
            writePending { it.copy(moodPending = false, lastMoodMillis = at) }
            saveFailed.value = false
            answered(com.dumbbo.app.MoodWaterKind.MOOD)
            onResult(true)
        }
    }

    fun onWaterDone() {
        viewModelScope.launch {
            val at = clock.millis()
            writePending { it.copy(waterPending = false, lastWaterMillis = at, waterSnoozeAtMillis = null) }
            answered(com.dumbbo.app.MoodWaterKind.WATER)
        }
    }

    /** Hides the popup and asks again in 10 minutes; past bedtime there is no second ask. */
    fun onWaterLater() {
        viewModelScope.launch {
            val until = CheckInPlanner.snooze(ZonedDateTime.now(clock), latestSettings.value.schedule)
                ?.toInstant()?.toEpochMilli()
            writePending { it.copy(waterPending = false, waterSnoozeAtMillis = until) }
            answered(com.dumbbo.app.MoodWaterKind.WATER)
        }
    }

    private fun answered(kind: com.dumbbo.app.MoodWaterKind) {
        runCatching { onAnswered(kind) }
    }

    /** Hides the suggestion for the rest of today (remembered across restarts). */
    fun onDismissSuggestion() {
        val today = todayEpoch.value
        dismissedDay.value = today
        viewModelScope.launch { writePending { it.copy(suggestionDismissedDay = today) } }
    }

    /** Snapshot month cells for the calendar (redraw from state.habits);  [month] outside 1..12 is clamped. Empty for an unknown id. */
    fun habitGrid(id: String, year: Int, month: Int): List<MonthCell> {
        val h = habitById(id) ?: return emptyList()
        val ym = YearMonth.of(year.coerceIn(-999_999, 999_999), month.coerceIn(1, 12))
        return HabitMath.monthGrid(h, ym.year, ym.monthValue, todayEpoch.value)
    }

    /** True while Home pages 1 or 2 are showing and nothing (settings, all apps, onboarding) covers Home. */
    fun setMediaOnScreen(onScreen: Boolean) {
        mediaOnScreen.value = onScreen
    }

    /** Re-checks notification access and re-registers the session listeners. Never throws. */
    fun refreshMedia() = safely { media.refreshAccess() }

    /** Drops the session listeners while Home is not visible. Never throws. */
    fun releaseMedia() = safely { media.release() }

    fun onPlayPause() = safely {
        val np = (media.state.value as? WalkmanState.Active)?.nowPlaying ?: return@safely
        if (np.isPlaying) media.pause() else media.play()
    }

    fun onNext() = safely { media.next() }

    fun onPrevious() = safely { media.previous() }

    /** Seeks relative to the live position; ignored unless the session allows seeking. */
    fun onSeekBy(deltaMs: Long) = safely {
        val np = (media.state.value as? WalkmanState.Active)?.nowPlaying ?: return@safely
        if (!np.canSeek) return@safely
        media.seekTo(ProgressMath.seekTarget(np, elapsedRealtimeMs(), deltaMs))
    }

    /** Seeks to a point on the progress bar (0..1); ignored unless the session allows seeking and the length is known. */
    fun onSeekToFraction(fraction: Float) = safely {
        val np = (media.state.value as? WalkmanState.Active)?.nowPlaying ?: return@safely
        if (!np.canSeek) return@safely
        ProgressMath.seekToFraction(np, fraction)?.let { media.seekTo(it) }
    }

    private inline fun safely(block: () -> Unit) {
        try {
            block()
        } catch (e: Exception) {
            // A media command is best-effort; it must never crash Home.
        } catch (e: LinkageError) {
            // Platform API missing on this device.
        }
    }

    private fun mediaUiOf(w: WalkmanState, angle: Float): MediaUi {
        val np = (w as? WalkmanState.Active)?.nowPlaying
            ?: return MediaUi(w, angle, null, "0:00", "--:--")
        val at = elapsedRealtimeMs()
        return MediaUi(
            walkman = w,
            reelAngle = angle,
            progress = ProgressMath.fraction(np, at),
            positionText = ProgressMath.clock(ProgressMath.positionNow(np, at)),
            durationText = if (np.durationMs > 0L) ProgressMath.clock(np.durationMs) else "--:--",
        )
    }

    private fun HomeUiState.withMedia(m: MediaUi) = copy(
        walkman = m.walkman, reelAngle = m.reelAngle, progress = m.progress,
        positionText = m.positionText, durationText = m.durationText,
    )

    /** The UI calls this from onResume (true) and onPause (false). Pausing cancels a read in flight. */
    fun setScreenActive(active: Boolean) {
        if (!active) {
            readJob?.cancel()
            readJob = null
        }
        screenActive.value = active
    }

    /**
     * Reads today's steps. A read already running for the same day absorbs the call; one for an
     * older day is cancelled and replaced. Never throws; a hung read times out to Failed.
     */
    fun refreshSteps() {
        val at = ZonedDateTime.now(clock)
        val running = readJob
        if (running?.isActive == true && readDay == at.toLocalDate()) return
        running?.cancel()
        val id = ++readId
        readDay = at.toLocalDate()
        readJob = viewModelScope.launch {
            val result = try {
                withTimeoutOrNull(STEPS_TIMEOUT_MS) { stepsSource.today(at) } ?: StepsResult.Failed
            } catch (e: CancellationException) {
                currentCoroutineContext().ensureActive() // a real cancellation propagates
                StepsResult.Failed // the source threw its own CancellationException
            } catch (e: Exception) {
                StepsResult.Failed
            }
            if (id == readId) steps.value = result // never let a superseded read overwrite a newer one
        }
    }

    /** The Health Connect permission dialog closed: read again. */
    fun onStepsPermissionResult() = refreshSteps()

    /** Re-reads installed apps in the background, only if something changed. Cheap; call on resume. */
    fun refreshApps() {
        catalog.refreshIfStale()
    }

    fun requestNormal() = focus.requestNormal()

    fun cancelCountdown() = focus.cancel()

    fun returnToSimple() = focus.returnToSimple()

    fun togglePresence() {
        viewModelScope.launch {
            saveFailed.value = !settings.tryUpdate { s ->
                val now = ZonedDateTime.now(clock)
                val current = PresenceResolver.resolve(s.schedule, s.manualPresence, now)
                val next = if (current == Presence.AWAKE) Presence.SLEEP else Presence.AWAKE
                s.copy(manualPresence = ManualPresence(next, now))
            }
        }
    }

    /** Uses the cached launcher list: no package-manager work on a Home press. */
    fun onHomePressed(widgetSession: Boolean = false): HomeAction =
        HomeRouter.onHomePressed(focus.state.value, latestSettings.value.originalLauncher, apps.value.launcherPackages, widgetSession)

    /** The configured original launcher package, or null. */
    fun originalLauncher(): String? = latestSettings.value.originalLauncher

    private fun presenceOf(s: Settings, now: ZonedDateTime) = PresenceResolver.resolve(s.schedule, s.manualPresence, now)

    private fun modeOf(f: FocusState) = if (f is FocusState.Normal) FocusMode.NORMAL else FocusMode.SIMPLE

    private fun homeAppsOf(s: Settings, mode: FocusMode, presence: Presence, a: AppCatalog): HomeApps {
        // Until onboarding writes the allowed list, fall back to the default matches.
        val allowed = if (s.onboardingDone) s.allowedPackages else a.defaults
        val visible = AppVisibility.visible(a.all, allowed, mode, presence, a.essentials, a.sms)
        val upi = a.all.firstOrNull { it.packageName == s.upiPackage }
        return HomeApps(visible, Dock.pick(visible, a.essentials.phone, a.camera, upi), upi)
    }

    private fun build(now: ZonedDateTime, f: FocusState, p: Presence, h: HomeApps, s: Settings) =
        HomeUiState(
            now = now, focus = f, presence = p, visibleApps = h.visible, dock = Dock.arrange(h.dock, s.dockOrder), theme = s.theme, name = s.name,
            stepGoal = s.stepGoal, timeline = TimelineGeometry.build(s.schedule, now), upiApp = h.upi,
        )
}

private const val MAX_HABITS = 12
private const val STEPS_REFRESH_MS = 60_000L
private const val MEDIA_TICK_MS = 1_000L
private const val STEPS_TIMEOUT_MS = 10_000L
