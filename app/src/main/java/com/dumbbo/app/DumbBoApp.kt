package com.dumbbo.app

import android.app.Application
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.preferencesDataStore
import com.dumbbo.data.AppCatalogStore
import com.dumbbo.data.AppIconLoader
import com.dumbbo.data.DataStoreSettingsRepository
import com.dumbbo.data.DataStoreHabitStore
import com.dumbbo.data.HabitStore
import com.dumbbo.data.HealthConnectSteps
import com.dumbbo.BuildConfig
import com.dumbbo.data.ImagePrep
import com.dumbbo.data.InstalledApps
import com.dumbbo.data.DataStoreUsageStore
import com.dumbbo.data.UsageTracker
import com.dumbbo.data.usagePost
import com.dumbbo.data.moments.DataStoreMomentMetaStore
import com.dumbbo.data.moments.DataStoreSessionStore
import com.dumbbo.data.moments.KeystoreIdentityStore
import com.dumbbo.data.moments.MomentRepository
import com.dumbbo.data.moments.SupabaseAuth
import com.dumbbo.data.moments.SupabaseConfig
import com.dumbbo.data.moments.SupabaseMomentBackend
import com.dumbbo.data.moments.UrlConnectionTransport
import com.dumbbo.data.MediaSessionRepository
import com.dumbbo.data.MediaSource
import com.dumbbo.data.DataStoreFriendStore
import com.dumbbo.data.DataStoreMoodStore
import com.dumbbo.data.FriendStore
import com.dumbbo.data.MoodStore
import com.dumbbo.data.PackageManagerIconLoader
import com.dumbbo.data.DataStorePendingStore
import com.dumbbo.data.PendingStore
import com.dumbbo.data.SettingsRepository
import com.dumbbo.data.launcherFeaturesEnabled
import com.dumbbo.data.tryUpdate
import com.dumbbo.ui.moments.widget.MomentsWidgetUpdater
import com.dumbbo.ui.moments.widget.WidgetLogic
import com.dumbbo.ui.moments.widget.WidgetMoment
import com.dumbbo.ui.moments.widget.WidgetSnapshot
import com.dumbbo.domain.FocusController
import com.dumbbo.domain.FocusState
import com.dumbbo.domain.StepsSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import java.time.Clock
import java.time.Instant
import java.time.ZoneId

private val Context.settingsDataStore by preferencesDataStore(
    name = "settings",
    corruptionHandler = DataStoreSettingsRepository.corruptionHandler(),
)

/** Habits live in their own file so a corrupt settings or habits file never wipes the other. */
private val Context.habitsDataStore by preferencesDataStore(
    name = "habits",
    corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() },
)

/** Mood check-ins live in their own file too. */
private val Context.moodDataStore by preferencesDataStore(
    name = "mood",
    corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() },
)

/** Moments friends live in their own file too. */
private val Context.friendsDataStore by preferencesDataStore(
    name = "friends",
    corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() },
)

/** Moments auth session: its own file so corruption only signs the (anonymous) user in again. */
private val Context.sessionDataStore by preferencesDataStore(
    name = "session",
    corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() },
)

/** Moments bookkeeping (first-received times, own post ids). */
private val Context.momentsMetaDataStore by preferencesDataStore(
    name = "moments_meta",
    corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() },
)

/** Usage counts not yet reported. */
private val Context.usageDataStore by preferencesDataStore(
    name = "usage",
    corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() },
)

/** Mood/water pending flags live in their own file. */
private val Context.pendingDataStore by preferencesDataStore(
    name = "pending",
    corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() },
)

/** System clock that follows time-zone changes (Clock.systemDefaultZone() freezes the zone). */
private object SystemZoneClock : Clock() {
    override fun getZone(): ZoneId = ZoneId.systemDefault()
    override fun withZone(zone: ZoneId): Clock = Clock.system(zone)
    override fun instant(): Instant = Instant.now()
}

/** Process-wide singletons: one settings repository, one focus state. */
class DumbBoApp : Application() {
    val clock: Clock = SystemZoneClock
    lateinit var settings: SettingsRepository
        private set
    /** Installed-app snapshot, loaded off the main thread and shared by every screen. */
    lateinit var apps: AppCatalogStore
        private set
    lateinit var focus: FocusController
        private set
    lateinit var notifier: ModeNotifier
        private set

    val stepsSource: StepsSource by lazy { HealthConnectSteps(this) }

    val habitStore: HabitStore by lazy { DataStoreHabitStore(habitsDataStore) }

    val moodStore: MoodStore by lazy { DataStoreMoodStore(moodDataStore) }

    val friendStore: FriendStore by lazy { DataStoreFriendStore(friendsDataStore) }

    private val supabaseConfig = SupabaseConfig(BuildConfig.SUPABASE_URL, BuildConfig.SUPABASE_ANON_KEY)

    /** False when no Supabase project is configured at build time: Moments stays off, no network use. */
    val momentsConfigured: Boolean get() = supabaseConfig.configured

    val momentRepository: MomentRepository by lazy {
        val transport = UrlConnectionTransport()
        val auth = SupabaseAuth(
            supabaseConfig, transport, DataStoreSessionStore(sessionDataStore),
            enabled = { settings.settings.first().momentsEnabled },
        )
        MomentRepository(
            backend = SupabaseMomentBackend(supabaseConfig, auth, transport),
            friends = friendStore,
            identity = KeystoreIdentityStore(java.io.File(filesDir, "moments_identity")),
            auth = auth,
            meta = DataStoreMomentMetaStore(momentsMetaDataStore),
            cacheRoot = java.io.File(cacheDir, "moments"),
            prepareImage = ImagePrep::prepare,
            onReceived = { n -> countUsage { recordReceived(n) } },
        )
    }

    /** Anonymous install and Moments counts (supabase/usage.sql). Does nothing when unconfigured. */
    val usage: UsageTracker by lazy {
        UsageTracker(
            DataStoreUsageStore(usageDataStore), usagePost(supabaseConfig, UrlConnectionTransport()),
            BuildConfig.VERSION_NAME, clock,
        )
    }

    /** Records and then sends what is due, off the main thread. Never throws. */
    fun countUsage(record: suspend UsageTracker.() -> Unit) {
        appScope.launch(Dispatchers.IO) {
            try {
                usage.record()
                usage.flush()
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Exception) {
            }
        }
    }

    val pendingStore: PendingStore by lazy { DataStorePendingStore(pendingDataStore) }

    val moodWaterScheduler: MoodWaterScheduler by lazy { MoodWaterScheduler(this) }

    val reminderScheduler: HabitReminderScheduler by lazy { HabitReminderScheduler(this) }

    /** Recomputes the mood and water alarms. Never throws (except cancellation). */
    suspend fun rearmMoodWaterNow(): Boolean {
        return try {
            val s = settings.settings.first()
            // Moments only (or launcher not set up yet): no mood or water alarm may stay armed.
            if (!launcherFeaturesEnabled(s)) {
                moodWaterScheduler.cancelAll()
                return true
            }
            val now = java.time.ZonedDateTime.now(clock)
            var p = pendingStore.state.first()
            // Bedtime passed: a stale prompt or popup must not greet the owner at wake.
            val cleared = MoodWaterScheduler.clearedWhenAsleep(p, s.schedule, now)
            if (cleared != p) {
                pendingStore.update { MoodWaterScheduler.clearedWhenAsleep(it, s.schedule, now) }
                p = cleared
            }
            moodWaterScheduler.rearm(s, p, now)
            true
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (_: Exception) {
            false
        }
    }

    /** Removes the already-posted notification of [kind] (the owner answered in-app). Never throws. */
    fun cancelMoodWaterNotification(kind: MoodWaterKind) {
        runCatching { getSystemService(android.app.NotificationManager::class.java).cancel(kind.notificationId) }
    }

    /** Fire-and-forget [rearmMoodWaterNow], for after answering a prompt. */
    val moodWaterRearmer = ReminderRearmer { appScope.launch(Dispatchers.Default) { rearmMoodWaterNow() } }

    /** Recomputes every habit alarm from the stores. Never throws (except cancellation). */
    suspend fun rearmRemindersNow() {
        try {
            val s = settings.settings.first()
            // Moments only: cancel every armed habit alarm (an empty list cancels what was armed) and stop here.
            val h = if (launcherFeaturesEnabled(s)) habitStore.habits.first() else emptyList()
            reminderScheduler.rearmAll(h, s, java.time.ZonedDateTime.now(clock))
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (_: Exception) {
        }
        // Resume, boot, time and time-zone changes re-arm mood and water together with the habits.
        rearmMoodWaterNow()
    }

    /** Fire-and-forget [rearmRemindersNow], for resume and after habit writes. */
    val reminderRearmer = ReminderRearmer { appScope.launch(Dispatchers.Default) { rearmRemindersNow() } }

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    val nudgeScheduler: MomentsNudgeScheduler by lazy { MomentsNudgeScheduler(this) }

    /** Recomputes the daily nudge alarm (or cancels it). Never throws (except cancellation); false if settings were unreadable. */
    suspend fun rearmNudgeNow(): Boolean = try {
        nudgeScheduler.rearm(settings.settings.first(), momentsConfigured, java.time.ZonedDateTime.now(clock))
        true
    } catch (e: kotlinx.coroutines.CancellationException) {
        throw e
    } catch (_: Exception) {
        false
    }

    /** Fire-and-forget [rearmNudgeNow]: resume, boot, time change and setting changes. */
    val nudgeRearmer = ReminderRearmer { appScope.launch(Dispatchers.Default) { rearmNudgeNow() } }

    /** A Moment was sent: today needs no nudge any more. */
    fun onMomentPosted() {
        countUsage { recordSent() }
        appScope.launch(Dispatchers.Default) {
            val today = java.time.LocalDate.now(clock).toEpochDay()
            settings.tryUpdate { it.copy(lastPostDay = today) }
            rearmNudgeNow()
        }
    }

    /** Already-delivered habit, mood, water and mode notifications (ids below the Moments ones) must not linger. */
    private fun cancelLauncherNotifications() = runCatching {
        val nm = getSystemService(android.app.NotificationManager::class.java)
        nm.activeNotifications.filter { it.id < MomentSyncWorker.NOTIFICATION_ID }.forEach { nm.cancel(it.tag, it.id) }
    }

    /** True while the launcher features run; the package-change receiver reloads the app list only then. */
    @Volatile private var launcherOn = false

    /** Keeps the widget in step with the inbox: every refresh, seen mark, unsend, clear and reset, and the settings it shows. */
    @OptIn(ExperimentalCoroutinesApi::class)
    private suspend fun feedWidget() {
        settings.settings.map { (momentsConfigured && it.momentsEnabled) to it.widgetShowPhoto }.distinctUntilChanged()
            .flatMapLatest { (on, show) ->
                if (!on) flowOf(WidgetSnapshot(false, show, null))
                else momentRepository.revisions.map { rev ->
                    // Revision 0: nothing happened in this process yet. Keep the stored moment (offline cold start),
                    // only the switches may have changed. Any later revision is the truth about the inbox.
                    if (rev == 0L) MomentsWidgetUpdater.load(this@DumbBoApp).copy(enabled = true, showPhoto = show)
                    else {
                        val own = momentRepository.ownMomentIds()
                        val friends = momentRepository.visibleMoments.first().filter { it.moment.id !in own }
                            .map { WidgetMoment(it.moment.id, it.senderNickname, it.moment.createdAtMillis, it.moment.seenAtMillis != null) }
                        WidgetSnapshot(true, show, WidgetLogic.choose(friends))
                    }
                }
            }
            .collect { MomentsWidgetUpdater.publish(this@DumbBoApp, it) }
    }

    val mediaSource: MediaSource by lazy { MediaSessionRepository(this, appScope) }

    /** Launcher icons for All Apps, decoded off the main thread and kept in a byte-sized LRU cache. */
    val iconLoader: AppIconLoader by lazy { PackageManagerIconLoader(this) }

    override fun onCreate() {
        super.onCreate()
        settings = DataStoreSettingsRepository(settingsDataStore)
        apps = AppCatalogStore(InstalledApps(this), appScope, Dispatchers.Default, ownPackage = packageName)
        registerPackageChanges()
        focus = FocusController(clock)
        notifier = ModeNotifier(this)
        // Moments is opt-in: the sync is scheduled only while enabled; turning it off wipes the decrypted cache.
        appScope.launch {
            settings.settings.map { it.momentsEnabled }.distinctUntilChanged().collect { on ->
                MomentSyncWorker.schedule(this@DumbBoApp, momentsConfigured && on)
                if (!on && java.io.File(cacheDir, "moments").exists()) runCatching { momentRepository.clearCache() }
            }
        }
        // A changed sleep schedule moves which reminder times are allowed; a mode switch arms or cancels them all.
        appScope.launch {
            settings.settings.map { Triple(it.schedule, it.waterIntervalHours, launcherFeaturesEnabled(it)) }.distinctUntilChanged().collect { (_, _, on) ->
                launcherOn = on
                if (on) apps.refreshIfStale()
                // Moments only has no Simple/Normal focus: leave Normal so no Back to Simple notification or forwarding lingers.
                else {
                    focus.returnToSimple()
                    cancelLauncherNotifications()
                }
                reminderRearmer.rearm()
            }
        }
        // The daily nudge follows Moments on/off, its own switch, the schedule and the mode (it runs in both modes).
        appScope.launch {
            settings.settings.map { listOf(it.momentsEnabled, it.momentsNudge, it.schedule, it.appMode) }.distinctUntilChanged().collect { nudgeRearmer.rearm() }
        }
        appScope.launch(Dispatchers.Default) { feedWidget() }
        feedLauncherWidgets()
        appScope.launch {
            combine(focus.state.map { it is FocusState.Normal }, settings.settings.map { launcherFeaturesEnabled(it) }) { normal, on -> normal && on }
                .distinctUntilChanged().collect { normal ->
                    if (normal) notifier.show() else notifier.cancel()
                }
        }
    }

    /** Keeps the launcher-element widgets (clock, steps, mood, walkman, photo) in step with the data they draw from. */
    private fun feedLauncherWidgets() {
        val all = com.dumbbo.ui.widgets.WidgetKind.values().toSet()
        // Theme, mode, schedule and step goal change how every widget looks.
        appScope.launch {
            settings.settings.map { listOf(it.theme, it.appMode, it.launcherSetupPending, it.onboardingDone, it.schedule, it.stepGoal, it.manualPresence) }
                .distinctUntilChanged().collect { com.dumbbo.ui.widgets.WidgetRefresher.request(this@DumbBoApp, all) }
        }
        appScope.launch {
            combine(moodStore.checkIns, pendingStore.state.map { it.moodPending }) { c, p ->
                com.dumbbo.domain.MoodMath.dailyScores(c, clock.zone).entries.lastOrNull()?.value to p
            }.distinctUntilChanged().collect {
                com.dumbbo.ui.widgets.WidgetRefresher.request(this@DumbBoApp, setOf(com.dumbbo.ui.widgets.WidgetKind.MOOD))
            }
        }
        // Reminder dots on the timeline.
        appScope.launch {
            habitStore.habits.map { h -> h.map { Triple(it.id, it.reminderMinute, it.weekdays) } }.distinctUntilChanged()
                .collect { com.dumbbo.ui.widgets.WidgetRefresher.request(this@DumbBoApp, setOf(com.dumbbo.ui.widgets.WidgetKind.CLOCK)) }
        }
    }

    /** Installs, removals and updates mark the app catalog stale and reload it in the background. */
    private fun registerPackageChanges() {
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_PACKAGE_ADDED)
            addAction(Intent.ACTION_PACKAGE_REMOVED)
            addAction(Intent.ACTION_PACKAGE_CHANGED)
            addAction(Intent.ACTION_PACKAGE_REPLACED)
            addDataScheme("package")
        }
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                apps.invalidate()
                if (launcherOn) apps.refreshIfStale()
            }
        }
        // System package broadcasts still arrive at a not-exported receiver.
        registerReceiver(receiver, filter, RECEIVER_NOT_EXPORTED)
    }
}

val Context.dumbBoApp: DumbBoApp get() = applicationContext as DumbBoApp
