package com.dumbbo.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.dumbbo.domain.Habit
import com.dumbbo.domain.HabitCodec
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import java.io.IOException

interface HabitStore {
    /** Never fails: read errors emit an empty list. */
    val habits: Flow<List<Habit>>

    /** Never throws IOException; returns false when the write failed. Cancellation is rethrown. */
    suspend fun save(list: List<Habit>): Boolean

    /**
     * Atomic read-modify-write: decodes the stored list, applies [transform] and writes it back inside
     * one DataStore edit, so concurrent updates cannot lose each other. Same failure contract as [save].
     */
    suspend fun update(transform: (List<Habit>) -> List<Habit>): Boolean
}

/** Stores the [HabitCodec] text under one key of the settings DataStore. */
class DataStoreHabitStore(private val store: DataStore<Preferences>) : HabitStore {
    private val key = stringPreferencesKey("habits")

    override val habits: Flow<List<Habit>> = store.data
        .map { HabitCodec.decode(it[key]) }
        .catch { e -> if (e is IOException) emit(emptyList()) else throw e }

    override suspend fun save(list: List<Habit>): Boolean =
        try {
            store.edit { it[key] = HabitCodec.encode(list) }
            true
        } catch (_: IOException) {
            false
        }

    override suspend fun update(transform: (List<Habit>) -> List<Habit>): Boolean =
        try {
            store.edit { it[key] = HabitCodec.encode(transform(HabitCodec.decode(it[key]))) }
            true
        } catch (_: IOException) {
            false
        }
}
