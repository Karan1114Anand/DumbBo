package com.dumbbo

import android.content.ActivityNotFoundException
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.os.SystemClock
import android.provider.Settings as AndroidSettings
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.pager.rememberPagerState
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.PermissionController
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.dumbbo.app.dumbBoApp
import com.dumbbo.data.Settings
import com.dumbbo.domain.FocusState
import com.dumbbo.domain.ForwardGuard
import com.dumbbo.domain.HomeAction
import com.dumbbo.domain.StepsResult
import com.dumbbo.ui.apps.AllAppsScreen
import com.dumbbo.ui.habits.HabitEditorActions
import com.dumbbo.ui.habits.HabitEditorRoute
import com.dumbbo.ui.habits.HabitEditorRoutes
import com.dumbbo.ui.habits.HabitEditorScreen
import com.dumbbo.ui.home.HOME_PAGES
import com.dumbbo.ui.home.HomeScreen
import com.dumbbo.ui.home.HomeUiState
import com.dumbbo.ui.home.HomeViewModel
import com.dumbbo.ui.launchApp
import com.dumbbo.ui.onboarding.HealthRequest
import com.dumbbo.ui.onboarding.HealthRequestPlan
import com.dumbbo.ui.onboarding.OnboardingScreen
import com.dumbbo.ui.onboarding.OnboardingViewModel
import com.dumbbo.ui.onboarding.currentGranted
import com.dumbbo.ui.originalLauncherIntent
import com.dumbbo.ui.settings.SettingsScreen
import com.dumbbo.ui.mood.MoodCheckInScreen
import com.dumbbo.ui.mood.MoodHistoryScreen
import com.dumbbo.ui.mood.MoodRoute
import com.dumbbo.ui.mood.PikachuPopup
import com.dumbbo.ui.mood.back
import com.dumbbo.ui.settings.SettingsViewModel
import com.dumbbo.ui.theme.AppTheme
import com.dumbbo.ui.theme.DumbBoTheme
import com.dumbbo.ui.theme.LocalPalette
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * The HOME activity. In Simple it shows the DumbBo home; in Normal it forwards Home presses to the
 * owner's original launcher and renders nothing of its own (unless no original launcher is usable,
 * in which case it stays, so Home never loops or goes blank).
 */
class MainActivity : ComponentActivity() {
    private val viewModel: HomeViewModel by viewModels {
        viewModelFactory {
            initializer { dumbBoApp.let { HomeViewModel(it.settings, it.apps, it.focus, it.clock, it.stepsSource, it.mediaSource, it.habitStore, reminders = it.reminderRearmer, moodStore = it.moodStore, pendingStore = it.pendingStore, moodWater = it.moodWaterRearmer, onAnswered = it::cancelMoodWaterNotification) } }
        }
    }

    private val onboardingViewModel: OnboardingViewModel by viewModels {
        viewModelFactory { initializer { dumbBoApp.let { OnboardingViewModel(it.settings, it.apps, it.stepsSource) } } }
    }

    /**
     * Whether onboarding is finished; null until DataStore has emitted its first real value, so neither
     * onboarding nor the home flashes from the DEFAULT_SETTINGS placeholder.
     */
    private val onboardingDone: StateFlow<Boolean?> by lazy {
        dumbBoApp.settings.settings.map<Settings, Boolean?> { it.onboardingDone }
            .stateIn(lifecycleScope, SharingStarted.Eagerly, null)
    }

    /** True after this activity handed Home to the original launcher; cleared when Simple resumes. */
    private var forwarded by mutableStateOf(false)

    /** elapsedRealtime of the last forward to the original launcher, for the bounce debounce. */
    private var lastForwardAt: Long? = null

    /** Incremented on each Home press, to reset navigation to page 1. */
    private var homePresses by mutableIntStateOf(0)

    /** Incremented when the mood notification is tapped; the root opens the check-in for each new value. */
    private var moodRequests by mutableIntStateOf(0)

    /** Incremented on each resume, to re-check whether Spotify is installed. */
    private var resumes by mutableIntStateOf(0)

    /** Registered unconditionally in onCreate (before STARTED), as the result API requires. */
    private val stepsPermissionLauncher = registerForActivityResult(
        PermissionController.createRequestPermissionResultContract(),
    ) { granted ->
        healthDenials = HealthRequestPlan.afterResult(
            healthDenials,
            granted = dumbBoApp.stepsSource.permission() in granted,
        )
        viewModel.onStepsPermissionResult()
        // Only while onboarding is showing: never create the onboarding VM after it is done.
        if (onboardingDone.value == false) onboardingViewModel.refreshHealth()
    }

    /** Results that came back without the permission, since the last grant. */
    private var healthDenials = 0

    /** Asks for the step permission; a no-op unless Health Connect said it needs one. */
    fun requestStepsPermission() {
        if (viewModel.state.value.steps != StepsResult.NeedsPermission) return
        launchHealthRequest()
    }

    /** Onboarding's Health Connect button; uses the same launcher, and never throws. */
    fun requestHealthConnectFromOnboarding() = launchHealthRequest()

    /** The dialog, or once Health Connect refuses to show it, its own settings. Never throws. */
    private fun launchHealthRequest() {
        when (HealthRequestPlan.next(healthDenials)) {
            HealthRequest.LAUNCH ->
                runCatching { stepsPermissionLauncher.launch(setOf(dumbBoApp.stepsSource.permission())) }
            HealthRequest.OPEN_SETTINGS -> try {
                startActivity(Intent(HealthConnectClient.ACTION_HEALTH_CONNECT_SETTINGS))
            } catch (e: ActivityNotFoundException) {
            } catch (e: SecurityException) {
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Not on recreation: the saved route already says what was open.
        if (savedInstanceState == null && intent?.getBooleanExtra(EXTRA_OPEN_MOOD, false) == true) {
            intent.removeExtra(EXTRA_OPEN_MOOD)
            moodRequests++
        }
        lifecycleScope.launch {
            dumbBoApp.focus.state.collect { focus ->
                if (focus !is FocusState.Normal) forwarded = false
                // The countdown just finished while DumbBo is on screen: leave for the normal phone.
                else if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) routeHome()
            }
        }
        setContent {
            val state by viewModel.state.collectAsState()
            val done by onboardingDone.collectAsState()
            DumbBoTheme(state.theme) {
                SystemBars(state.theme)
                val bg = LocalPalette.current.background
                Box(Modifier.fillMaxSize().background(bg)) {
                    when (done) {
                        null -> Unit // settings still loading: draw nothing
                        false -> Box(Modifier.fillMaxSize().safeDrawingPadding()) {
                            val onboarding by onboardingViewModel.state.collectAsState()
                            val ctx = androidx.compose.ui.platform.LocalContext.current
                            LaunchedEffect(Unit) {
                                onboardingViewModel.setGranted(currentGranted(ctx))
                                onboardingViewModel.refreshHealth()
                            }
                            OnboardingScreen(onboarding, onboardingViewModel, ::requestHealthConnectFromOnboarding)
                        }
                        true -> if (!(forwarded && state.focus is FocusState.Normal)) {
                            DumbBoRoot(state, homePresses)
                        }
                    }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        resumes++
        viewModel.setScreenActive(true)
        viewModel.refreshSteps()
        dumbBoApp.reminderRearmer.rearm()
        // Route first: forwarding to the original launcher must not wait for anything else.
        if (routeHome() == HomeAction.FORWARD_TO_ORIGINAL) return
        // Background and cheap unless packages or default apps changed (AppCatalogStore).
        viewModel.refreshApps()
        // Re-registers the session listeners released in onStop; cheap and idempotent.
        viewModel.refreshMedia()
        // Only touch the onboarding VM when onboarding is actually needed.
        if (onboardingDone.value == false) {
            onboardingViewModel.setGranted(currentGranted(this))
            onboardingViewModel.refreshHealth()
        }
    }

    override fun onPause() {
        viewModel.setScreenActive(false)
        super.onPause()
    }

    override fun onStop() {
        // Home is no longer visible: let go of the media session listeners.
        viewModel.releaseMedia()
        super.onStop()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.getBooleanExtra(EXTRA_OPEN_MOOD, false)) {
            intent.removeExtra(EXTRA_OPEN_MOOD)
            moodRequests++
            return
        }
        if (!intent.hasCategory(Intent.CATEGORY_HOME)) return
        homePresses++ // Back to page 1 / out of All Apps (invisible if we forward).
        // When not yet resumed, onResume follows and routes; routing here too would launch twice.
        if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) routeHome()
    }

    /** Asks the router where Home goes and acts on it. Returns what actually happened. */
    private fun routeHome(): HomeAction {
        // Until onboarding is finished (or known to be), Home never forwards and Normal is unreachable.
        if (onboardingDone.value != true) {
            forwarded = false
            return HomeAction.STAY
        }
        val now = SystemClock.elapsedRealtime()
        val action = viewModel.onHomePressed()
        // Never forward when the owner could not get back (no notification) or in a bounce loop.
        val notifier = dumbBoApp.notifier
        if (ForwardGuard.shouldForward(action, notifier.usable(), now, lastForwardAt)) {
            // Make sure the way back exists (permission may have been granted after Normal began).
            notifier.show()
            val intent = viewModel.originalLauncher()?.let { originalLauncherIntent(it) }
            if (intent != null && runCatching { startActivity(intent) }.isSuccess) {
                lastForwardAt = now
                forwarded = true
                return HomeAction.FORWARD_TO_ORIGINAL
            }
        }
        // Staying renders the home screen, whose SIMPLE / NORMAL pill is the way back to Simple.
        forwarded = false
        return HomeAction.STAY
    }

    companion object {
        /** Set on the mood notification's intent: open the mood check-in. */
        const val EXTRA_OPEN_MOOD = "open_mood"
    }

    private val settingsViewModel: SettingsViewModel by viewModels {
        viewModelFactory { initializer { dumbBoApp.let { SettingsViewModel(it.settings, it.apps) } } }
    }

    @Composable
    private fun DumbBoRoot(state: HomeUiState, homePresses: Int) {
        var showAllApps by rememberSaveable { mutableStateOf(false) }
        var showSettings by rememberSaveable { mutableStateOf(false) }
        // Saved as a string (HabitEditorRoutes): null = closed, "add", or "edit:<id>".
        var habitEditorKey by rememberSaveable { mutableStateOf<String?>(null) }
        val habitEditor = HabitEditorRoutes.decode(habitEditorKey)
        // Saved as a string (MoodRoute.key): null = closed, "checkin" or "history".
        var moodKey by rememberSaveable { mutableStateOf<String?>(null) }
        val moodRoute = MoodRoute.decode(moodKey)
        val pager = rememberPagerState { HOME_PAGES }
        val scope = rememberCoroutineScope()
        LaunchedEffect(homePresses) {
            showAllApps = false
            showSettings = false
            habitEditorKey = null
            moodKey = null
            pager.scrollToPage(0)
        }
        // The mood notification: open the check-in over whatever else is showing.
        LaunchedEffect(moodRequests) {
            if (moodRequests > 0) {
                showAllApps = false
                showSettings = false
                habitEditorKey = null
                moodKey = MoodRoute.CHECKIN.key
                moodRequests = 0 // consumed: recomposition or re-entry must not reopen it
            }
        }
        // The Walkman only ticks while Home's pages show and nothing covers them.
        val mediaVisible = !showSettings && !showAllApps && habitEditor == null && moodRoute == null && pager.currentPage in 0 until HOME_PAGES
        DisposableEffect(mediaVisible) {
            viewModel.setMediaOnScreen(mediaVisible)
            onDispose { viewModel.setMediaOnScreen(false) }
        }
        BackHandler {
            // A Home activity never finishes on Back.
            when {
                moodRoute != null -> moodKey = moodRoute.back()?.key
                habitEditor != null -> habitEditorKey = null
                showSettings -> showSettings = false
                showAllApps -> showAllApps = false
                pager.currentPage != 0 -> scope.launch { pager.animateScrollToPage(0) }
            }
        }
        // On top of the page chain: Back on the water popup means LATER.
        val popupVisible = state.waterPopup && pager.currentPage == 0 && moodRoute == null && habitEditor == null && !showSettings && !showAllApps
        BackHandler(enabled = popupVisible) { viewModel.onWaterLater() }
        val art by viewModel.albumArt.collectAsState()
        // Re-checked on each Home press (the usual resume path); the intent itself is resolved at click time.
        val spotifyInstalled = remember(homePresses, resumes) { spotifyLaunchIntent() != null }
        val spotifyLauncher: (() -> Unit)? = if (spotifyInstalled) {
            { spotifyLaunchIntent()?.let { intent -> val ignored = runCatching { startActivity(intent) } } }
        } else null
        Box(Modifier.fillMaxSize().safeDrawingPadding()) {
            if (moodRoute == MoodRoute.CHECKIN) {
                MoodCheckInScreen(
                    onSubmit = { words, onResult -> viewModel.onSubmitMood(words, onResult) },
                    onHistory = { moodKey = MoodRoute.HISTORY.key },
                    onBack = { moodKey = null },
                )
            } else if (moodRoute == MoodRoute.HISTORY) {
                val checkIns by viewModel.checkIns.collectAsState()
                MoodHistoryScreen(
                    checkIns = checkIns,
                    zone = viewModel.zone,
                    today = state.now.toLocalDate(),
                    suggestion = state.suggestion,
                    onDismissSuggestion = viewModel::onDismissSuggestion,
                    onBack = { moodKey = MoodRoute.CHECKIN.key },
                )
            } else if (habitEditor != null) {
                // Keyed on the route: a new editor never inherits the previous one's fields or results.
                key(habitEditorKey) {
                    HabitEditorScreen(
                        route = habitEditor,
                        habits = state.habits,
                        habitsLoaded = state.habitsLoaded,
                        habitById = viewModel::habitById,
                        today = state.now.toLocalDate(),
                        saveFailed = state.saveFailed,
                        schedule = viewModel.schedule,
                        actions = habitEditorActions,
                        onClose = { habitEditorKey = null },
                    )
                }
            } else if (showSettings) {
                val settingsState by settingsViewModel.state.collectAsState()
                SettingsScreen(settingsState, settingsViewModel, onBack = { showSettings = false })
            } else if (showAllApps) {
                AllAppsScreen(
                    state.visibleApps,
                    iconLoader = dumbBoApp.iconLoader,
                    onLaunch = { launchApp(it) },
                    onBack = { showAllApps = false },
                )
            } else {
                val allCheckIns by viewModel.checkIns.collectAsState()
                val moodScore = remember(allCheckIns) {
                    com.dumbbo.domain.MoodMath.dailyScores(allCheckIns, java.time.ZoneId.systemDefault()).entries.lastOrNull()?.value
                }
                HomeScreen(
                    moodScore = moodScore,
                    onLaunchUpi = { launchApp(it) },
                    state = state,
                    pagerState = pager,
                    onAllApps = { showAllApps = true },
                    onLaunch = { launchApp(it) },
                    onRequestNormal = viewModel::requestNormal,
                    onCancelCountdown = viewModel::cancelCountdown,
                    onReturnToSimple = viewModel::returnToSimple,
                    onTogglePresence = viewModel::togglePresence,
                    onOpenSettings = { settingsViewModel.reload(); showSettings = true },
                    onRequestStepsPermission = ::requestStepsPermission,
                    art = art,
                    onPlayPause = viewModel::onPlayPause,
                    onNext = viewModel::onNext,
                    onPrevious = viewModel::onPrevious,
                    onSeekBy = viewModel::onSeekBy,
                    onOpenSpotify = spotifyLauncher,
                    onOpenAccessSettings = {
                        com.dumbbo.ui.openNotificationAccessSettings(this@MainActivity)
                    },
                    onToggleHabitToday = viewModel::onToggleHabitToday,
                    onOpenHabit = { id -> habitEditorKey = HabitEditorRoutes.encode(HabitEditorRoute.Edit(id)) },
                    onAddHabit = { habitEditorKey = HabitEditorRoutes.encode(HabitEditorRoute.Add) },
                    onOpenMood = { moodKey = MoodRoute.CHECKIN.key },
                )
                if (popupVisible) {
                    PikachuPopup(name = state.name, onDone = viewModel::onWaterDone, onLater = viewModel::onWaterLater)
                }
            }
        }
    }

    private val habitEditorActions by lazy {
        HabitEditorActions(
            add = { name, weekdays, onResult -> viewModel.onAddHabit(name, weekdays, onResult) },
            rename = viewModel::onRenameHabit,
            delete = viewModel::onDeleteHabit,
            move = viewModel::onMoveHabit,
            setWeekdays = viewModel::onSetHabitWeekdays,
            setReminder = { id, minute, onResult -> viewModel.onSetHabitReminder(id, minute, onResult) },
            toggleDay = viewModel::onToggleHabitDay,
        )
    }

    private fun spotifyLaunchIntent(): Intent? =
        SPOTIFY_PACKAGES.firstNotNullOfOrNull { pkg -> runCatching { packageManager.getLaunchIntentForPackage(pkg) }.getOrNull() }

    @Composable
    private fun SystemBars(theme: AppTheme) {
        LaunchedEffect(theme) {
            val style = when (theme) {
                AppTheme.PAPER -> SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
                AppTheme.AMOLED -> SystemBarStyle.dark(Color.TRANSPARENT)
            }
            enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
        }
    }
}

private val SPOTIFY_PACKAGES = listOf("com.spotify.music", "com.spotify.lite")
