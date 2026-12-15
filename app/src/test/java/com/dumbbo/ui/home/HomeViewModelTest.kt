package com.dumbbo.ui.home

import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.dumbbo.data.DEFAULT_SETTINGS
import com.dumbbo.data.Settings
import com.dumbbo.data.SettingsRepository
import com.dumbbo.data.HabitStore
import com.dumbbo.data.MoodStore
import com.dumbbo.data.Pending
import com.dumbbo.data.PendingStore
import com.dumbbo.app.ReminderRearmer
import com.dumbbo.domain.CheckIn
import com.dumbbo.domain.MoodWords
import com.dumbbo.domain.AppEntry
import com.dumbbo.domain.DotState
import com.dumbbo.domain.Habit
import com.dumbbo.domain.DockItem
import com.dumbbo.domain.FocusController
import com.dumbbo.domain.FocusState
import com.dumbbo.domain.HomeAction
import com.dumbbo.domain.Presence
import com.dumbbo.domain.SleepEssentials
import com.dumbbo.domain.StepsResult
import com.dumbbo.domain.StepsSource
import com.dumbbo.domain.TimelineGeometry
import com.dumbbo.data.MediaSource
import com.dumbbo.domain.NowPlaying
import com.dumbbo.domain.WalkmanState
import android.graphics.Bitmap
import kotlinx.coroutines.CompletableDeferred
import java.time.ZonedDateTime
import com.dumbbo.testing.FakeAppSource
import com.dumbbo.testing.catalogStore
import com.dumbbo.testing.launcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.time.Clock
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId

private class FakeSettings(initial: Settings) : SettingsRepository {
    val flow = MutableStateFlow(initial)
    var failWrites = false
    override val settings: StateFlow<Settings> = flow
    override suspend fun update(transform: (Settings) -> Settings) {
        if (failWrites) throw IOException("disk full")
        flow.value = transform(flow.value)
    }
}

private class FakeHabitStore(initial: List<Habit> = emptyList()) : HabitStore {
    val flow = MutableStateFlow(initial)
    var fail = false
    var throwOnWrite = false
    override val habits: kotlinx.coroutines.flow.Flow<List<Habit>> = flow
    override suspend fun save(list: List<Habit>): Boolean {
        if (fail) return false
        flow.value = list
        return true
    }
    override suspend fun update(transform: (List<Habit>) -> List<Habit>): Boolean {
        if (throwOnWrite) throw IOException("boom")
        if (fail) return false
        flow.value = transform(flow.value)
        return true
    }
}

private class FakeMoodStore : MoodStore {
    val flow = MutableStateFlow<List<CheckIn>>(emptyList())
    var fail = false
    var throwOnWrite = false
    override val checkIns: kotlinx.coroutines.flow.Flow<List<CheckIn>> = flow
    override suspend fun add(c: CheckIn): Boolean {
        if (throwOnWrite) throw IOException("boom")
        if (fail || c.words.none { MoodWords.byName(it) != null }) return false
        flow.value = (flow.value + c).sortedBy { it.epochMillis }
        return true
    }
    override suspend fun prune(olderThanMillis: Long) = true
}

private class FakePending(initial: Pending = Pending()) : PendingStore {
    val flow = MutableStateFlow(initial)
    var fail = false
    override val state: kotlinx.coroutines.flow.Flow<Pending> = flow
    override suspend fun update(transform: (Pending) -> Pending): Boolean {
        if (fail) return false
        flow.value = transform(flow.value)
        return true
    }
}

private class FakeSteps(var next: (ZonedDateTime) -> StepsResult = { StepsResult.Count(100) }) : StepsSource {
    var calls = 0
    var gate: CompletableDeferred<Unit>? = null
    /** Consumed by the next call only; awaited without honouring cancellation. */
    var stubbornGate: CompletableDeferred<Unit>? = null
    var cancelled = 0
    override suspend fun today(now: ZonedDateTime): StepsResult {
        calls++
        val sg = stubbornGate
        stubbornGate = null
        if (sg != null) {
            val r = next(now)
            kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) { sg.await() }
            return r
        }
        try {
            gate?.await()
        } catch (e: kotlinx.coroutines.CancellationException) {
            cancelled++
            throw e
        }
        return next(now)
    }
    override fun permission() = "perm"
}

private class FakeMedia(initial: WalkmanState = WalkmanState.Idle) : MediaSource {
    val flow = MutableStateFlow(initial)
    override val state: StateFlow<WalkmanState> = flow
    override val albumArt: StateFlow<Bitmap?> = MutableStateFlow(null)
    var refreshes = 0
    var releases = 0
    var plays = 0
    var pauses = 0
    var nexts = 0
    var previouses = 0
    val seeks = mutableListOf<Long>()
    var throwOnCommand = false
    private fun maybeThrow() { if (throwOnCommand) throw IllegalStateException("boom") }
    override fun refreshAccess() { refreshes++; maybeThrow() }
    override fun release() { releases++; maybeThrow() }
    override fun play() { plays++; maybeThrow() }
    override fun pause() { pauses++; maybeThrow() }
    override fun next() { nexts++; maybeThrow() }
    override fun previous() { previouses++; maybeThrow() }
    override fun seekTo(positionMs: Long) { seeks += positionMs; maybeThrow() }
}

private fun playing(
    isPlaying: Boolean = true,
    canSeek: Boolean = true,
    positionMs: Long = 10_000,
    durationMs: Long = 100_000,
) = NowPlaying("T", "A", durationMs, positionMs, 0L, 1f, isPlaying, true, true, canSeek)

private class MutableClock(var instant: Instant, private val zone: ZoneId) : Clock() {
    override fun getZone(): ZoneId = zone
    override fun withZone(zone: ZoneId): Clock = MutableClock(instant, zone)
    override fun instant(): Instant = instant
}

@OptIn(ExperimentalCoroutinesApi::class)
class HomeViewModelTest {
    private val zone = ZoneId.of("Asia/Kolkata")

    // 12:00 — inside waking hours for the default 23:00–06:30 schedule.
    private val noon = LocalDateTime.of(2026, 5, 28, 12, 0).atZone(zone).toInstant()

    private fun app(pkg: String, label: String = pkg) = AppEntry(pkg, label, "$pkg.Main")
    private val wa = app("com.whatsapp", "WhatsApp")
    private val clockApp = app("com.clock", "Clock")
    private val dialer = app("com.dialer", "Phone")
    private val game = app("com.game", "Game")
    private val sms = app("com.sms", "Messages")
    private val all = listOf(wa, clockApp, dialer, game, sms)
    private val ess = SleepEssentials(alarm = setOf("com.clock"), phone = setOf("com.dialer"))

    private val baseSettings = DEFAULT_SETTINGS.copy(
        name = "Bo",
        allowedPackages = setOf("com.whatsapp", "com.clock", "com.dialer"),
        onboardingDone = true,
    )

    private lateinit var clock: MutableClock
    private lateinit var focus: FocusController
    private lateinit var repo: FakeSettings
    private lateinit var source: FakeAppSource
    private val steps = FakeSteps()
    private val media = FakeMedia()
    private var habitStore = FakeHabitStore()
    private val store = ViewModelStore()
    private var moodStore = FakeMoodStore()
    private var pendingStore = FakePending()
    private var moodWaterRearms = 0
    private val answered = mutableListOf<com.dumbbo.app.MoodWaterKind>()

    /** runTest that clears the ViewModel afterwards, so its endless ticker stops. */
    private fun vmTest(body: suspend TestScope.() -> Unit) = runTest {
        try {
            body()
        } finally {
            store.clear()
        }
    }

    private fun TestScope.newVm(
        settings: Settings = baseSettings,
        start: Instant = noon,
        launchers: Set<String> = emptySet(),
        installed: List<AppEntry> = all,
        habits: List<Habit> = emptyList(),
        camera: Set<String> = emptySet(),
        settle: Boolean = true,
        pending: Pending = Pending(),
    ): HomeViewModel {
        moodStore = FakeMoodStore()
        pendingStore = FakePending(pending)
        moodWaterRearms = 0
        answered.clear()
        val main = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(main)
        clock = MutableClock(start, zone)
        focus = FocusController(clock)
        repo = FakeSettings(settings)
        habitStore = FakeHabitStore(habits)
        source = FakeAppSource(installed, launchers.map { launcher(it) }, ess, defaultSms = "com.sms", camera = camera)
        val catalog = catalogStore(source, main)
        val factory = viewModelFactory { initializer { HomeViewModel(repo, catalog, focus, clock, steps, media, habitStore, elapsedRealtimeMs = { testScheduler.currentTime }, moodStore = moodStore, pendingStore = pendingStore, moodWater = ReminderRearmer { moodWaterRearms++ }, onAnswered = { answered += it }) } }
        val vm = ViewModelProvider.create(store, factory)[HomeViewModel::class]
        if (settle) runCurrent()
        return vm
    }

    /** Moves both the fake wall clock and virtual time forward. */
    private fun TestScope.advance(seconds: Long) {
        repeat(seconds.toInt()) {
            clock.instant = clock.instant.plusSeconds(1)
            advanceTimeBy(1_000)
            runCurrent()
        }
    }

    @After fun tearDown() = Dispatchers.resetMain()

    @Test fun initialFocusIsSimple() = vmTest {
        val vm = newVm()
        val s = vm.state.value
        assertEquals(FocusState.Simple, s.focus)
        assertEquals(Presence.AWAKE, s.presence)
        assertEquals("Bo", s.name)
        assertEquals(listOf(clockApp, dialer, wa), s.visibleApps)
    }

    @Test fun clockTicksEverySecond() = vmTest {
        val vm = newVm()
        val before = vm.state.value.now
        advance(1)
        assertEquals(before.plusSeconds(1), vm.state.value.now)
    }

    @Test fun requestNormal_thenAdvance10s_becomesNormal() = vmTest {
        val vm = newVm()
        vm.requestNormal()
        runCurrent()
        assertTrue(vm.state.value.focus is FocusState.Countdown)
        advance(9)
        assertTrue(vm.state.value.focus is FocusState.Countdown)
        advance(1)
        assertEquals(FocusState.Normal, vm.state.value.focus)
        assertEquals(FocusState.Normal, focus.state.value)
    }

    @Test fun cancelCountdown_returnsToSimple() = vmTest {
        val vm = newVm()
        vm.requestNormal()
        advance(3)
        vm.cancelCountdown()
        advance(10)
        assertEquals(FocusState.Simple, vm.state.value.focus)
    }

    @Test fun togglePresence_setsManualOverride_andFlipsVisibleApps() = vmTest {
        val vm = newVm()
        vm.togglePresence()
        runCurrent()
        val manual = repo.flow.value.manualPresence
        assertNotNull(manual)
        assertEquals(Presence.SLEEP, manual!!.presence)
        assertEquals(clock.instant(), manual.setAt.toInstant())
        assertEquals(Presence.SLEEP, vm.state.value.presence)
        assertEquals(listOf(clockApp, dialer), vm.state.value.visibleApps)

        vm.togglePresence()
        runCurrent()
        assertEquals(Presence.AWAKE, repo.flow.value.manualPresence!!.presence)
        assertEquals(listOf(clockApp, dialer, wa), vm.state.value.visibleApps)
    }

    @Test fun sleepPresence_showsOnlyEssentials() = vmTest {
        val night = LocalDateTime.of(2026, 5, 28, 23, 30).atZone(zone).toInstant()
        val vm = newVm(start = night)
        assertEquals(Presence.SLEEP, vm.state.value.presence)
        assertEquals(listOf(clockApp, dialer), vm.state.value.visibleApps)
    }

    @Test fun normal_ignoresSleep_visibleAppsAreAll() = vmTest {
        val night = LocalDateTime.of(2026, 5, 28, 23, 30).atZone(zone).toInstant()
        val vm = newVm(start = night)
        vm.requestNormal()
        advance(10)
        assertEquals(FocusState.Normal, vm.state.value.focus)
        assertEquals(all.sortedBy { it.label.lowercase() }, vm.state.value.visibleApps)
    }

    @Test fun onHomePressed_inNormal_withOriginal_returnsForward() = vmTest {
        val vm = newVm(
            settings = baseSettings.copy(originalLauncher = "com.launcher"),
            launchers = setOf("com.launcher"),
        )
        assertEquals(HomeAction.STAY, vm.onHomePressed())
        vm.requestNormal()
        advance(10)
        assertEquals(HomeAction.FORWARD_TO_ORIGINAL, vm.onHomePressed())
    }

    @Test fun onHomePressed_inNormal_originalUninstalled_stays() = vmTest {
        val vm = newVm(
            settings = baseSettings.copy(originalLauncher = "com.gone"),
            launchers = setOf("com.launcher"),
        )
        vm.requestNormal()
        advance(10)
        assertEquals(HomeAction.STAY, vm.onHomePressed())
    }

    @Test fun returnToSimple_viaController_clearsNormal() = vmTest {
        val vm = newVm()
        vm.requestNormal()
        advance(10)
        assertEquals(FocusState.Normal, vm.state.value.focus)
        focus.returnToSimple() // what the "Back to Simple" receiver calls
        runCurrent()
        assertEquals(FocusState.Simple, vm.state.value.focus)
        assertEquals(listOf(clockApp, dialer, wa), vm.state.value.visibleApps)
    }

    @Test fun beforeOnboarding_defaultAllowedAppsAreVisible() = vmTest {
        val vm = newVm(settings = DEFAULT_SETTINGS)
        // DefaultAllowed knows WhatsApp; essentials add clock and dialer; game and SMS stay hidden.
        assertEquals(listOf(clockApp, dialer, wa), vm.state.value.visibleApps)
    }

    @Test fun visibleApps_notRecomputedOnPlainTicks() = vmTest {
        val vm = newVm()
        advance(1)
        val before = vm.state.value.visibleApps
        advance(3)
        assertSame(before, vm.state.value.visibleApps)
    }

    @Test fun apps_loadedOffConstruction_onCatalogDispatcher() = vmTest {
        val vm = newVm(settle = false)
        assertEquals(0, source.launchableCalls)
        runCurrent()
        assertEquals(1, source.launchableCalls)
        assertEquals(listOf(clockApp, dialer, wa), vm.state.value.visibleApps)
    }

    @Test fun homePresses_andResumes_doNotRequeryPackageManager() = vmTest {
        val vm = newVm(settings = baseSettings.copy(originalLauncher = "com.launcher"), launchers = setOf("com.launcher"))
        vm.requestNormal()
        advance(10)
        repeat(5) { assertEquals(HomeAction.FORWARD_TO_ORIGINAL, vm.onHomePressed()) }
        repeat(3) { vm.refreshApps(); runCurrent() }
        assertEquals(1, source.launchersCalls)
        assertEquals(1, source.launchableCalls)
    }

    @Test fun originalLauncherSetToSettings_neverForwards() = vmTest {
        val vm = newVm(
            settings = baseSettings.copy(originalLauncher = "com.android.settings"),
            launchers = setOf("com.android.settings"),
        )
        vm.requestNormal()
        advance(10)
        assertEquals(HomeAction.STAY, vm.onHomePressed())
    }

    @Test fun dock_cameraFromSystemHandler_whenAllowed() = vmTest {
        val cam = app("com.vendor.cam", "Camera")
        val vm = newVm(
            settings = baseSettings.copy(allowedPackages = baseSettings.allowedPackages + cam.packageName),
            installed = all + cam,
            camera = setOf(cam.packageName),
        )
        assertEquals(
            listOf(DockItem("phone", dialer), DockItem("whatsapp", wa), DockItem("camera", cam)),
            vm.state.value.dock,
        )
    }

    @Test fun dock_whatsAppPresent_evenThoughItHandlesSmsto() = vmTest {
        val vm = newVm()
        assertTrue(vm.state.value.dock.any { it.app == wa })
    }

    @Test fun togglePresence_writeFailure_surfacedWithoutCrash() = vmTest {
        val vm = newVm()
        repo.failWrites = true
        vm.togglePresence()
        runCurrent()
        assertTrue(vm.state.value.saveFailed)
        repo.failWrites = false
        vm.togglePresence()
        runCurrent()
        assertFalse(vm.state.value.saveFailed)
    }

    @Test fun initialStepsIsNull_thenLoadsCount() = vmTest {
        steps.gate = CompletableDeferred()
        val vm = newVm()
        assertEquals(null, vm.state.value.steps)
        steps.gate!!.complete(Unit)
        runCurrent()
        assertEquals(StepsResult.Count(100), vm.state.value.steps)
    }

    @Test fun refreshSteps_updatesStateWithCount() = vmTest {
        val vm = newVm()
        steps.next = { StepsResult.Count(4200) }
        vm.refreshSteps()
        runCurrent()
        assertEquals(StepsResult.Count(4200), vm.state.value.steps)
    }

    @Test fun needsPermission_isExposedInState() = vmTest {
        steps.next = { StepsResult.NeedsPermission }
        val vm = newVm()
        assertEquals(StepsResult.NeedsPermission, vm.state.value.steps)
    }

    @Test fun failedResult_isExposedAndDoesNotRetryImmediately() = vmTest {
        steps.next = { StepsResult.Failed }
        val vm = newVm()
        assertEquals(StepsResult.Failed, vm.state.value.steps)
        assertEquals(1, steps.calls)
        advance(59)
        assertEquals(1, steps.calls)
        advance(1)
        assertEquals(2, steps.calls)
    }

    @Test fun permissionResult_triggersRefresh() = vmTest {
        steps.next = { StepsResult.NeedsPermission }
        val vm = newVm()
        steps.next = { StepsResult.Count(7) }
        vm.onStepsPermissionResult()
        runCurrent()
        assertEquals(StepsResult.Count(7), vm.state.value.steps)
    }

    @Test fun sourceThrows_becomesFailed_noCrash() = vmTest {
        steps.next = { error("boom") }
        val vm = newVm()
        assertEquals(StepsResult.Failed, vm.state.value.steps)
        steps.next = { StepsResult.Count(5) }
        vm.refreshSteps()
        runCurrent()
        assertEquals(StepsResult.Count(5), vm.state.value.steps)
    }

    @Test fun concurrentRefresh_collapsesToOneCall() = vmTest {
        steps.gate = CompletableDeferred()
        val vm = newVm()
        vm.refreshSteps()
        vm.refreshSteps()
        runCurrent()
        assertEquals(1, steps.calls)
        steps.gate!!.complete(Unit)
        runCurrent()
        assertEquals(1, steps.calls)
    }

    @Test fun timelineInState_matchesTimelineGeometry() = vmTest {
        val vm = newVm()
        assertEquals(TimelineGeometry.build(baseSettings.schedule, vm.state.value.now), vm.state.value.timeline)
        advance(3600)
        assertEquals(TimelineGeometry.build(baseSettings.schedule, vm.state.value.now), vm.state.value.timeline)
    }

    @Test fun stepGoalChange_isReflectedInState() = vmTest {
        val vm = newVm()
        assertEquals(10_000, vm.state.value.stepGoal)
        repo.flow.value = repo.flow.value.copy(stepGoal = 6_000)
        runCurrent()
        assertEquals(6_000, vm.state.value.stepGoal)
    }

    @Test fun midnightRollover_refetchesAndResetsCount() = vmTest {
        val late = LocalDateTime.of(2026, 5, 28, 23, 59, 0).atZone(zone).toInstant()
        steps.next = { now -> if (now.dayOfMonth == 28) StepsResult.Count(9000) else StepsResult.Count(120) }
        val vm = newVm(start = late)
        assertEquals(StepsResult.Count(9000), vm.state.value.steps)
        advance(60)
        assertEquals(StepsResult.Count(120), vm.state.value.steps)
    }

    @Test fun pause_cancelsInFlightRead() = vmTest {
        steps.gate = CompletableDeferred()
        val vm = newVm()
        assertEquals(1, steps.calls)
        vm.setScreenActive(false)
        runCurrent()
        assertEquals(1, steps.cancelled)
        steps.gate!!.complete(Unit)
        runCurrent()
        assertEquals(null, vm.state.value.steps)
        advance(120)
        assertEquals(1, steps.calls)
    }

    @Test fun resumeAfterMidnight_supersedesInFlightOldDayRead() = vmTest {
        val late = LocalDateTime.of(2026, 5, 28, 23, 59, 59).atZone(zone).toInstant()
        steps.next = { now -> if (now.dayOfMonth == 28) StepsResult.Count(9000) else StepsResult.Count(120) }
        steps.gate = CompletableDeferred()
        val vm = newVm(start = late)
        assertEquals(1, steps.calls)
        advance(2) // now 00:00:01 on the 29th, old read still hanging
        steps.gate = null
        vm.setScreenActive(false)
        vm.setScreenActive(true)
        vm.refreshSteps()
        runCurrent()
        assertEquals(StepsResult.Count(120), vm.state.value.steps)
    }

    @Test fun hungRead_timesOutToFailed_andLaterRefreshWorks() = vmTest {
        steps.gate = CompletableDeferred()
        val vm = newVm()
        advance(10)
        assertEquals(StepsResult.Failed, vm.state.value.steps)
        steps.gate = null
        steps.next = { StepsResult.Count(3) }
        vm.refreshSteps()
        runCurrent()
        assertEquals(StepsResult.Count(3), vm.state.value.steps)
    }

    @Test fun staleResultNeverOverwritesNewer() = vmTest {
        val late = LocalDateTime.of(2026, 5, 28, 23, 59, 59).atZone(zone).toInstant()
        steps.next = { now -> if (now.dayOfMonth == 28) StepsResult.Count(9000) else StepsResult.Count(120) }
        val hold = CompletableDeferred<Unit>()
        steps.stubbornGate = hold
        val vm = newVm(start = late)
        advance(2)
        vm.refreshSteps() // supersedes the old-day read
        runCurrent()
        assertEquals(StepsResult.Count(120), vm.state.value.steps)
        hold.complete(Unit)
        runCurrent()
        assertEquals(StepsResult.Count(120), vm.state.value.steps)
    }

    // ---- Walkman ----

    private fun TestScope.mediaVm(): HomeViewModel = newVm().also { runCurrent() }

    private fun TestScope.seconds(n: Int) { repeat(n) { advanceTimeBy(1_000); runCurrent() } }

    @Test fun tickerRunsOnlyWhilePlayingAndOnScreenAndResumed() = vmTest {
        val vm = mediaVm()
        fun TestScope.ticks(): Int {
            var changes = 0
            var last = vm.state.value.reelAngle
            repeat(5) {
                advanceTimeBy(1_000); runCurrent()
                val a = vm.state.value.reelAngle
                if (a != last) changes++
                last = a
            }
            return changes
        }
        media.flow.value = WalkmanState.Active(playing())
        vm.setMediaOnScreen(true)
        vm.setScreenActive(true)
        runCurrent()
        assertEquals(5, ticks()) // all four conditions hold
        vm.setMediaOnScreen(false)
        runCurrent()
        assertEquals(0, ticks()) // not on screen
        vm.setMediaOnScreen(true)
        vm.setScreenActive(false)
        runCurrent()
        assertEquals(0, ticks()) // not resumed
        vm.setScreenActive(true)
        media.flow.value = WalkmanState.Active(playing(isPlaying = false))
        runCurrent()
        assertEquals(0, ticks()) // paused
        media.flow.value = WalkmanState.Idle
        runCurrent()
        assertEquals(0, ticks()) // idle
        media.flow.value = WalkmanState.Active(playing())
        runCurrent()
        assertEquals(5, ticks()) // and back
    }

    @Test fun reelAngleAdvancesWhilePlaying() = vmTest {
        val vm = mediaVm()
        media.flow.value = WalkmanState.Active(playing())
        vm.setMediaOnScreen(true)
        runCurrent()
        seconds(1)
        assertEquals(40f, vm.state.value.reelAngle, 0.01f)
        seconds(2)
        assertEquals(120f, vm.state.value.reelAngle, 0.01f)
    }

    @Test fun pausedStopsReel() = vmTest {
        val vm = mediaVm()
        media.flow.value = WalkmanState.Active(playing())
        vm.setMediaOnScreen(true)
        runCurrent()
        seconds(1)
        val angle = vm.state.value.reelAngle
        media.flow.value = WalkmanState.Active(playing(isPlaying = false))
        runCurrent()
        seconds(5)
        assertEquals(angle, vm.state.value.reelAngle, 0.01f)
    }

    @Test fun progressAndTextFollowTicks() = vmTest {
        val vm = mediaVm()
        media.flow.value = WalkmanState.Active(playing(positionMs = 10_000, durationMs = 100_000))
        vm.setMediaOnScreen(true)
        runCurrent()
        seconds(5)
        val s = vm.state.value
        assertEquals(0.15f, s.progress!!, 0.001f)
        assertEquals("0:15", s.positionText)
        assertEquals("1:40", s.durationText)
    }

    @Test fun onSeekBy_clampedViaProgressMath() = vmTest {
        val vm = mediaVm()
        media.flow.value = WalkmanState.Active(playing(positionMs = 10_000, durationMs = 100_000))
        runCurrent()
        vm.onSeekBy(-30_000)
        vm.onSeekBy(500_000)
        assertEquals(listOf(0L, 100_000L), media.seeks)
    }

    @Test fun onSeekBy_ignoredWhenCannotSeek() = vmTest {
        val vm = mediaVm()
        media.flow.value = WalkmanState.Active(playing(canSeek = false))
        runCurrent()
        vm.onSeekBy(10_000)
        assertTrue(media.seeks.isEmpty())
        media.flow.value = WalkmanState.Idle
        runCurrent()
        vm.onSeekBy(10_000)
        assertTrue(media.seeks.isEmpty())
    }

    @Test fun playPauseNextPrevious_routeToSource() = vmTest {
        val vm = mediaVm()
        media.flow.value = WalkmanState.Active(playing(isPlaying = true))
        runCurrent()
        vm.onPlayPause()
        assertEquals(1, media.pauses)
        media.flow.value = WalkmanState.Active(playing(isPlaying = false))
        runCurrent()
        vm.onPlayPause()
        assertEquals(1, media.plays)
        vm.onNext(); vm.onPrevious()
        assertEquals(1, media.nexts)
        assertEquals(1, media.previouses)
    }

    @Test fun commandThrows_doesNotCrash() = vmTest {
        val vm = mediaVm()
        media.flow.value = WalkmanState.Active(playing())
        runCurrent()
        media.throwOnCommand = true
        vm.onPlayPause(); vm.onNext(); vm.onPrevious(); vm.onSeekBy(1000)
        vm.refreshMedia(); vm.releaseMedia()
        assertEquals(1, media.pauses)
        assertEquals(1, media.seeks.size)
    }

    @Test fun noAccess_stateExposed() = vmTest {
        val vm = mediaVm()
        media.flow.value = WalkmanState.NoAccess
        runCurrent()
        assertEquals(WalkmanState.NoAccess, vm.state.value.walkman)
        assertEquals(null, vm.state.value.progress)
    }

    @Test fun refreshAccess_andRelease_forwardedToSource() = vmTest {
        val vm = mediaVm()
        vm.refreshMedia()
        assertEquals(1, media.refreshes)
        vm.releaseMedia()
        assertEquals(1, media.releases)
    }

    // ---- habits ----
    private val today28 = LocalDateTime.of(2026, 5, 28, 12, 0).toLocalDate().toEpochDay()
    private fun habit(id: String, name: String = id, days: Set<Long> = emptySet(), mask: Int = 127) = Habit(id, name, days, mask)

    @Test fun habits_rowsDerivedFromStore() = vmTest {
        val vm = newVm(habits = listOf(habit("a", "Read", setOf(today28, today28 - 1))))
        val row = vm.state.value.habits.single()
        assertEquals("a", row.id); assertEquals("Read", row.name); assertEquals(2, row.streak)
        assertEquals(DotState.DONE, row.dots.last())
    }

    @Test fun habits_toggleToday_updatesDotsAndStreak() = vmTest {
        val vm = newVm(habits = listOf(habit("a")))
        vm.onToggleHabitToday("a"); runCurrent()
        assertEquals(1, vm.state.value.habits[0].streak)
        assertEquals(DotState.DONE, vm.state.value.habits[0].dots.last())
        vm.onToggleHabitToday("a"); runCurrent()
        assertEquals(0, vm.state.value.habits[0].streak)
    }

    @Test fun habits_toggleDay_pastTodayAndFuture() = vmTest {
        val vm = newVm(habits = listOf(habit("a"), habit("b")))
        vm.onToggleHabitDay("a", today28 - 3); runCurrent()
        assertEquals(setOf(today28 - 3), habitStore.flow.value[0].doneDays)
        vm.onToggleHabitDay("a", today28); runCurrent()
        assertEquals(setOf(today28 - 3, today28), habitStore.flow.value[0].doneDays)
        vm.onToggleHabitDay("a", today28 + 1); runCurrent() // future: ignored
        assertEquals(setOf(today28 - 3, today28), habitStore.flow.value[0].doneDays)
        vm.onToggleHabitDay("a", today28 - 3); runCurrent() // twice = original
        assertEquals(setOf(today28), habitStore.flow.value[0].doneDays)
        assertTrue(habitStore.flow.value[1].doneDays.isEmpty())
        vm.onToggleHabitDay("nope", today28); runCurrent()
        assertEquals(2, habitStore.flow.value.size)
    }

    @Test fun habits_toggleDay_afterMidnight_newTodayAllowed() = vmTest {
        val late = LocalDateTime.of(2026, 5, 28, 23, 59, 30).atZone(zone).toInstant()
        val vm = newVm(start = late, habits = listOf(habit("a")))
        vm.onToggleHabitDay("a", today28 + 1); runCurrent()
        assertTrue(habitStore.flow.value[0].doneDays.isEmpty())
        advance(60)
        vm.onToggleHabitDay("a", today28 + 1); runCurrent()
        assertEquals(setOf(today28 + 1), habitStore.flow.value[0].doneDays)
    }

    @Test fun habits_addWithWeekdays_singleWrite_invalidFallsBackToAll() = vmTest {
        val vm = newVm()
        val res = mutableListOf<AddOutcome>()
        vm.onAddHabit("Gym", 0b0010101) { res += it }; runCurrent()
        vm.onAddHabit("Bad", 0) { res += it }; runCurrent()
        vm.onAddHabit("Big", 999) { res += it }; runCurrent()
        assertTrue(res.all { it is AddOutcome.Added })
        assertEquals(listOf(0b0010101, 127, 127), habitStore.flow.value.map { it.weekdays })
        habitStore.fail = true
        var r: AddOutcome? = null
        vm.onAddHabit("X", 3) { r = it }; runCurrent()
        assertEquals(AddOutcome.SaveFailed, r)
        assertEquals(3, habitStore.flow.value.size)
    }

    @Test fun habits_addEmptyRejected() = vmTest {
        val vm = newVm()
        var r: AddOutcome? = null
        vm.onAddHabit("  \u0000 ") { r = it }
        assertEquals(AddOutcome.EmptyName, r)
        runCurrent()
        assertTrue(vm.state.value.habits.isEmpty())
    }

    @Test fun habits_addSanitizesAndAssignsId() = vmTest {
        val vm = newVm()
        val res = mutableListOf<AddOutcome>()
        vm.onAddHabit("  Run  ") { res += it }; runCurrent()
        vm.onAddHabit("Run") { res += it }; runCurrent()
        assertTrue(res.all { it is AddOutcome.Added })
        val h = vm.state.value.habits
        assertEquals(listOf("Run", "Run"), h.map { it.name })
        assertTrue(h[0].id != h[1].id)
        assertEquals(127, habitStore.flow.value[0].weekdays)
    }

    @Test fun habits_thirteenthRefused() = vmTest {
        val vm = newVm(habits = (1..12).map { habit("h$it") })
        var r: AddOutcome? = null
        vm.onAddHabit("More") { r = it }; runCurrent()
        assertEquals(AddOutcome.TooMany, r)
        assertEquals(12, vm.state.value.habits.size)
    }

    @Test fun habits_rename() = vmTest {
        val vm = newVm(habits = listOf(habit("a", "Old")))
        var r: RenameOutcome? = null
        vm.onRenameHabit("a", " New ") { r = it }; runCurrent()
        assertEquals(RenameOutcome.Renamed, r)
        assertEquals("New", vm.state.value.habits[0].name)
        vm.onRenameHabit("a", "   ") { r = it }; runCurrent()
        assertEquals(RenameOutcome.EmptyName, r)
        assertEquals("New", vm.state.value.habits[0].name)
    }

    @Test fun habits_delete() = vmTest {
        val vm = newVm(habits = listOf(habit("a"), habit("b")))
        vm.onDeleteHabit("a"); runCurrent()
        assertEquals(listOf("b"), vm.state.value.habits.map { it.id })
    }

    @Test fun habits_moveClamped() = vmTest {
        val vm = newVm(habits = listOf(habit("a"), habit("b"), habit("c")))
        vm.onMoveHabit("c", -1); runCurrent()
        assertEquals(listOf("a", "c", "b"), vm.state.value.habits.map { it.id })
        vm.onMoveHabit("c", -5); runCurrent()
        assertEquals(listOf("c", "a", "b"), vm.state.value.habits.map { it.id })
        vm.onMoveHabit("b", 3); runCurrent()
        assertEquals(listOf("c", "a", "b"), vm.state.value.habits.map { it.id })
        vm.onMoveHabit("c", 9); runCurrent()
        assertEquals(listOf("a", "b", "c"), vm.state.value.habits.map { it.id })
    }

    @Test fun habits_setWeekdaysRejectsInvalid() = vmTest {
        val vm = newVm(habits = listOf(habit("a")))
        vm.onSetHabitWeekdays("a", 0); runCurrent()
        vm.onSetHabitWeekdays("a", 128); runCurrent()
        vm.onSetHabitWeekdays("a", -1); runCurrent()
        assertEquals(127, habitStore.flow.value[0].weekdays)
        vm.onSetHabitWeekdays("a", 1); runCurrent()
        assertEquals(1, habitStore.flow.value[0].weekdays)
    }

    @Test fun reminder_setInsideWaking_saved_andDotAppears() = vmTest {
        val vm = newVm(habits = listOf(habit("a")))
        var r: ReminderOutcome? = null
        vm.onSetHabitReminder("a", 12 * 60) { r = it }; runCurrent()
        assertEquals(ReminderOutcome.Saved, r)
        assertEquals(720, habitStore.flow.value[0].reminderMinute)
        assertEquals(listOf(0.5f), vm.state.value.reminderDots)
    }

    @Test fun reminder_outsideWaking_rejectedNothingWritten() = vmTest {
        val vm = newVm(habits = listOf(habit("a")))
        val results = mutableListOf<ReminderOutcome>()
        vm.onSetHabitReminder("a", 23 * 60 + 30) { results += it }; runCurrent() // bedtime 23:00
        vm.onSetHabitReminder("a", 3 * 60) { results += it }; runCurrent()
        vm.onSetHabitReminder("a", 1440) { results += it }; runCurrent()
        vm.onSetHabitReminder("a", -1) { results += it }; runCurrent()
        assertEquals(List(4) { ReminderOutcome.OutsideWaking }, results)
        assertNull(habitStore.flow.value[0].reminderMinute)
        assertTrue(vm.state.value.reminderDots.isEmpty())
    }

    @Test fun reminder_nullClears_unknownIdNotFound() = vmTest {
        val vm = newVm(habits = listOf(habit("a").copy(reminderMinute = 600)))
        assertEquals(1, vm.state.value.reminderDots.size)
        var r: ReminderOutcome? = null
        vm.onSetHabitReminder("nope", 600) { r = it }; runCurrent()
        assertEquals(ReminderOutcome.NotFound, r)
        vm.onSetHabitReminder("a", null) { r = it }; runCurrent()
        assertEquals(ReminderOutcome.Saved, r)
        assertNull(habitStore.flow.value[0].reminderMinute)
        assertTrue(vm.state.value.reminderDots.isEmpty())
    }

    @Test fun reminder_storeFailure_saveFailed() = vmTest {
        val vm = newVm(habits = listOf(habit("a")))
        habitStore.fail = true
        var r: ReminderOutcome? = null
        vm.onSetHabitReminder("a", 600) { r = it }; runCurrent()
        assertEquals(ReminderOutcome.SaveFailed, r)
        assertTrue(vm.state.value.saveFailed)
        assertNull(habitStore.flow.value[0].reminderMinute)
    }

    @Test fun reminder_dotsOnlyForTodaysWeekday_andRecomputeAtMidnight() = vmTest {
        // 2026-05-28 is a Thursday (bit 3); the habit is Friday-only (bit 4).
        val late = LocalDateTime.of(2026, 5, 28, 23, 59, 0).atZone(zone).toInstant()
        val vm = newVm(start = late, habits = listOf(habit("a", mask = 1 shl 4).copy(reminderMinute = 720)))
        assertTrue(vm.state.value.reminderDots.isEmpty())
        advance(60)
        assertEquals(listOf(0.5f), vm.state.value.reminderDots)
    }

    @Test fun habits_midnightRolloverShiftsDots() = vmTest {
        val late = LocalDateTime.of(2026, 5, 28, 23, 59, 0).atZone(zone).toInstant()
        val vm = newVm(start = late, habits = listOf(habit("a", days = setOf(today28))))
        assertEquals(DotState.DONE, vm.state.value.habits[0].dots.last())
        advance(60)
        val dots = vm.state.value.habits[0].dots
        assertEquals(DotState.MISSED, dots.last())
        assertEquals(DotState.DONE, dots[5])
        vm.onToggleHabitToday("a"); runCurrent()
        assertTrue((today28 + 1) in habitStore.flow.value[0].doneDays)
    }

    @Test fun habits_storeFailureKeepsState() = vmTest {
        val vm = newVm(habits = listOf(habit("a", "Keep")))
        habitStore.fail = true
        vm.onToggleHabitToday("a"); vm.onDeleteHabit("a"); vm.onAddHabit("X")
        vm.onRenameHabit("a", "Y"); vm.onMoveHabit("a", 1); vm.onSetHabitWeekdays("a", 3)
        runCurrent()
        val h = vm.state.value.habits
        assertEquals(listOf("Keep"), h.map { it.name })
        assertEquals(0, h[0].streak)
    }

    @Test fun habits_gridMonthClamped() = vmTest {
        val vm = newVm(habits = listOf(habit("a")))
        assertEquals(31, vm.habitGrid("a", 2026, 5).size)
        assertEquals(31, vm.habitGrid("a", 2026, 0).size)   // clamped to January
        assertEquals(31, vm.habitGrid("a", 2026, 13).size)  // clamped to December
        assertEquals(31, vm.habitGrid("a", 2026, -1).size)
        assertTrue(vm.habitGrid("zzz", 2026, 5).isEmpty())
    }

    @Test fun habits_unknownIdNoOp() = vmTest {
        val vm = newVm(habits = listOf(habit("a")))
        vm.onToggleHabitToday("nope"); vm.onDeleteHabit("nope"); vm.onMoveHabit("nope", 1)
        vm.onSetHabitWeekdays("nope", 3)
        var r: RenameOutcome? = null
        vm.onRenameHabit("nope", "x") { r = it }
        runCurrent()
        assertEquals(RenameOutcome.NotFound, r)
        assertEquals(habit("a"), habitStore.flow.value.single())
        assertEquals(null, vm.habitById("nope"))
        assertEquals("a", vm.habitById("a")?.id)
    }

    @Test fun habits_twoAddsAt11_exactlyOneAdded() = vmTest {
        val vm = newVm(habits = (1..11).map { habit("h$it") })
        val res = mutableListOf<AddOutcome>()
        vm.onAddHabit("A") { res += it }
        vm.onAddHabit("B") { res += it }
        runCurrent()
        assertEquals(12, habitStore.flow.value.size)
        assertEquals(1, res.count { it is AddOutcome.Added })
        assertEquals(1, res.count { it == AddOutcome.TooMany })
    }

    @Test fun habits_outcomesOnStoreFailure() = vmTest {
        val vm = newVm(habits = listOf(habit("a")))
        habitStore.fail = true
        var a: AddOutcome? = null
        var r: RenameOutcome? = null
        vm.onAddHabit("X") { a = it }
        vm.onRenameHabit("a", "Y") { r = it }
        runCurrent()
        assertEquals(AddOutcome.SaveFailed, a)
        assertEquals(RenameOutcome.SaveFailed, r)
        assertTrue(vm.state.value.saveFailed)
    }

    @Test fun habits_storeThrows_noCrashSaveFailedSet() = vmTest {
        val vm = newVm(habits = listOf(habit("a")))
        habitStore.throwOnWrite = true
        var a: AddOutcome? = null
        vm.onToggleHabitToday("a")
        vm.onAddHabit("X") { a = it }
        runCurrent()
        assertEquals(AddOutcome.SaveFailed, a)
        assertTrue(vm.state.value.saveFailed)
        assertEquals(0, vm.state.value.habits[0].streak)
    }

    @Test fun habits_renameRightAfterAdd_beforeFlowReemits() = vmTest {
        val vm = newVm()
        var id: String? = null
        var r: RenameOutcome? = null
        vm.onAddHabit("One") { o -> id = (o as AddOutcome.Added).id; vm.onRenameHabit(id!!, "Two") { r = it } }
        runCurrent()
        assertEquals(RenameOutcome.Renamed, r)
        assertEquals("Two", vm.state.value.habits.single().name)
    }

    @Test fun habits_loadedFlag() = vmTest {
        val vm = newVm(settle = false)
        assertFalse(vm.state.value.habitsLoaded)
        runCurrent()
        assertTrue(vm.state.value.habitsLoaded)
    }

    // ---- M6: mood and water ----


    private fun TestScope.low(vm: HomeViewModel, days: Int) {
        // One "low" check-in on each of the last [days] days, at noon.
        moodStore.flow.value = (0 until days).map { CheckIn(noon.minusSeconds(86_400L * it).toEpochMilli(), listOf("low")) }
    }

    @Test fun submitMood_emptyRejected() = vmTest {
        val vm = newVm(pending = Pending(moodPending = true))
        var result: Boolean? = null
        vm.onSubmitMood(emptyList()) { result = it }
        runCurrent()
        assertEquals(false, result)
        assertTrue(moodStore.flow.value.isEmpty())
        assertTrue(vm.state.value.moodPrompt)
        assertFalse(vm.state.value.saveFailed)
    }

    @Test fun submitMood_storesAndClearsPrompt() = vmTest {
        val vm = newVm(pending = Pending(moodPending = true))
        assertTrue(vm.state.value.moodPrompt)
        var result: Boolean? = null
        vm.onSubmitMood(listOf("happy", "calm")) { result = it }
        runCurrent()
        assertEquals(true, result)
        assertEquals(listOf(CheckIn(noon.toEpochMilli(), listOf("happy", "calm"))), moodStore.flow.value)
        assertFalse(vm.state.value.moodPrompt)
        assertEquals(noon.toEpochMilli(), pendingStore.flow.value.lastMoodMillis)
        assertEquals(1, moodWaterRearms)
    }

    @Test fun submitMood_storeFailureFlagsAndKeepsPrompt() = vmTest {
        val vm = newVm(pending = Pending(moodPending = true))
        moodStore.fail = true
        var result: Boolean? = null
        vm.onSubmitMood(listOf("happy")) { result = it }
        runCurrent()
        assertEquals(false, result)
        assertTrue(vm.state.value.saveFailed)
        assertTrue(vm.state.value.moodPrompt)
        moodStore.fail = false
        moodStore.throwOnWrite = true
        vm.onSubmitMood(listOf("happy")) { result = it }
        runCurrent()
        assertEquals(false, result)
    }

    @Test fun waterDone_clearsPopupAndRearms() = vmTest {
        val vm = newVm(pending = Pending(waterPending = true, waterSnoozeAtMillis = 5L))
        assertTrue(vm.state.value.waterPopup)
        vm.onWaterDone()
        runCurrent()
        assertFalse(vm.state.value.waterPopup)
        assertEquals(noon.toEpochMilli(), pendingStore.flow.value.lastWaterMillis)
        assertNull(pendingStore.flow.value.waterSnoozeAtMillis)
        assertEquals(1, moodWaterRearms)
    }

    @Test fun answeringInApp_cancelsMatchingNotification() = vmTest {
        val vm = newVm(pending = Pending(moodPending = true, waterPending = true))
        vm.onSubmitMood(listOf("happy"))
        runCurrent()
        assertEquals(listOf(com.dumbbo.app.MoodWaterKind.MOOD), answered)
        vm.onWaterDone()
        runCurrent()
        vm.onWaterLater()
        runCurrent()
        assertEquals(listOf(com.dumbbo.app.MoodWaterKind.MOOD, com.dumbbo.app.MoodWaterKind.WATER, com.dumbbo.app.MoodWaterKind.WATER), answered)
        // A failed or empty submit leaves the notification alone.
        answered.clear()
        vm.onSubmitMood(emptyList())
        runCurrent()
        assertTrue(answered.isEmpty())
    }

    @Test fun waterLater_snoozesTenMinutes() = vmTest {
        val vm = newVm(pending = Pending(waterPending = true))
        vm.onWaterLater()
        runCurrent()
        assertFalse(vm.state.value.waterPopup)
        assertEquals(noon.plusSeconds(600).toEpochMilli(), pendingStore.flow.value.waterSnoozeAtMillis)
        assertEquals(1, moodWaterRearms)
    }

    @Test fun waterLater_pastBedtimeHasNoSnooze() = vmTest {
        val start = LocalDateTime.of(2026, 5, 28, 22, 55).atZone(zone).toInstant()
        val vm = newVm(start = start, pending = Pending(waterPending = true))
        vm.onWaterLater()
        runCurrent()
        assertNull(pendingStore.flow.value.waterSnoozeAtMillis)
        assertFalse(pendingStore.flow.value.waterPending)
    }

    @Test fun popupAndPromptNotShownDuringSleep() = vmTest {
        val night = LocalDateTime.of(2026, 5, 28, 2, 0).atZone(zone).toInstant()
        val vm = newVm(start = night, pending = Pending(moodPending = true, waterPending = true))
        assertEquals(Presence.SLEEP, vm.state.value.presence)
        assertFalse(vm.state.value.waterPopup)
        assertFalse(vm.state.value.moodPrompt)
    }

    @Test fun suggestion_afterThreeLowDays_dismissHides() = vmTest {
        val vm = newVm()
        low(vm, 2)
        runCurrent()
        assertNull(vm.state.value.suggestion)
        low(vm, 3)
        runCurrent()
        assertEquals("Been heavy lately? Maybe talk to someone you trust.", vm.state.value.suggestion)
        vm.onDismissSuggestion()
        runCurrent()
        assertNull(vm.state.value.suggestion)
        assertEquals(noon.atZone(zone).toLocalDate().toEpochDay(), pendingStore.flow.value.suggestionDismissedDay)
    }

    @Test fun suggestion_dismissedYesterdayShowsAgain() = vmTest {
        val today = noon.atZone(zone).toLocalDate().toEpochDay()
        val vm = newVm(pending = Pending(suggestionDismissedDay = today - 1))
        low(vm, 3)
        runCurrent()
        assertNotNull(vm.state.value.suggestion)
    }

    @Test fun dismissSuggestion_writeFailureStillHidesAndDoesNotCrash() = vmTest {
        val vm = newVm()
        low(vm, 3)
        runCurrent()
        pendingStore.fail = true
        vm.onDismissSuggestion()
        runCurrent()
        assertNull(vm.state.value.suggestion)
        assertTrue(vm.state.value.saveFailed)
    }
}
