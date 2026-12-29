package com.dumbbo.data.moments

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import java.io.IOException

/** Local bookkeeping: when each Moment was first received, and which Moments we posted ourselves. */
interface MomentMetaStore {
    suspend fun received(): Map<String, Long>
    suspend fun setReceived(id: String, millis: Long)
    suspend fun removeReceived(ids: Collection<String>)
    suspend fun ownIds(): Set<String>
    suspend fun addOwn(id: String)
    suspend fun removeOwn(ids: Collection<String>)
    /** The account the local data belongs to; null when unknown. */
    suspend fun owner(): String?
    suspend fun setOwner(userId: String)
    suspend fun clear()
}

class InMemoryMomentMetaStore : MomentMetaStore {
    private val rec = mutableMapOf<String, Long>()
    private val own = mutableSetOf<String>()
    override suspend fun received(): Map<String, Long> = rec.toMap()
    override suspend fun setReceived(id: String, millis: Long) { rec[id] = millis }
    override suspend fun removeReceived(ids: Collection<String>) { rec.keys.removeAll(ids.toSet()) }
    override suspend fun ownIds(): Set<String> = own.toSet()
    override suspend fun addOwn(id: String) { own += id }
    override suspend fun removeOwn(ids: Collection<String>) { own.removeAll(ids.toSet()) }
    private var owner: String? = null
    override suspend fun owner() = owner
    override suspend fun setOwner(userId: String) { owner = userId }
    override suspend fun clear() { rec.clear(); own.clear(); owner = null }
}

/** DataStore file "moments_meta". Read/write failures degrade to empty / no-op. */
class DataStoreMomentMetaStore(private val store: DataStore<Preferences>) : MomentMetaStore {
    private val recKey = stringPreferencesKey("received")
    private val ownKey = stringPreferencesKey("own")
    private val ownerKey = stringPreferencesKey("owner")

    private suspend fun read(): Preferences? = try {
        store.data.first()
    } catch (e: CancellationException) {
        throw e
    } catch (_: IOException) {
        null
    }

    private suspend fun write(change: (MutablePrefsView) -> Unit) {
        try {
            store.edit { change(MutablePrefsView(it)) }
        } catch (e: CancellationException) {
            throw e
        } catch (_: IOException) {
        }
    }

    private class MutablePrefsView(val p: androidx.datastore.preferences.core.MutablePreferences)

    private fun decodeRec(s: String?): Map<String, Long> =
        s.orEmpty().lineSequence().mapNotNull { l ->
            val i = l.indexOf('=')
            val ms = if (i > 0) l.substring(i + 1).toLongOrNull() else null
            if (ms == null) null else l.substring(0, i) to ms
        }.toMap()

    private fun encodeRec(m: Map<String, Long>) = m.entries.joinToString("\n") { "${it.key}=${it.value}" }
    private fun decodeOwn(s: String?): Set<String> = s.orEmpty().lines().filter { it.isNotBlank() }.toSet()

    override suspend fun received() = decodeRec(read()?.get(recKey))
    override suspend fun setReceived(id: String, millis: Long) = write {
        it.p[recKey] = encodeRec(decodeRec(it.p[recKey]) + (id to millis))
    }
    override suspend fun removeReceived(ids: Collection<String>) = write {
        it.p[recKey] = encodeRec(decodeRec(it.p[recKey]) - ids.toSet())
    }
    override suspend fun ownIds() = decodeOwn(read()?.get(ownKey))
    override suspend fun addOwn(id: String) = write { it.p[ownKey] = (decodeOwn(it.p[ownKey]) + id).joinToString("\n") }
    override suspend fun removeOwn(ids: Collection<String>) = write {
        it.p[ownKey] = (decodeOwn(it.p[ownKey]) - ids.toSet()).joinToString("\n")
    }
    override suspend fun owner() = read()?.get(ownerKey)
    override suspend fun setOwner(userId: String) = write { it.p[ownerKey] = userId }
    override suspend fun clear() = write { it.p.clear() }
}
