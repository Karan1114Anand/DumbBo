package com.dumbbo.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.dumbbo.domain.CheckIn
import com.dumbbo.domain.MoodCodec
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import java.io.IOException

interface MoodStore {
    /** Never fails: read errors emit an empty list. Sorted by time. */
    val checkIns: Flow<List<CheckIn>>

    /**
     * Adds a check-in (words reduced to known names; a same-time entry is replaced). Returns false, without writing,
     * when no known word is left, and false when the write failed. Never throws IOException; cancellation is rethrown.
     */
    suspend fun add(c: CheckIn): Boolean

    /** Removes check-ins older than [olderThanMillis]. Same failure contract as [add]. */
    suspend fun prune(olderThanMillis: Long): Boolean
}

/** Stores the [MoodCodec] text under one key of the "mood" DataStore. */
class DataStoreMoodStore(private val store: DataStore<Preferences>) : MoodStore {
    private val key = stringPreferencesKey("checkins")

    override val checkIns: Flow<List<CheckIn>> = store.data
        .map { MoodCodec.decode(it[key]) }
        .catch { e -> if (e is IOException) emit(emptyList()) else throw e }

    override suspend fun add(c: CheckIn): Boolean {
        val clean = MoodCodec.normalize(listOf(c)).firstOrNull() ?: return false
        return try {
            store.edit {
                val cur = MoodCodec.decode(it[key]).filter { x -> x.epochMillis != clean.epochMillis }
                it[key] = MoodCodec.encode(cur + clean)
            }
            true
        } catch (_: IOException) {
            false
        }
    }

    override suspend fun prune(olderThanMillis: Long): Boolean =
        try {
            store.edit {
                it[key] = MoodCodec.encode(MoodCodec.decode(it[key]).filter { x -> x.epochMillis >= olderThanMillis })
            }
            true
        } catch (_: IOException) {
            false
        }
}
