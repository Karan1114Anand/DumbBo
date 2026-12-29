package com.dumbbo.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.dumbbo.domain.moments.Friend
import com.dumbbo.domain.moments.FriendCodec
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.retryWhen
import kotlinx.coroutines.flow.map
import java.io.IOException

interface FriendStore {
    /** Never fails: read errors emit an empty list. */
    val friends: Flow<List<Friend>>
    val customIds: Flow<Set<String>>

    /** False when the cap ([FriendCodec.MAX_FRIENDS]) is reached, the id exists, the friend is invalid, or the write failed. */
    suspend fun add(f: Friend): Boolean

    /** False when the id is unknown or the write failed. Also removes it from the custom list. */
    suspend fun remove(id: String): Boolean

    suspend fun setClose(id: String, close: Boolean): Boolean

    /** Takes the server's list; CLOSE marks and the custom list survive for those still in it. */
    suspend fun replaceAll(friends: List<Friend>): Boolean

    /** Unknown ids are dropped. */
    suspend fun setCustom(ids: Set<String>): Boolean
}

/** Stores the [FriendCodec] text under one key of the "friends" DataStore. */
class DataStoreFriendStore(private val store: DataStore<Preferences>) : FriendStore {
    private val key = stringPreferencesKey("friends")
    private companion object { const val RETRY_MS = 2000L }

    private val state: Flow<Pair<List<Friend>, Set<String>>> = store.data
        .map { FriendCodec.decode(it[key]) }
        .retryWhen { e, _ ->
            if (e is IOException) {
                emit(emptyList<Friend>() to emptySet())
                delay(RETRY_MS)
                true
            } else {
                false
            }
        }

    override val friends: Flow<List<Friend>> = state.map { it.first }
    override val customIds: Flow<Set<String>> = state.map { it.second }

    private suspend fun mutate(change: (List<Friend>, Set<String>) -> Pair<List<Friend>, Set<String>>?): Boolean {
        var ok = false
        return try {
            store.edit {
                val (f, c) = FriendCodec.decode(it[key])
                val next = change(f, c) ?: return@edit
                it[key] = FriendCodec.encode(next.first, next.second)
                ok = true
            }
            ok
        } catch (_: IOException) {
            false
        }
    }

    override suspend fun add(f: Friend): Boolean = mutate { fs, cs ->
        val clean = FriendCodec.normalize(listOf(f), emptySet()).first.firstOrNull()
        if (clean == null || fs.size >= FriendCodec.MAX_FRIENDS || fs.any { it.id == f.id }) null else (fs + clean) to cs
    }

    override suspend fun remove(id: String): Boolean = mutate { fs, cs ->
        if (fs.none { it.id == id }) null else fs.filter { it.id != id } to (cs - id)
    }

    override suspend fun replaceAll(friends: List<Friend>): Boolean = mutate { fs, cs ->
        val close = fs.filter { it.close }.map { it.id }.toSet()
        friends.map { if (it.id in close) it.copy(close = true) else it } to cs
    }

    override suspend fun setClose(id: String, close: Boolean): Boolean = mutate { fs, cs ->
        if (fs.none { it.id == id }) null else fs.map { if (it.id == id) it.copy(close = close) else it } to cs
    }

    override suspend fun setCustom(ids: Set<String>): Boolean = mutate { fs, _ -> fs to ids }
}
