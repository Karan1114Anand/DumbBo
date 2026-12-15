package com.dumbbo.data

import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.preferencesOf
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import com.dumbbo.domain.ManualPresence
import com.dumbbo.domain.Presence
import com.dumbbo.domain.SleepSchedule
import com.dumbbo.ui.theme.AppTheme
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import java.io.IOException
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

data class Settings(
    val name: String,
    val theme: AppTheme,
    val schedule: SleepSchedule,
    val manualPresence: ManualPresence?,
    val allowedPackages: Set<String>,
    val originalLauncher: String?,
    val waterIntervalHours: Int,
    val onboardingDone: Boolean,
    val stepGoal: Int,
    /** Package of the chosen primary UPI app, shown on Home; null = none. */
    val upiPackage: String? = null,
)

val DEFAULT_SETTINGS = Settings(
    name = "",
    theme = AppTheme.PAPER,
    schedule = SleepSchedule(LocalTime.of(23, 0), LocalTime.of(6, 30)),
    manualPresence = null,
    allowedPackages = emptySet(),
    originalLauncher = null,
    waterIntervalHours = 2,
    onboardingDone = false,
    stepGoal = 10_000,
)

/**
 * What the settings flow emits when the store cannot be read (IOException, including DataStore's
 * CorruptionException). onboardingDone is true on purpose: a finished owner must never be sent back
 * through onboarding, whose Finish would then overwrite their real settings once the store recovers.
 * The cost is a home with the default theme and no allowed apps until the read works again; Normal
 * stays reachable from the pill.
 */
val READ_ERROR_SETTINGS: Settings = DEFAULT_SETTINGS.copy(onboardingDone = true)

interface SettingsRepository {
    /** Never fails: read errors emit [READ_ERROR_SETTINGS]. */
    val settings: Flow<Settings>

    /** May throw IOException when the store cannot be written; callers use [tryUpdate]. */
    suspend fun update(transform: (Settings) -> Settings)
}

/** [SettingsRepository.update] that reports a failed write (IOException) as false instead of throwing. */
suspend fun SettingsRepository.tryUpdate(transform: (Settings) -> Settings): Boolean =
    try {
        update(transform)
        true
    } catch (_: IOException) {
        false
    }

class DataStoreSettingsRepository(private val store: DataStore<Preferences>) : SettingsRepository {
    companion object {
        /**
         * For the DataStore: a corrupt settings file is replaced by one that only says onboarding is
         * done, i.e. [READ_ERROR_SETTINGS], and becomes writable again (see READ_ERROR_SETTINGS for why).
         */
        fun corruptionHandler(): ReplaceFileCorruptionHandler<Preferences> =
            ReplaceFileCorruptionHandler { preferencesOf(Keys.onboardingDone to true) }
    }

    private object Keys {
        val name = stringPreferencesKey("name")
        val theme = stringPreferencesKey("theme")
        val bedtime = stringPreferencesKey("schedule_bedtime")
        val wake = stringPreferencesKey("schedule_wake")
        val manualPresence = stringPreferencesKey("manual_presence")
        val manualAt = longPreferencesKey("manual_presence_at")
        val manualZone = stringPreferencesKey("manual_presence_zone")
        val allowed = stringSetPreferencesKey("allowed_packages")
        val originalLauncher = stringPreferencesKey("original_launcher")
        val water = intPreferencesKey("water_interval_hours")
        val onboardingDone = booleanPreferencesKey("onboarding_done")
        val stepGoal = intPreferencesKey("step_goal")
        val upi = stringPreferencesKey("upi_package")
    }

    override val settings: Flow<Settings> = store.data
        .map { it.toSettings() }
        .catch { e -> if (e is IOException) emit(READ_ERROR_SETTINGS) else throw e }

    override suspend fun update(transform: (Settings) -> Settings) {
        store.edit { prefs ->
            val s = transform(prefs.toSettings())
            prefs[Keys.name] = s.name
            prefs[Keys.theme] = s.theme.name
            prefs[Keys.bedtime] = s.schedule.bedtime.toString()
            prefs[Keys.wake] = s.schedule.wake.toString()
            val mp = s.manualPresence
            if (mp == null) {
                prefs.remove(Keys.manualPresence)
                prefs.remove(Keys.manualAt)
                prefs.remove(Keys.manualZone)
            } else {
                prefs[Keys.manualPresence] = mp.presence.name
                prefs[Keys.manualAt] = mp.setAt.toInstant().toEpochMilli()
                prefs[Keys.manualZone] = mp.setAt.zone.id
            }
            prefs[Keys.allowed] = s.allowedPackages
            if (s.originalLauncher == null) prefs.remove(Keys.originalLauncher)
            else prefs[Keys.originalLauncher] = s.originalLauncher
            prefs[Keys.water] = s.waterIntervalHours
            prefs[Keys.onboardingDone] = s.onboardingDone
            prefs[Keys.stepGoal] = s.stepGoal
            if (s.upiPackage == null) prefs.remove(Keys.upi) else prefs[Keys.upi] = s.upiPackage
        }
    }

    private fun Preferences.toSettings(): Settings {
        val d = DEFAULT_SETTINGS
        return Settings(
            name = this[Keys.name] ?: d.name,
            theme = this[Keys.theme]?.let { v -> AppTheme.values().firstOrNull { it.name == v } } ?: d.theme,
            schedule = SleepSchedule(
                bedtime = parseTime(this[Keys.bedtime]) ?: d.schedule.bedtime,
                wake = parseTime(this[Keys.wake]) ?: d.schedule.wake,
            ),
            manualPresence = readManual(),
            allowedPackages = this[Keys.allowed] ?: d.allowedPackages,
            originalLauncher = this[Keys.originalLauncher],
            waterIntervalHours = this[Keys.water] ?: d.waterIntervalHours,
            onboardingDone = this[Keys.onboardingDone] ?: d.onboardingDone,
            stepGoal = this[Keys.stepGoal]?.takeIf { it in 1_000..50_000 } ?: d.stepGoal,
            upiPackage = this[Keys.upi],
        )
    }

    private fun parseTime(s: String?): LocalTime? =
        s?.let { runCatching { LocalTime.parse(it) }.getOrNull() }

    private fun Preferences.readManual(): ManualPresence? {
        val p = this[Keys.manualPresence]?.let { v -> Presence.values().firstOrNull { it.name == v } } ?: return null
        val at = this[Keys.manualAt] ?: return null
        val zone = this[Keys.manualZone]?.let { runCatching { ZoneId.of(it) }.getOrNull() } ?: return null
        return runCatching { ManualPresence(p, ZonedDateTime.ofInstant(Instant.ofEpochMilli(at), zone)) }.getOrNull()
    }
}
