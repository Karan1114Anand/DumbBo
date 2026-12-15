package com.dumbbo.data.moments

import com.dumbbo.domain.moments.AudienceKind
import com.dumbbo.domain.moments.FriendCode
import com.dumbbo.domain.moments.MomentVisibility
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class MomentRepositoryTest {
    @get:Rule val tmp = TemporaryFolder()

    private val server = FakeServer()
    private val A = "aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa"
    private val B = "bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb"
    private val C = "cccccccc-cccc-4ccc-8ccc-cccccccccccc"

    private inner class User(val id: String, val nick: String) {
        val backend = FakeBackend(server, id)
        val friends = InMemoryFriendStore()
        val meta = InMemoryMomentMetaStore()
        val cache by lazy { File(tmp.root, "cache-$nick") }
        val repo by lazy { MomentRepository(backend, friends, InMemoryIdentityStore(), meta, cache, { it }, { server.nowMs }) }
    }

    /** x adds y by code, y accepts. */
    private fun link(x: User, y: User) = runBlocking {
        x.repo.ensureProfile(x.nick); y.repo.ensureProfile(y.nick)
        assertEquals(AddOutcome.Added, x.repo.addFromCode(y.repo.myCode(y.nick)!!))
        val req = (y.repo.pendingRequests() as HttpResult.Ok).value
        assertEquals(listOf(x.id), req.map { it.userId })
        assertEquals(AddOutcome.Added, y.repo.accept(x.id))
    }

    private val a = User(A, "alice")
    private val b = User(B, "bob")

    @Test fun friendFlowAndRoundTrip() = runBlocking {
        link(a, b)
        assertEquals(listOf("bob"), a.friends.friends.first().map { it.nickname })
        assertEquals(listOf("alice"), b.friends.friends.first().map { it.nickname })
        assertTrue((b.repo.pendingRequests() as HttpResult.Ok).value.isEmpty())

        val sent = a.repo.post(byteArrayOf(1, 2, 3), byteArrayOf(4, 5), AudienceKind.ALL) as PostOutcome.Sent
        // The server only ever holds ciphertext.
        assertTrue(server.blobs.values.none { it.contentEquals(byteArrayOf(1, 2, 3)) })
        assertEquals(setOf(A, B), server.recs.map { it.recipient }.toSet())

        val r = b.repo.refresh() as RefreshOutcome.Refreshed
        assertEquals(listOf(sent.momentId), r.newlyReceived.map { it.moment.id })
        assertEquals("alice", r.newlyReceived[0].senderNickname)
        val v = b.repo.visibleMoments.first().single()
        assertArrayEquals(byteArrayOf(1, 2, 3), v.selfie.readBytes())
        assertArrayEquals(byteArrayOf(4, 5), v.rear.readBytes())
        assertEquals(A, v.moment.senderId)
        assertNull(v.moment.seenAtMillis)

        // The sender also sees her own moment (self row).
        val own = a.repo.refresh() as RefreshOutcome.Refreshed
        assertTrue(own.newlyReceived.isEmpty())
        assertEquals(1, a.repo.visibleMoments.first().size)
    }

    @Test fun refreshIsIdempotentAndDoesNotRedownload() = runBlocking {
        link(a, b)
        a.repo.post(byteArrayOf(1), byteArrayOf(2), AudienceKind.ALL)
        b.repo.refresh()
        val dl = server.downloads.size
        val again = b.repo.refresh() as RefreshOutcome.Refreshed
        assertTrue(again.newlyReceived.isEmpty())
        assertEquals(dl, server.downloads.size)
        assertEquals(1, b.repo.visibleMoments.first().size)
    }

    @Test fun markSeenThenSeenRule() = runBlocking {
        link(a, b)
        val id = (a.repo.post(byteArrayOf(1), byteArrayOf(2), AudienceKind.ALL) as PostOutcome.Sent).momentId
        b.repo.refresh()
        assertTrue(b.repo.markSeen(id) is HttpResult.Ok)
        assertNotNull(b.repo.visibleMoments.first().single().moment.seenAtMillis)
        // After 24h from creation a seen Moment is gone and its cache purged.
        server.nowMs += MomentVisibility.SEEN_TTL_MILLIS + 1
        b.repo.refresh()
        assertTrue(b.repo.visibleMoments.first().isEmpty())
        assertFalse(File(b.cache, id).exists())
    }

    @Test fun supersedeRuleEndToEnd() = runBlocking {
        link(a, b)
        val first = (a.repo.post(byteArrayOf(1), byteArrayOf(1), AudienceKind.ALL) as PostOutcome.Sent).momentId
        b.repo.refresh(); b.repo.markSeen(first)
        server.nowMs += 1000
        val second = (a.repo.post(byteArrayOf(2), byteArrayOf(2), AudienceKind.ALL) as PostOutcome.Sent).momentId
        server.nowMs += 1000
        b.repo.refresh()
        // The seen one is superseded by a newer one from the same sender.
        assertEquals(listOf(second), b.repo.visibleMoments.first().map { it.moment.id })
        assertFalse(File(b.cache, first).exists())
    }

    @Test fun unsendAllPurgesRecipientCopy() = runBlocking {
        link(a, b)
        val id = (a.repo.post(byteArrayOf(1), byteArrayOf(2), AudienceKind.ALL) as PostOutcome.Sent).momentId
        b.repo.refresh(); a.repo.refresh()
        assertTrue(File(b.cache, id).exists())
        assertTrue(a.repo.unsend(id) is HttpResult.Ok)
        assertTrue(a.repo.visibleMoments.first().isEmpty())
        assertFalse(File(a.cache, id).exists())
        assertTrue(server.blobs.isEmpty())
        b.repo.refresh()
        assertTrue(b.repo.visibleMoments.first().isEmpty())
        assertFalse(File(b.cache, id).exists())
    }

    @Test fun recipientFriendsExcludesSelfAndUnsent() = runBlocking {
        val c = User(C, "carol")
        link(a, b); link(a, c)
        val id = (a.repo.post(byteArrayOf(1), byteArrayOf(2), AudienceKind.ALL) as PostOutcome.Sent).momentId
        assertEquals(setOf(B, C), (a.repo.recipientFriends(id) as HttpResult.Ok).value.map { it.id }.toSet())
        a.repo.unsend(id, setOf(B))
        assertEquals(listOf(C), (a.repo.recipientFriends(id) as HttpResult.Ok).value.map { it.id })
        a.backend.offline = true
        assertTrue(a.repo.recipientFriends(id) is HttpResult.NetworkError)
    }

    @Test fun unsendForOneFriendOnly() = runBlocking {
        val c = User(C, "carol")
        link(a, b); link(a, c)
        val id = (a.repo.post(byteArrayOf(1), byteArrayOf(2), AudienceKind.ALL) as PostOutcome.Sent).momentId
        assertTrue(a.repo.unsend(id, setOf(B)) is HttpResult.Ok)
        b.repo.refresh(); c.repo.refresh()
        assertTrue(b.repo.visibleMoments.first().isEmpty())
        assertEquals(1, c.repo.visibleMoments.first().size)
    }

    @Test fun removedFriendNoMoreFetchAndCachePurged() = runBlocking {
        link(a, b)
        a.repo.post(byteArrayOf(1), byteArrayOf(2), AudienceKind.ALL)
        b.repo.refresh()
        assertEquals(1, b.repo.visibleMoments.first().size)
        b.repo.remove(A)
        val dl = server.downloads.size
        a.repo.post(byteArrayOf(3), byteArrayOf(4), AudienceKind.ALL) // a's friendship row to b is gone server-side too in reality
        b.repo.refresh()
        assertTrue(b.repo.visibleMoments.first().isEmpty())
        assertEquals(dl, server.downloads.size)
        assertEquals(0, b.cache.listFiles()?.size ?: 0)
    }

    @Test fun undecryptableMomentIsSkipped() = runBlocking {
        link(a, b)
        val good = (a.repo.post(byteArrayOf(1), byteArrayOf(2), AudienceKind.ALL) as PostOutcome.Sent).momentId
        val bad = (a.repo.post(byteArrayOf(9), byteArrayOf(9), AudienceKind.ALL) as PostOutcome.Sent).momentId
        server.blobs["$A/$bad/rear.bin"] = ByteArray(40) { 7 } // corrupt ciphertext
        server.recs.first { it.momentId == bad && it.recipient == B }.let {
            server.recs[server.recs.indexOf(it)] = FakeServer.Rec(bad, B, "!!notbase64!!")
        }
        val r = b.repo.refresh() as RefreshOutcome.Refreshed
        assertEquals(listOf(good), r.newlyReceived.map { it.moment.id })
        assertEquals(listOf(good), b.repo.visibleMoments.first().map { it.moment.id })
    }

    @Test fun wrapIsBoundToMomentAndSender() = runBlocking {
        link(a, b)
        val x = (a.repo.post(byteArrayOf(1), byteArrayOf(2), AudienceKind.ALL) as PostOutcome.Sent).momentId
        val y = (a.repo.post(byteArrayOf(5), byteArrayOf(6), AudienceKind.ALL) as PostOutcome.Sent).momentId
        // Swap wrapped keys between two moments: the context binding must reject both.
        val rx = server.recs.first { it.momentId == x && it.recipient == B }
        val ry = server.recs.first { it.momentId == y && it.recipient == B }
        server.recs[server.recs.indexOf(rx)] = FakeServer.Rec(x, B, ry.wrapped)
        server.recs[server.recs.indexOf(ry)] = FakeServer.Rec(y, B, rx.wrapped)
        b.repo.refresh()
        assertTrue(b.repo.visibleMoments.first().isEmpty())
    }

    @Test fun postWithEmptyAudienceRefused() = runBlocking {
        assertEquals(PostOutcome.NoRecipients, a.repo.post(byteArrayOf(1), byteArrayOf(2), AudienceKind.ALL))
        link(a, b)
        assertEquals(PostOutcome.NoRecipients, a.repo.post(byteArrayOf(1), byteArrayOf(2), AudienceKind.CLOSE))
        assertTrue(server.moments.isEmpty())
    }

    @Test fun postFailureAndImageErrors() = runBlocking {
        link(a, b)
        server.failUpload = true
        assertTrue(a.repo.post(byteArrayOf(1), byteArrayOf(2), AudienceKind.ALL) is PostOutcome.Failed)
        server.failUpload = false
        val bad = MomentRepository(a.backend, a.friends, InMemoryIdentityStore(), a.meta, a.cache, { null }, { 0L })
        assertEquals(PostOutcome.ImageError, bad.post(byteArrayOf(1), byteArrayOf(2), AudienceKind.ALL))
        val huge = MomentRepository(a.backend, a.friends, InMemoryIdentityStore(), a.meta, a.cache, { ByteArray(1_000_000) }, { 0L })
        assertEquals(PostOutcome.ImageError, huge.post(byteArrayOf(1), byteArrayOf(2), AudienceKind.ALL))
    }

    @Test fun offlineRefreshFailsTyped() = runBlocking {
        a.backend.offline = true
        val r = a.repo.refresh() as RefreshOutcome.Failed
        assertSame(HttpResult.NetworkError, r.reason)
    }

    @Test fun addFromCodeEdgeCases() = runBlocking {
        a.repo.ensureProfile("alice")
        assertEquals(AddOutcome.InvalidCode, a.repo.addFromCode("garbage"))
        assertEquals(AddOutcome.IsMe, a.repo.addFromCode(a.repo.myCode("alice")!!))
        b.repo.ensureProfile("bob")
        b.backend.offline = false
        a.backend.offline = true
        val code = b.repo.myCode("bob")!!
        assertTrue(a.repo.addFromCode(code) is AddOutcome.RequestFailed)
        assertTrue(a.friends.friends.first().isEmpty()) // reverted
        a.backend.offline = false
        assertEquals(AddOutcome.Added, a.repo.addFromCode(code))
        assertEquals(AddOutcome.Added, a.repo.addFromCode(code)) // 409 tolerated
        assertEquals(1, a.friends.friends.first().size)
    }

    @Test fun pendingRequestsDropsBadKeys() = runBlocking {
        server.profiles[C] = "Evil" to "AAAA"
        server.friendships += C to A
        assertTrue((a.repo.pendingRequests() as HttpResult.Ok).value.isEmpty())
    }

    @Test fun ownExpiredObjectsDeleted() = runBlocking {
        link(a, b)
        val id = (a.repo.post(byteArrayOf(1), byteArrayOf(2), AudienceKind.ALL) as PostOutcome.Sent).momentId
        // Server-side cleanup removed the row but not the blobs.
        server.moments.remove(id); server.recs.removeAll { it.momentId == id }
        assertTrue(server.blobs.isNotEmpty())
        a.repo.refresh()
        assertTrue(server.blobs.isEmpty())
        assertTrue(a.meta.ownIds().isEmpty())
    }

    @Test fun codeUsesSanitizedNickname() = runBlocking {
        assertEquals("alice", FriendCode.decode(a.repo.myCode("alice")!!)!!.nickname)
    }

    @Test fun invisibleMomentsAreNeverDownloaded() = runBlocking {
        link(a, b)
        a.repo.post(byteArrayOf(1), byteArrayOf(2), AudienceKind.ALL)
        server.nowMs += MomentVisibility.UNSEEN_TTL_MILLIS + 1 // server cron has not run yet
        val r = b.repo.refresh() as RefreshOutcome.Refreshed
        assertTrue(r.newlyReceived.isEmpty())
        assertTrue(server.downloads.isEmpty())
        assertEquals(0, b.cache.listFiles()?.size ?: 0)
        // Seen + superseded is not fetched either.
        server.nowMs += 1
        val c1 = (a.repo.post(byteArrayOf(3), byteArrayOf(3), AudienceKind.ALL) as PostOutcome.Sent).momentId
        server.recs.filter { it.recipient == B && it.momentId == c1 }.forEach { it.seenMs = server.nowMs }
        server.nowMs += 10
        a.repo.post(byteArrayOf(4), byteArrayOf(4), AudienceKind.ALL)
        server.downloads.clear()
        b.repo.refresh()
        assertTrue(server.downloads.none { it.startsWith(c1) })
    }

    @Test fun ownBlobsKeptWhileRowExistsEvenIfSeenOrSuperseded() = runBlocking {
        link(a, b)
        val first = (a.repo.post(byteArrayOf(1), byteArrayOf(2), AudienceKind.ALL) as PostOutcome.Sent).momentId
        a.repo.refresh(); a.repo.markSeen(first)
        server.nowMs += 10
        a.repo.post(byteArrayOf(3), byteArrayOf(4), AudienceKind.ALL)
        server.nowMs += MomentVisibility.SEEN_TTL_MILLIS + 1 // own copy would be "expired" locally
        a.repo.refresh()
        assertTrue(server.blobs.containsKey("$A/$first/selfie.bin"))
        assertTrue(a.meta.ownIds().contains(first))
    }

    @Test fun refreshDoesNotBlockMarkSeen() = runBlocking {
        link(a, b)
        val id = (a.repo.post(byteArrayOf(1), byteArrayOf(2), AudienceKind.ALL) as PostOutcome.Sent).momentId
        val gate = kotlinx.coroutines.CompletableDeferred<Unit>()
        b.backend.downloadGate = gate
        val job = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Default).async { b.repo.refresh() }
        b.backend.downloadStarted.await()
        val r = kotlinx.coroutines.withTimeout(5_000) { b.repo.markSeen(id) }
        assertTrue(r is HttpResult.Ok)
        gate.complete(Unit)
        assertTrue(job.await() is RefreshOutcome.Refreshed)
        assertNotNull(b.repo.visibleMoments.first().single().moment.seenAtMillis) // the racing seen survived
    }

    @Test fun unavailableIdentityIsNotRegeneratedAndNothingIsSent() = runBlocking {
        link(a, b)
        val ident = InMemoryIdentityStore()
        val repo = MomentRepository(a.backend, a.friends, ident, a.meta, a.cache, { it }, { server.nowMs })
        ident.unavailable = true
        assertTrue(repo.post(byteArrayOf(1), byteArrayOf(2), AudienceKind.ALL) is PostOutcome.Failed)
        assertNull(repo.myCode("alice"))
        assertTrue(server.moments.isEmpty())
    }

    @Test fun resetIdentityClearsEverything() = runBlocking {
        link(a, b)
        a.repo.post(byteArrayOf(1), byteArrayOf(2), AudienceKind.ALL)
        a.repo.refresh()
        assertTrue(a.repo.resetIdentity())
        assertEquals(1, a.backend.resets)
        assertTrue(a.friends.friends.first().isEmpty())
        assertTrue(a.meta.ownIds().isEmpty() && a.meta.received().isEmpty())
        assertFalse(a.cache.exists())
        assertTrue(a.repo.visibleMoments.first().isEmpty())
    }
}
