package com.dumbbo.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import com.dumbbo.domain.moments.Friend
import kotlinx.coroutines.CancellationException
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

class FriendStoreTest {
    private class FakeStore(
        var readFailure: Throwable? = null,
        var writeFailure: Throwable? = null,
    ) : DataStore<Preferences> {
        val state = MutableStateFlow(emptyPreferences())
        private val lock = Mutex()
        override val data: Flow<Preferences> = flow {
            readFailure?.let { throw it }
            emitAll(state)
        }

        override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences =
            lock.withLock {
                val next = transform(state.value)
                writeFailure?.let { throw it }
                state.value = next
                next
            }
    }

    private fun f(id: String, close: Boolean = false) = Friend(id, id.uppercase(), ByteArray(32) { 5 }, close)

    @Test fun emptyStore() = runBlocking {
        val s = DataStoreFriendStore(FakeStore())
        assertEquals(emptyList<Friend>(), s.friends.first())
        assertEquals(emptySet<String>(), s.customIds.first())
    }

    @Test fun addAndRead() = runBlocking {
        val s = DataStoreFriendStore(FakeStore())
        assertTrue(s.add(f("a")))
        assertTrue(s.add(f("b", true)))
        assertEquals(listOf(f("a"), f("b", true)), s.friends.first())
    }

    @Test fun duplicateRejected() = runBlocking {
        val s = DataStoreFriendStore(FakeStore())
        assertTrue(s.add(f("a")))
        assertFalse(s.add(f("a", true)))
        assertEquals(1, s.friends.first().size)
    }

    @Test fun capAtLimit() = runBlocking {
        val s = DataStoreFriendStore(FakeStore())
        for (i in 1..25) assertTrue(s.add(f("f$i")))
        assertFalse(s.add(f("f26")))
        assertEquals(25, s.friends.first().size)
    }

    @Test fun invalidFriendRejected() = runBlocking {
        val s = DataStoreFriendStore(FakeStore())
        assertFalse(s.add(Friend("", "A", ByteArray(32))))
        assertFalse(s.add(Friend("a|b", "A", ByteArray(32) { 5 })))
        assertFalse(s.add(Friend("a", "A", ByteArray(3))))
        assertFalse(s.add(Friend("a", " \u0007 ", ByteArray(32))))
    }

    @Test fun removeAndCustomCleanup() = runBlocking {
        val s = DataStoreFriendStore(FakeStore())
        s.add(f("a")); s.add(f("b"))
        assertTrue(s.setCustom(setOf("a", "b", "ghost")))
        assertEquals(setOf("a", "b"), s.customIds.first())
        assertTrue(s.remove("a"))
        assertEquals(setOf("b"), s.customIds.first())
        assertFalse(s.remove("a"))
        assertEquals(listOf("b"), s.friends.first().map { it.id })
    }

    @Test fun setClose() = runBlocking {
        val s = DataStoreFriendStore(FakeStore())
        s.add(f("a"))
        assertTrue(s.setClose("a", true))
        assertTrue(s.friends.first().single().close)
        assertTrue(s.setClose("a", false))
        assertFalse(s.friends.first().single().close)
        assertFalse(s.setClose("nope", true))
    }

    @Test fun ioFailures() = runBlocking {
        val fake = FakeStore()
        val s = DataStoreFriendStore(fake)
        s.add(f("a"))
        fake.writeFailure = IOException("x")
        assertFalse(s.add(f("b")))
        assertFalse(s.remove("a"))
        assertFalse(s.setClose("a", true))
        assertFalse(s.setCustom(setOf("a")))
        fake.readFailure = IOException("r")
        assertEquals(emptyList<Friend>(), s.friends.first())
        assertEquals(emptySet<String>(), s.customIds.first())
    }

    @Test fun cancellationRethrown() = runBlocking {
        val fake = FakeStore(writeFailure = CancellationException("c"))
        try {
            DataStoreFriendStore(fake).add(f("a"))
            fail()
        } catch (_: CancellationException) {}
    }
}
