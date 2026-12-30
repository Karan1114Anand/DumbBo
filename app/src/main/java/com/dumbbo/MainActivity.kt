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
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.ui.input.pointer.pointerInput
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
import androidx.compose.runtime.CompositionLocalProvider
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
import com.dumbbo.data.DEFAULT_SETTINGS
import com.dumbbo.data.Settings
import com.dumbbo.data.tryUpdate
import com.dumbbo.data.launcherFeaturesEnabled
import com.dumbbo.domain.AppMode
import com.dumbbo.domain.MomentsHomeAction
import com.dumbbo.domain.MomentsHomeRouter
import com.dumbbo.domain.FocusState
import com.dumbbo.domain.ForwardGuard
import com.dumbbo.domain.HomeAction
import com.dumbbo.domain.StepsResult
import com.dumbbo.ui.apps.AllAppsScreen
import com.dumbbo.ui.apps.LocalCharacter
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
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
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

    private val momentsViewModel: com.dumbbo.ui.moments.MomentsViewModel by viewModels {
        viewModelFactory {
            initializer { dumbBoApp.let { com.dumbbo.ui.moments.MomentsViewModel(it.momentRepository, it.settings, it.friendStore, it.momentsConfigured) } }
        }
    }

    private val friendsViewModel: com.dumbbo.ui.moments.FriendsViewModel by viewModels {
        viewModelFactory { initializer { dumbBoApp.let { com.dumbbo.ui.moments.FriendsViewModel(it.momentRepository, it.friendStore) } } }
    }

    private val postViewModel: com.dumbbo.ui.moments.PostViewModel by viewModels {
        viewModelFactory { initializer { dumbBoApp.let { com.dumbbo.ui.moments.PostViewModel(it.momentRepository, it.friendStore, onPosted = it::onMomentPosted) } } }
    }

    private val momentsSettingsViewModel: com.dumbbo.ui.moments.MomentsOnlySettingsViewModel by viewModels {
        viewModelFactory { initializer { com.dumbbo.ui.moments.MomentsOnlySettingsViewModel(dumbBoApp.settings) } }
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

    /** The stored settings; null until DataStore has emitted. Drives the theme, the mode and which root shows. */
    private val uiSettings: StateFlow<Settings?> by lazy {
        dumbBoApp.settings.settings.map<Settings, Settings?> { it }.stateIn(lifecycleScope, SharingStarted.Eagerly, null)
    }

    /**
     * Null until known. LAUNCHER only when the launcher is really in use: finished onboarding, launcher mode and its setup
     * done. Nothing of the launcher (HomeViewModel, media, steps, routing) is touched otherwise.
     */
    private val appMode: StateFlow<AppMode?> by lazy {
        dumbBoApp.settings.settings
            .map<Settings, AppMode?> { if (it.onboardingDone && launcherFeaturesEnabled(it)) AppMode.LAUNCHER else AppMode.MOMENTS_ONLY }
            .stateIn(lifecycleScope, SharingStarted.Eagerly, null)
    }

    /** True once a launcher path touched [viewModel], so leaving the launcher only releases what exists. */
    private var homeVmUsed = false

    /** The mode whose resume work last ran, so a late-arriving mode runs it once. */
    private var resumedMode: AppMode? = null

    /** Incremented when an intent asks to open the post flow (widget POST, nudge notification). */
    private var postRequests by mutableIntStateOf(0)

    /** Incremented when an intent asks to show the Moments page (widget tap). */
    private var momentsRequests by mutableIntStateOf(0)

    /** True after this activity handed Home to the original launcher; cleared when Simple resumes. */
    private var forwarded by mutableStateOf(false)

    /**
     * True once routeHome decided to stay while in Normal. Until then (Normal, undecided) the Home UI is
     * not drawn, so a hand-over to the original launcher never flashes DumbBo first.
     */
    private var stayDecided by mutableStateOf(false)

    /** A widget tap opened this visit: never forward to the original launcher until the activity stops or Home is pressed. */
    private var widgetSession = false

    /** elapsedRealtime of the last onResume: tells a Normal switch the owner made on screen from one that just loaded. */
    private var lastResumeAt = 0L

    /** elapsedRealtime of the last forward to the original launcher, for the bounce debounce. */
    private var lastForwardAt: Long? = null

    /** Incremented on each Home press, to reset navigation to page 1. */
    private var homePresses by mutableIntStateOf(0)

    /** Home page asked for by a launcher-element widget tap (-1 = none). */
    private var pageRequest by mutableIntStateOf(-1)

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
        if (savedInstanceState == null) {
            if (intent?.getBooleanExtra(EXTRA_OPEN_MOOD, false) == true) {
                intent.removeExtra(EXTRA_OPEN_MOOD)
                if (intent.getBooleanExtra(EXTRA_FROM_WIDGET, false)) widgetSession = true
                moodRequests++
            }
            if (intent != null) {
                if (takePageRequest(intent)) widgetSession = true
                if (takeMomentsRequests(intent)) widgetSession = true
                routeMomentsOnlyHome(intent)
            }
        }
        lifecycleScope.launch {
            dumbBoApp.focus.state.collect { focus ->
                if (appMode.value != AppMode.LAUNCHER) return@collect
                forwarded = false
                if (focus !is FocusState.Normal) {
                    stayDecided = false
                } else if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
                    // Turned on by the owner while DumbBo has been on screen for a while: DumbBo stays (Home UI shown).
                    // Normal just loaded at a cold start / resume: hand over like a Home press.
                    if (SystemClock.elapsedRealtime() - lastResumeAt > STAY_AFTER_MS) stayDecided = true else routeHome()
                }
            }
        }
        // The mode can arrive after onResume (cold start) or change while DumbBo is open (settings switch).
        lifecycleScope.launch {
            appMode.filterNotNull().collect { mode ->
                if (mode == AppMode.MOMENTS_ONLY) leaveLauncher()
                if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) && resumedMode != mode) resumeFor(mode)
            }
        }
        setContent {
            val s by uiSettings.collectAsState()
            val cur = s
            val theme = cur?.theme ?: DEFAULT_SETTINGS.theme
            DumbBoTheme(theme) {
                CompositionLocalProvider(LocalCharacter provides (cur?.character ?: DEFAULT_SETTINGS.character)) {
                SystemBars(theme)
                val bg = LocalPalette.current.background
                Box(Modifier.fillMaxSize().background(bg)) {
                    when {
                        cur == null -> Unit // settings still loading: draw nothing
                        !cur.onboardingDone -> OnboardingHost(setupFor = null)
                        cur.appMode == AppMode.MOMENTS_ONLY -> Box(Modifier.fillMaxSize().safeDrawingPadding()) { MomentsOnlyHost() }
                        // Switched from Moments only to the launcher: the launcher questions that were skipped.
                        cur.launcherSetupPending -> OnboardingHost(setupFor = cur.name)
                        else -> LauncherContent()
                    }
                }
                }
            }
        }
    }

    private fun pickCharacter(character: com.dumbbo.domain.MascotCharacter) {
        lifecycleScope.launch {
            if (dumbBoApp.settings.tryUpdate { it.copy(character = character) }) {
                com.dumbbo.ui.widgets.WidgetRefresher.request(applicationContext, setOf(com.dumbbo.ui.widgets.WidgetKind.MOOD))
            }
        }
    }

    @Composable
    private fun LauncherContent() {
        homeVmUsed = true
        val state by viewModel.state.collectAsState()
        val hidden = state.focus is FocusState.Normal && (forwarded || !stayDecided)
        if (!hidden) DumbBoRoot(state, homePresses)
    }

    @Composable
    private fun OnboardingHost(setupFor: String?) {
        Box(Modifier.fillMaxSize().safeDrawingPadding()) {
            val onboarding by onboardingViewModel.state.collectAsState()
            val ctx = androidx.compose.ui.platform.LocalContext.current
            // Idempotent in the ViewModel: recomposition and rotation never restart the flow.
            remember(setupFor == null) {
                if (setupFor == null) onboardingViewModel.beginFresh() else onboardingViewModel.startLauncherSetup(setupFor)
            }
            LaunchedEffect(Unit) {
                onboardingViewModel.setGranted(currentGranted(ctx))
                onboardingViewModel.refreshHealth()
            }
            OnboardingScreen(onboarding, onboardingViewModel, ::requestHealthConnectFromOnboarding, momentsConfigured = dumbBoApp.momentsConfigured)
        }
    }

    @Composable
    private fun MomentsOnlyHost() {
        val momentsState by momentsViewModel.state.collectAsState()
        val recipientsState by momentsViewModel.recipients.collectAsState()
        com.dumbbo.ui.moments.MomentsOnlyRoot(
            momentsState, recipientsState, momentsViewModel, friendsViewModel, postViewModel, momentsSettingsViewModel,
            momentsConfigured = dumbBoApp.momentsConfigured,
            postRequests = postRequests, onPostConsumed = { postRequests = 0 },
            momentsRequests = momentsRequests, onMomentsConsumed = { momentsRequests = 0 },
        )
    }

    /** Elapsed-realtime of the last Home hand-over in Moments only (debounce against a launcher that bounces Home back). */
    private var lastMomentsHomeForward: Long? = null

    /**
     * Moments only while DumbBo is still the default Home app: a Home press must reach a real launcher, not strand the owner.
     * Forwards to the stored original launcher, else opens the system default Home app chooser. A LAUNCHER (app icon) start is untouched.
     */
    private fun routeMomentsOnlyHome(intent: Intent) {
        if (!intent.hasCategory(Intent.CATEGORY_HOME)) return
        lifecycleScope.launch {
            val s = uiSettings.filterNotNull().first()
            if (!s.onboardingDone || s.appMode != AppMode.MOMENTS_ONLY) return@launch
            val now = SystemClock.elapsedRealtime()
            val action = MomentsHomeRouter.route(true, s.originalLauncher, now, lastMomentsHomeForward)
            if (action == MomentsHomeAction.STAY) return@launch
            lastMomentsHomeForward = now
            val forwarded = action == MomentsHomeAction.FORWARD_TO_ORIGINAL &&
                runCatching { startActivity(originalLauncherIntent(s.originalLauncher!!)) }.isSuccess
            val opened = forwarded || runCatching { startActivity(Intent(AndroidSettings.ACTION_HOME_SETTINGS)) }.isSuccess
            if (opened) finish()
        }
    }

    /** Takes a launcher-element widget's page extra off [intent]; true if there was one. */
    private fun takePageRequest(intent: Intent): Boolean {
        intent.removeExtra(EXTRA_FROM_WIDGET)
        if (!intent.hasExtra(EXTRA_OPEN_PAGE)) return false
        pageRequest = intent.getIntExtra(EXTRA_OPEN_PAGE, 0)
        intent.removeExtra(EXTRA_OPEN_PAGE)
        return true
    }

    /** Takes the widget/nudge extras off [intent]; true if there was one. */
    private fun takeMomentsRequests(intent: Intent): Boolean {
        var any = false
        if (intent.getBooleanExtra(EXTRA_OPEN_POST, false)) { intent.removeExtra(EXTRA_OPEN_POST); postRequests++; any = true }
        if (intent.getBooleanExtra(EXTRA_OPEN_MOMENTS, false)) { intent.removeExtra(EXTRA_OPEN_MOMENTS); momentsRequests++; any = true }
        return any
    }

    override fun onResume() {
        super.onResume()
        dumbBoApp.countUsage { recordOpen() }
        lastResumeAt = SystemClock.elapsedRealtime()
        resumes++
        resumedMode = null
        dumbBoApp.nudgeRearmer.rearm()
        // A widget never outlives a Moment's lifetime just because nothing synced: redraw from its snapshot.
        lifecycleScope.launch(kotlinx.coroutines.Dispatchers.Default) {
            com.dumbbo.ui.moments.widget.MomentsWidgetUpdater.refresh(applicationContext)
        }
        com.dumbbo.ui.widgets.WidgetRefresher.request(applicationContext)
        // Only while a first-run or launcher-setup screen is showing: re-read what the system now grants.
        if (onboardingDone.value == false || uiSettings.value?.launcherSetupPending == true) {
            onboardingViewModel.setGranted(currentGranted(this))
            onboardingViewModel.refreshHealth()
        }
        appMode.value?.let { resumeFor(it) } // null: the mode collector runs it as soon as the mode is known
    }

    /** What a resume does; in MOMENTS_ONLY nothing of the launcher runs. */
    private fun resumeFor(mode: AppMode) {
        resumedMode = mode
        when (mode) {
            AppMode.MOMENTS_ONLY -> momentsViewModel.refresh()
            AppMode.LAUNCHER -> launcherResume()
        }
    }

    private fun launcherResume() {
        homeVmUsed = true
        viewModel.setScreenActive(true)
        viewModel.refreshSteps()
        dumbBoApp.reminderRearmer.rearm()
        // Route first: forwarding to the original launcher must not wait for anything else.
        if (routeHome() == HomeAction.FORWARD_TO_ORIGINAL) return
        // Background and cheap unless packages or default apps changed (AppCatalogStore).
        viewModel.refreshApps()
        // Re-registers the session listeners released in onStop; cheap and idempotent.
        viewModel.refreshMedia()
    }

    /** Switching to MOMENTS_ONLY while open: stop the Home view model's screen and media work. */
    private fun leaveLauncher() {
        forwarded = false
        stayDecided = false
        if (homeVmUsed) {
            viewModel.setScreenActive(false)
            viewModel.releaseMedia()
        }
    }

    override fun onPause() {
        if (homeVmUsed) viewModel.setScreenActive(false)
        super.onPause()
    }

    override fun onStop() {
        widgetSession = false
        // Home is no longer visible: let go of the media session listeners.
        if (homeVmUsed) viewModel.releaseMedia()
        super.onStop()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.getBooleanExtra(EXTRA_OPEN_MOOD, false)) {
            intent.removeExtra(EXTRA_OPEN_MOOD)
            if (intent.getBooleanExtra(EXTRA_FROM_WIDGET, false)) { intent.removeExtra(EXTRA_FROM_WIDGET); widgetSession = true; stayDecided = true }
            moodRequests++
            return
        }
        if (takePageRequest(intent)) { widgetSession = true; stayDecided = true; return }
        if (takeMomentsRequests(intent)) { widgetSession = true; stayDecided = true; return }
        routeMomentsOnlyHome(intent)
        // Moments only never acts as Home: no page reset, no forwarding.
        if (appMode.value != AppMode.LAUNCHER) return
        if (!intent.hasCategory(Intent.CATEGORY_HOME)) return
        widgetSession = false
        // When not yet resumed, onResume follows and routes; routing here too would launch twice.
        // Forward first: resetting the pages of a screen we are leaving would only flicker.
        if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) && routeHome() == HomeAction.FORWARD_TO_ORIGINAL) return
        homePresses++ // Back to page 1 / out of All Apps.
    }

    /** Asks the router where Home goes and acts on it. Returns what actually happened. */
    private fun routeHome(): HomeAction {
        // Until onboarding is finished (or known to be), Home never forwards and Normal is unreachable.
        if (onboardingDone.value != true) {
            forwarded = false
            stayDecided = true
            return HomeAction.STAY
        }
        val now = SystemClock.elapsedRealtime()
        val action = viewModel.onHomePressed(widgetSession)
        // Never forward when the owner could not get back (no notification) or in a bounce loop.
        val notifier = dumbBoApp.notifier
        val decision = ForwardGuard.decide(action, notifier.usable(), now, lastForwardAt)
        // The same hand-over reached again (collector + onResume + onNewIntent): no second launch, no UI flash.
        if (decision == ForwardGuard.Decision.ALREADY_FORWARDED && forwarded) return HomeAction.FORWARD_TO_ORIGINAL
        if (decision == ForwardGuard.Decision.LAUNCH) {
            // Make sure the way back exists (permission may have been granted after Normal began).
            notifier.show()
            val intent = viewModel.originalLauncher()?.let { originalLauncherIntent(it) }
            if (intent != null && runCatching { startActivity(intent) }.isSuccess) {
                lastForwardAt = now
                forwarded = true
                stayDecided = false
                return HomeAction.FORWARD_TO_ORIGINAL
            }
        }
        // Staying renders the home screen, whose SIMPLE / NORMAL pill is the way back to Simple.
        forwarded = false
        stayDecided = true
        return HomeAction.STAY
    }

    companion object {
        private const val STAY_AFTER_MS = 2_000L

        /** Set on the mood notification's intent: open the mood check-in. */
        const val EXTRA_OPEN_MOOD = "open_mood"

        /** Set by the widget POST button and the nudge notification: open the post flow. */
        const val EXTRA_OPEN_POST = "open_post"

        /** Set by a tap on the widget polaroid: show the Moments page. */
        const val EXTRA_OPEN_MOMENTS = "open_moments"

        /** Set by a launcher-element widget tap: the Home page (0 = clock page, 1 = Walkman) to show. */
        const val EXTRA_OPEN_PAGE = "open_page"

        /** Set by every launcher-element widget tap, so the visit counts as a widget session. */
        const val EXTRA_FROM_WIDGET = "from_widget"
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
        // Full-screen friends list (Moments); not saved across process death beyond this flag.
        var friendsOpen by rememberSaveable { mutableStateOf(false) }
        // Full-screen post flow (camera); photos live in PostViewModel memory only.
        var postOpen by rememberSaveable { mutableStateOf(false) }
        val pager = rememberPagerState { HOME_PAGES }
        val scope = rememberCoroutineScope()
        LaunchedEffect(homePresses) {
            showAllApps = false
            showSettings = false
            habitEditorKey = null
            moodKey = null
            friendsOpen = false
            if (postOpen) { postOpen = false; postViewModel.reset() }
            // A pending widget tap (Moments) sets its own page below; resetting here could win the race.
            if (momentsRequests == 0 && pageRequest < 0) pager.scrollToPage(0)
        }
        // The mood notification: open the check-in over whatever else is showing.
        LaunchedEffect(moodRequests) {
            if (moodRequests > 0) {
                showAllApps = false
                showSettings = false
                habitEditorKey = null
                friendsOpen = false
                if (postOpen) { postOpen = false; postViewModel.reset() }
                moodKey = MoodRoute.CHECKIN.key
                moodRequests = 0 // consumed: recomposition or re-entry must not reopen it
            }
        }
        // The widget polaroid: show the Moments page (page 3) over whatever else is open.
        LaunchedEffect(momentsRequests) {
            if (momentsRequests > 0) {
                showAllApps = false
                showSettings = false
                habitEditorKey = null
                moodKey = null
                friendsOpen = false
                if (postOpen) { postOpen = false; postViewModel.reset() }
                pager.scrollToPage(2)
                momentsRequests = 0
            }
        }
        // A launcher-element widget (clock, steps, mood, walkman, photo): show its Home page over whatever else is open.
        LaunchedEffect(pageRequest) {
            if (pageRequest >= 0) {
                showAllApps = false
                showSettings = false
                habitEditorKey = null
                moodKey = null
                friendsOpen = false
                if (postOpen) { postOpen = false; postViewModel.reset() }
                pager.scrollToPage(pageRequest.coerceIn(0, HOME_PAGES - 1))
                pageRequest = -1
            }
        }
        // The widget POST button and the nudge notification: open the post flow.
        LaunchedEffect(postRequests) {
            if (postRequests > 0) {
                showAllApps = false
                showSettings = false
                habitEditorKey = null
                moodKey = null
                friendsOpen = false
                postViewModel.reset()
                postOpen = true
                postRequests = 0
            }
        }
        // The Walkman only ticks while Home's pages show and nothing covers them.
        val mediaVisible = !showSettings && !showAllApps && !friendsOpen && !postOpen && habitEditor == null && moodRoute == null && pager.currentPage in 0 until HOME_PAGES
        DisposableEffect(mediaVisible) {
            viewModel.setMediaOnScreen(mediaVisible)
            onDispose { viewModel.setMediaOnScreen(false) }
        }
        BackHandler {
            // A Home activity never finishes on Back.
            when {
                moodRoute != null -> moodKey = moodRoute.back()?.key
                postOpen -> { postOpen = false; postViewModel.reset() }
                friendsOpen -> friendsOpen = false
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
        // Live data the widgets cannot read themselves: cache it and redraw only the widgets that show it.
        val widgetCtx = applicationContext
        LaunchedEffect(state.steps, state.stepGoal, resumes) {
            if (com.dumbbo.ui.widgets.WidgetRefresher.hasWidgets(widgetCtx, com.dumbbo.ui.widgets.WidgetKind.STEPS)) {
                com.dumbbo.ui.widgets.WidgetCache.saveSteps(widgetCtx, state.steps, java.time.LocalDate.now(dumbBoApp.clock).toEpochDay())
                com.dumbbo.ui.widgets.WidgetRefresher.request(widgetCtx, setOf(com.dumbbo.ui.widgets.WidgetKind.STEPS))
            }
        }
        val np = (state.walkman as? com.dumbbo.domain.WalkmanState.Active)?.nowPlaying
        LaunchedEffect(resumes, state.walkman::class, np?.title, np?.artist, np?.isPlaying, np?.canPrevious, np?.canNext, np?.canSeek, art) {
            if (com.dumbbo.ui.widgets.WidgetRefresher.hasWidgets(widgetCtx, com.dumbbo.ui.widgets.WidgetKind.WALKMAN)) {
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                    com.dumbbo.ui.widgets.WidgetCache.saveWalkman(widgetCtx, state.walkman, art)
                }
                com.dumbbo.ui.widgets.WidgetRefresher.request(widgetCtx, setOf(com.dumbbo.ui.widgets.WidgetKind.WALKMAN))
            }
        }
        // Re-checked on each Home press (the usual resume path); the intent itself is resolved at click time.
        val spotifyInstalled = remember(homePresses, resumes) { spotifyLaunchIntent() != null }
        val spotifyLauncher: (() -> Unit)? = if (spotifyInstalled) {
            { spotifyLaunchIntent()?.let { intent -> val ignored = runCatching { startActivity(intent) } } }
        } else null
        Box(Modifier.fillMaxSize().safeDrawingPadding()) {
            if (postOpen && moodRoute == null) {
                val postState by postViewModel.state.collectAsState()
                com.dumbbo.ui.moments.PostFlow(
                    postState, postViewModel,
                    asleep = state.presence == com.dumbbo.domain.Presence.SLEEP,
                    onResetIdentity = momentsViewModel::resetIdentity,
                    onClose = { postOpen = false },
                )
            } else if (friendsOpen && moodRoute == null) {
                val friendsState by friendsViewModel.state.collectAsState()
                com.dumbbo.ui.moments.FriendsScreen(friendsState, friendsViewModel, onBack = { friendsOpen = false })
            } else if (moodRoute == MoodRoute.CHECKIN) {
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
                SettingsScreen(
                    settingsState, settingsViewModel, onBack = { showSettings = false },
                    momentsConfigured = dumbBoApp.momentsConfigured,
                    onResetIdentity = momentsViewModel::resetIdentity,
                )
            } else {
                val momentsState by momentsViewModel.state.collectAsState()
                val recipientsState by momentsViewModel.recipients.collectAsState()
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
                    onSwapDock = viewModel::onSwapDock,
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
                    onSeekToFraction = viewModel::onSeekToFraction,
                    onOpenSpotify = spotifyLauncher,
                    onOpenAccessSettings = {
                        com.dumbbo.ui.openNotificationAccessSettings(this@MainActivity)
                    },
                    onToggleHabitToday = viewModel::onToggleHabitToday,
                    onOpenHabit = { id -> habitEditorKey = HabitEditorRoutes.encode(HabitEditorRoute.Edit(id)) },
                    onAddHabit = { habitEditorKey = HabitEditorRoutes.encode(HabitEditorRoute.Add) },
                    onOpenMood = { moodKey = MoodRoute.CHECKIN.key },
                    momentsNew = momentsState.unseen,
                    momentsPage = { active ->
                        com.dumbbo.ui.moments.MomentsPage(
                            state = momentsState,
                            active = active,
                            onTurnOn = momentsViewModel::turnOn,
                            onRefresh = momentsViewModel::refresh,
                            onSeen = momentsViewModel::markSeen,
                            onOpenFriends = { friendsOpen = true },
                            onPost = { postViewModel.reset(); postOpen = true },
                            onUnsend = momentsViewModel::unsend,
                            onResetIdentity = momentsViewModel::resetIdentity,
                            recipients = recipientsState,
                            onLoadRecipients = momentsViewModel::loadRecipients,
                            onCloseRecipients = momentsViewModel::closeRecipients,
                            asleep = state.presence == com.dumbbo.domain.Presence.SLEEP,
                        )
                    },
                )
                // All Apps slides up over Home (swipe up or the hint); the empty pointerInput keeps touches off Home.
                AnimatedVisibility(
                    showAllApps,
                    enter = slideInVertically(tween(260)) { it },
                    exit = slideOutVertically(tween(200)) { it },
                ) {
                    Box(Modifier.fillMaxSize().pointerInput(Unit) {}) {
                        AllAppsScreen(
                            state.visibleApps,
                            iconLoader = dumbBoApp.iconLoader,
                            onLaunch = { launchApp(it) },
                            onBack = { showAllApps = false },
                            onPickCharacter = ::pickCharacter,
                        )
                    }
                }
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
