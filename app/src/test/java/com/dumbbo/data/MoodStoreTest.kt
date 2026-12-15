package com.dumbbo.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import com.dumbbo.domain.CheckIn
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.IOException

class MoodStoreTest {
    private class FakeStore(
        var readFailure: Throwable? = null,
        var writeFailure: Throwable? = null,
        private val slow: Boolean = false,
    ) : DataStore<Preferences> {
        val state = MutableStateFlow(emptyPreferences())
        private val lock = Mutex()
        var writes = 0
        override val data: Flow<Preferences> = flow {
            readFailure?.let { throw it }
            emitAll(state)
        }

        override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences =
            lock.withLock {
                val next = transform(state.value)
                if (slow) delay(20)
                writeFailure?.let { throw it }
                writes++
                state.value = next
                next
            }
    }

    private fun ci(t: Long, vararg w: String) = CheckIn(t, w.toList())

    @Test fun emptyStoreIsEmptyList() = runBlocking {
        assertEquals(emptyList<CheckIn>(), DataStoreMoodStore(FakeStore()).checkIns.first())
    }

    @Test fun addThenReadBackSorted() = runBlocking {
        val s = DataStoreMoodStore(FakeStore())
        assertTrue(s.add(ci(2000, "sad")))
        assertTrue(s.add(ci(1000, "happy", "calm")))
        assertEquals(listOf(ci(1000, "happy", "calm"), ci(2000, "sad")), s.checkIns.first())
    }

    @Test fun zeroWordsRejectedWithoutWriting() = runBlocking {
        val f = FakeStore()
        val s = DataStoreMoodStore(f)
        assertFalse(s.add(ci(1000)))
        assertFalse(s.add(ci(1000, "bogus")))
        assertFalse(s.add(ci(-1, "happy")))
        assertEquals(0, f.writes)
        assertEquals(emptyList<CheckIn>(), s.checkIns.first())
    }

    @Test fun sameTimeReplaces() = runBlocking {
        val s = DataStoreMoodStore(FakeStore())
        s.add(ci(1000, "happy"))
        s.add(ci(1000, "sad"))
        assertEquals(listOf(ci(1000, "sad")), s.checkIns.first())
    }

    @Test fun pruneRemovesOlder() = runBlocking {
        val s = DataStoreMoodStore(FakeStore())
        s.add(ci(1000, "happy"))
        s.add(ci(2000, "sad"))
        s.add(ci(3000, "calm"))
        assertTrue(s.prune(2000))
        assertEquals(listOf(ci(2000, "sad"), ci(3000, "calm")), s.checkIns.first())
        assertTrue(s.prune(10_000))
        assertEquals(emptyList<CheckIn>(), s.checkIns.first())
    }

    @Test fun corruptStoredTextReadsAsEmptyAndRecovers() = runBlocking {
        val f = FakeStore()
        val s = DataStoreMoodStore(f)
        f.updateData { p ->
            p.toMutablePreferences().also { it[stringPreferencesKey("checkins")] = "\u0000\u0001|||%%\nx|y" }
        }
        assertEquals(emptyList<CheckIn>(), s.checkIns.first())
        assertTrue(s.add(ci(5, "okay")))
        assertEquals(listOf(ci(5, "okay")), s.checkIns.first())
    }

    @Test fun interleavedAddsBothSurvive() = runBlocking {
        val s = DataStoreMoodStore(FakeStore(slow = true))
        listOf(async { s.add(ci(1, "happy")) }, async { s.add(ci(2, "sad")) }).awaitAll()
        assertEquals(listOf(1L, 2L), s.checkIns.first().map { it.epochMillis })
    }

    @Test fun readIoExceptionEmitsEmpty() = runBlocking {
        val s = DataStoreMoodStore(FakeStore(readFailure = IOException("x")))
        assertEquals(emptyList<CheckIn>(), s.checkIns.first())
    }

    @Test fun writeIoExceptionReturnsFalse() = runBlocking {
        val s = DataStoreMoodStore(FakeStore(writeFailure = IOException("x")))
        assertFalse(s.add(ci(1, "happy")))
        assertFalse(s.prune(5))
    }

    @Test fun cancellationIsRethrown() = runBlocking {
        val s = DataStoreMoodStore(FakeStore(writeFailure = CancellationException("c")))
        try {
            s.add(ci(1, "happy"))
            fail("expected CancellationException")
        } catch (_: CancellationException) {
        }
        try {
            s.prune(5)
            fail("expected CancellationException")
        } catch (_: CancellationException) {
        }
    }

    @Test fun fiveThousandEntriesThroughStore() = runBlocking {
        val s = DataStoreMoodStore(FakeStore())
        for (i in 0 until 5000) s.add(ci(1_000L + i, "okay"))
        assertEquals(5000, s.checkIns.first().size)
    }
}
