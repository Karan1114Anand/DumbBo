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
import com.dumbbo.data.InstalledApps
import com.dumbbo.data.MediaSessionRepository
import com.dumbbo.data.MediaSource
import com.dumbbo.data.DataStoreMoodStore
import com.dumbbo.data.MoodStore
import com.dumbbo.data.PackageManagerIconLoader
import com.dumbbo.data.DataStorePendingStore
import com.dumbbo.data.PendingStore
import com.dumbbo.data.SettingsRepository
import com.dumbbo.domain.FocusController
import com.dumbbo.domain.FocusState
import com.dumbbo.domain.StepsSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.distinctUntilChanged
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

    val pendingStore: PendingStore by lazy { DataStorePendingStore(pendingDataStore) }

    val moodWaterScheduler: MoodWaterScheduler by lazy { MoodWaterScheduler(this) }

    val reminderScheduler: HabitReminderScheduler by lazy { HabitReminderScheduler(this) }

    /** Recomputes the mood and water alarms. Never throws (except cancellation). */
    suspend fun rearmMoodWaterNow(): Boolean {
        return try {
            val s = settings.settings.first()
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
            val h = habitStore.habits.first()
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

    val mediaSource: MediaSource by lazy { MediaSessionRepository(this, appScope) }

    /** Launcher icons for All Apps, decoded off the main thread and kept in a byte-sized LRU cache. */
    val iconLoader: AppIconLoader by lazy { PackageManagerIconLoader(this) }

    override fun onCreate() {
        super.onCreate()
        settings = DataStoreSettingsRepository(settingsDataStore)
        apps = AppCatalogStore(InstalledApps(this), appScope, Dispatchers.Default, ownPackage = packageName)
        registerPackageChanges()
        apps.refreshIfStale()
        focus = FocusController(clock)
        notifier = ModeNotifier(this)
        // A changed sleep schedule moves which reminder times are allowed.
        appScope.launch {
            settings.settings.map { it.schedule to it.waterIntervalHours }.distinctUntilChanged().collect { reminderRearmer.rearm() }
        }
        appScope.launch {
            focus.state.map { it is FocusState.Normal }.distinctUntilChanged().collect { normal ->
                if (normal) notifier.show() else notifier.cancel()
            }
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
                apps.refreshIfStale()
            }
        }
        // System package broadcasts still arrive at a not-exported receiver.
        registerReceiver(receiver, filter, RECEIVER_NOT_EXPORTED)
    }
}

val Context.dumbBoApp: DumbBoApp get() = applicationContext as DumbBoApp
