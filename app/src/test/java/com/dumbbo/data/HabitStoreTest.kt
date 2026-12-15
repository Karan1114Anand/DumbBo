package com.dumbbo.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import com.dumbbo.domain.Habit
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

class HabitStoreTest {
    /** In-memory DataStore: serialized updates, like the real one. */
    private class FakeStore(
        var readFailure: Throwable? = null,
        var writeFailure: Throwable? = null,
        private val slow: Boolean = false,
    ) : DataStore<Preferences> {
        private val state = MutableStateFlow(emptyPreferences())
        private val lock = Mutex()
        override val data: Flow<Preferences> = flow {
            readFailure?.let { throw it }
            emitAll(state)
        }

        override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences =
            lock.withLock {
                val cur = state.value
                val next = transform(cur)
                if (slow) delay(20)
                writeFailure?.let { throw it }
                state.value = next
                next
            }
    }

    private fun h(id: String) = Habit(id, "N$id", setOf(1L))

    @Test fun saveThenReadBack() = runBlocking {
        val s = DataStoreHabitStore(FakeStore())
        assertTrue(s.save(listOf(h("a"), h("b"))))
        assertEquals(listOf(h("a"), h("b")), s.habits.first())
    }

    @Test fun emptyStoreIsEmptyList() = runBlocking {
        assertEquals(emptyList<Habit>(), DataStoreHabitStore(FakeStore()).habits.first())
    }

    @Test fun interleavedUpdatesBothSurvive() = runBlocking {
        val s = DataStoreHabitStore(FakeStore(slow = true))
        listOf(
            async { s.update { it + h("a") } },
            async { s.update { it + h("b") } },
        ).awaitAll()
        assertEquals(setOf("a", "b"), s.habits.first().map { it.id }.toSet())
    }

    @Test fun readIoExceptionEmitsEmpty() = runBlocking {
        val s = DataStoreHabitStore(FakeStore(readFailure = IOException("x")))
        assertEquals(emptyList<Habit>(), s.habits.first())
    }

    @Test fun writeIoExceptionReturnsFalse() = runBlocking {
        val s = DataStoreHabitStore(FakeStore(writeFailure = IOException("x")))
        assertFalse(s.save(listOf(h("a"))))
        assertFalse(s.update { it + h("a") })
    }

    @Test fun cancellationIsRethrown() = runBlocking {
        val s = DataStoreHabitStore(FakeStore(writeFailure = CancellationException("c")))
        try {
            s.save(listOf(h("a")))
            fail("expected CancellationException")
        } catch (_: CancellationException) {
        }
        try {
            s.update { it + h("a") }
            fail("expected CancellationException")
        } catch (_: CancellationException) {
        }
    }
}
