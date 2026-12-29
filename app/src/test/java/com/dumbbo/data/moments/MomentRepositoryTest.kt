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
        val auth = FakeAccount(id)
        var received = 0
        val cache by lazy { File(tmp.root, "cache-$nick") }
        val identity = InMemoryIdentityStore()
        val repo by lazy { MomentRepository(backend, auth, friends, identity, meta, cache, { it }, { server.nowMs }, { received += it }) }
    }

    private suspend fun register(u: User) = assertTrue(u.repo.saveProfile(u.nick, u.nick, null, true) is HttpResult.Ok)

    /** x searches y and sends a request, y accepts. */
    private fun link(x: User, y: User) = runBlocking {
        register(x); register(y)
        val found = (x.repo.search(" @${y.nick.uppercase()} ") as HttpResult.Ok).value.single()
        assertEquals(RequestResult.SENT, (x.repo.sendRequest(found.userId) as HttpResult.Ok).value)
        assertEquals(listOf(x.id), (y.repo.incoming() as HttpResult.Ok).value.map { it.userId })
        assertEquals(listOf(y.id), (x.repo.outgoing() as HttpResult.Ok).value.map { it.userId })
        assertTrue(y.repo.accept(x.id) is HttpResult.Ok)
        assertTrue(x.repo.syncFriends() is HttpResult.Ok)
    }

    private val a = User(A, "alice")
    private val b = User(B, "bob")

    @Test fun friendFlowAndRoundTrip() = runBlocking {
        link(a, b)
        assertEquals(listOf("bob"), a.friends.friends.first().map { it.nickname })
        assertEquals(listOf("alice"), b.friends.friends.first().map { it.nickname })
        assertTrue((b.repo.incoming() as HttpResult.Ok).value.isEmpty())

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
        a.repo.post(byteArrayOf(3), byteArrayOf(4), AudienceKind.ALL)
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
        val bad = MomentRepository(a.backend, a.auth, a.friends, InMemoryIdentityStore(), a.meta, a.cache, { null }, { 0L })
        assertEquals(PostOutcome.ImageError, bad.post(byteArrayOf(1), byteArrayOf(2), AudienceKind.ALL))
        val huge = MomentRepository(a.backend, a.auth, a.friends, InMemoryIdentityStore(), a.meta, a.cache, { ByteArray(1_000_000) }, { 0L })
        assertEquals(PostOutcome.ImageError, huge.post(byteArrayOf(1), byteArrayOf(2), AudienceKind.ALL))
    }

    @Test fun offlineRefreshFailsTyped() = runBlocking {
        a.backend.offline = true
        val r = a.repo.refresh() as RefreshOutcome.Failed
        assertSame(HttpResult.NetworkError, r.reason)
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
        val repo = MomentRepository(a.backend, a.auth, a.friends, ident, a.meta, a.cache, { it }, { server.nowMs })
        ident.unavailable = true
        assertTrue(repo.post(byteArrayOf(1), byteArrayOf(2), AudienceKind.ALL) is PostOutcome.Failed)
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

    // ------------------------------------------------------------------ accounts, requests, groups

    private val c = User(C, "carol")

    @Test fun requestsBothWaysAtOnceMakeFriends() = runBlocking {
        register(a); register(b)
        a.repo.sendRequest(B)
        assertEquals(RequestResult.ACCEPTED, (b.repo.sendRequest(A) as HttpResult.Ok).value)
        assertEquals(listOf(A), b.friends.friends.first().map { it.id })
        a.repo.syncFriends()
        assertEquals(listOf(B), a.friends.friends.first().map { it.id })
        assertEquals("bob", a.friends.friends.first().single().username)
    }

    @Test fun acceptAtCapLeavesNoFriend() = runBlocking {
        register(a); register(b)
        a.repo.sendRequest(B)
        repeat(25) { server.friendships += A to "x$it" }
        val r = b.repo.accept(A)
        assertEquals(SocialError.FRIEND_LIMIT, r.socialError())
        assertTrue(b.friends.friends.first().isEmpty())
    }

    @Test fun cancelAndDecline() = runBlocking {
        register(a); register(b)
        a.repo.sendRequest(B); a.repo.cancelRequest(B)
        assertTrue((b.repo.incoming() as HttpResult.Ok).value.isEmpty())
        a.repo.sendRequest(B); b.repo.decline(A)
        assertTrue((a.repo.outgoing() as HttpResult.Ok).value.isEmpty())
    }

    @Test fun syncKeepsCloseAndTakesNewKeys() = runBlocking {
        link(a, b)
        a.friends.setClose(B, true)
        b.identity.reset()
        b.repo.refreshAccount() // publishes the new phone's key
        a.repo.post(byteArrayOf(7), byteArrayOf(8), AudienceKind.CLOSE) as PostOutcome.Sent
        b.repo.refresh()
        assertEquals(1, b.repo.visibleMoments.first().size)
        assertTrue(a.friends.friends.first().single().close)
    }

    @Test fun groupPostReachesNonFriendMembers() = runBlocking {
        link(a, b); link(a, c)
        val gid = (a.repo.createGroup("  Trip ", listOf(B, C)) as HttpResult.Ok).value
        assertEquals("Trip", a.repo.groupList.value.single().name)
        val sent = b.repo.post(byteArrayOf(1), byteArrayOf(2), AudienceKind.ALL, groupId = gid) as PostOutcome.Sent
        assertEquals(setOf(A, B, C), server.recs.map { it.recipient }.toSet()) // a key for every member
        c.repo.refresh()
        val v = c.repo.visibleMoments.first().single()
        assertEquals(sent.momentId, v.moment.id)
        assertEquals("Trip", v.groupName)
        assertEquals("bob", v.senderNickname)
        assertArrayEquals(byteArrayOf(1), v.selfie.readBytes())
        assertEquals(1, c.received)
    }

    @Test fun removedGroupMemberGetsNothingAndLosesTheGroup() = runBlocking {
        link(a, b); link(a, c)
        val gid = (a.repo.createGroup("Trip", listOf(B, C)) as HttpResult.Ok).value
        b.repo.post(byteArrayOf(1), byteArrayOf(2), AudienceKind.ALL, groupId = gid)
        c.repo.refresh()
        assertEquals(1, c.repo.visibleMoments.first().size)
        assertTrue(a.repo.removeMember(gid, C) is HttpResult.Ok)
        server.recs.clear(); server.moments.clear()
        b.repo.post(byteArrayOf(3), byteArrayOf(4), AudienceKind.ALL, groupId = gid)
        assertFalse(server.recs.any { it.recipient == C })
        c.repo.refresh()
        assertTrue(c.repo.visibleMoments.first().isEmpty())
        assertTrue(c.repo.groupList.value.isEmpty())
        assertEquals(PostOutcome.NoRecipients, c.repo.post(byteArrayOf(1), byteArrayOf(2), AudienceKind.ALL, groupId = gid))
    }

    @Test fun groupAdministration() = runBlocking {
        link(a, b); link(a, c)
        val gid = (a.repo.createGroup("Trip", listOf(B)) as HttpResult.Ok).value
        a.repo.addMembers(gid, listOf(C)); a.repo.renameGroup(gid, "Road")
        assertEquals("Road", a.repo.groupList.value.single().name)
        assertEquals(3, a.repo.groupList.value.single().members.size)
        b.repo.leaveGroup(gid)
        assertTrue((b.repo.groups() as HttpResult.Ok).value.isEmpty())
        a.repo.deleteGroup(gid)
        assertTrue(a.repo.groupList.value.isEmpty())
        assertTrue(a.repo.createGroup("  ", listOf(B)) is HttpResult.HttpError)
    }

    @Test fun accountStates() = runBlocking {
        a.auth.session = null
        assertEquals(AccountState.SignedOut, a.repo.refreshAccount())
        assertEquals(AuthOutcome.SignedIn, a.repo.signInEmail(" A@X.io ", "password1"))
        assertEquals("signIn a@x.io", a.auth.calls.last())
        assertEquals(AccountState.NeedsProfile, a.repo.account.value)
        a.repo.saveProfile("Alice", " Alice ", "+91 98765 43210", true)
        val ready = a.repo.account.value as AccountState.Ready
        assertEquals("alice", ready.profile.username); assertEquals("+919876543210", ready.profile.phone); assertEquals(A, ready.profile.userId)
        a.backend.offline = true
        assertTrue(a.repo.refreshAccount() is AccountState.Ready) // cached profile
        a.auth.onSessionLost()
        assertEquals(AccountState.SignedOut, a.repo.account.value)
    }

    @Test fun authInputIsCheckedBeforeTheServer() = runBlocking {
        assertEquals(AuthOutcome.InvalidInput, a.repo.signUpEmail("nope", "password1"))
        assertEquals(AuthOutcome.WeakPassword, a.repo.signUpEmail("a@x.io", "short"))
        assertEquals(AuthOutcome.WeakPassword, a.repo.resetPassword("a@x.io", "1", "short"))
        assertTrue(a.auth.calls.isEmpty())
        assertEquals(AuthOutcome.CodeSent, a.repo.signUpEmail("a@x.io", "password1"))
        assertEquals(AuthOutcome.CodeSent, a.repo.requestPasswordReset("a@x.io"))
    }

    @Test fun authErrorsAreNamed() = runBlocking {
        fun err(code: Int, e: String) { a.auth.result = httpError(code, """{"error_code":"$e"}""") }
        err(400, "invalid_credentials"); assertEquals(AuthOutcome.WrongCredentials, a.repo.signInEmail("a@x.io", "password1"))
        err(400, "email_not_confirmed"); assertEquals(AuthOutcome.EmailNotConfirmed, a.repo.signInEmail("a@x.io", "password1"))
        err(422, "email_exists"); assertEquals(AuthOutcome.EmailTaken, a.repo.signUpEmail("a@x.io", "password1"))
        err(403, "otp_expired"); assertEquals(AuthOutcome.BadCode, a.repo.verifyEmailCode("a@x.io", "000000"))
        err(429, "over_email_send_rate_limit"); assertEquals(AuthOutcome.RateLimited, a.repo.requestPasswordReset("a@x.io"))
        a.auth.result = HttpResult.NetworkError
        assertEquals(AuthOutcome.Failed(HttpResult.NetworkError), a.repo.signInGoogle("t"))
    }

    @Test fun signOutAndAccountSwitchWipeLocalData() = runBlocking {
        link(a, b)
        a.repo.refreshAccount()
        a.repo.post(byteArrayOf(1), byteArrayOf(2), AudienceKind.ALL)
        a.repo.refresh()
        a.repo.signOut()
        assertEquals(AccountState.SignedOut, a.repo.account.value)
        assertTrue(a.friends.friends.first().isEmpty())
        assertFalse(a.cache.exists())
        assertTrue(a.meta.ownIds().isEmpty())
        assertTrue(a.repo.visibleMoments.first().isEmpty())
    }

    @Test fun usernameRules() = runBlocking {
        register(a)
        assertEquals(false, (b.repo.usernameAvailable("ALICE") as HttpResult.Ok).value)
        assertEquals(false, (b.repo.usernameAvailable("a b") as HttpResult.Ok).value)
        assertEquals(SocialError.USERNAME_TAKEN, b.repo.saveProfile("alice", "B", null, true).socialError())
        assertTrue(b.repo.saveProfile("x", "B", null, true) is HttpResult.HttpError)
    }

    @Test fun anotherAccountAfterALostSessionStartsClean() = runBlocking {
        link(a, b)
        a.repo.refreshAccount()
        a.repo.post(byteArrayOf(1), byteArrayOf(2), AudienceKind.ALL)
        a.repo.refresh()
        a.auth.session = Session("A", "R", C, Long.MAX_VALUE / 2)
        a.repo.refreshAccount()
        assertTrue(a.friends.friends.first().isEmpty())
        assertTrue(a.meta.ownIds().isEmpty())
        assertTrue(a.repo.visibleMoments.first().isEmpty())
    }
}
