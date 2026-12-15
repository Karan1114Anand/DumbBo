package com.dumbbo.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.MutablePreferences
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import java.io.IOException

/** Mood/water reminder state that must survive process death. Times are epoch millis. */
data class Pending(
    val moodPending: Boolean = false,
    val waterPending: Boolean = false,
    val lastMoodMillis: Long? = null,
    val lastWaterMillis: Long? = null,
    /** When a snoozed water reminder is due again; null when none. */
    val waterSnoozeAtMillis: Long? = null,
    /** Epoch day the suggestion line was last dismissed. */
    val suggestionDismissedDay: Long? = null,
)

interface PendingStore {
    /** Never fails: read errors emit the defaults. */
    val state: Flow<Pending>

    /** Atomic read-modify-write. False when the write failed; never throws IOException. */
    suspend fun update(transform: (Pending) -> Pending): Boolean
}

class DataStorePendingStore(private val store: DataStore<Preferences>) : PendingStore {
    private val mood = booleanPreferencesKey("moodPending")
    private val water = booleanPreferencesKey("waterPending")
    private val lastMood = longPreferencesKey("lastMood")
    private val lastWater = longPreferencesKey("lastWater")
    private val snooze = longPreferencesKey("waterSnoozeAt")
    private val dismissed = longPreferencesKey("suggestionDay")

    override val state: Flow<Pending> = store.data
        .map { read(it) }
        .catch { e -> if (e is IOException) emit(Pending()) else throw e }

    private fun read(p: Preferences) = Pending(
        p[mood] ?: false, p[water] ?: false, p[lastMood], p[lastWater], p[snooze], p[dismissed],
    )

    private fun <T> MutablePreferences.put(k: Preferences.Key<T>, v: T?) {
        if (v == null) remove(k) else this[k] = v
    }

    override suspend fun update(transform: (Pending) -> Pending): Boolean =
        try {
            store.edit {
                val n = transform(read(it))
                it[mood] = n.moodPending
                it[water] = n.waterPending
                it.put(lastMood, n.lastMoodMillis)
                it.put(lastWater, n.lastWaterMillis)
                it.put(snooze, n.waterSnoozeAtMillis)
                it.put(dismissed, n.suggestionDismissedDay)
            }
            true
        } catch (_: IOException) {
            false
        }
}
