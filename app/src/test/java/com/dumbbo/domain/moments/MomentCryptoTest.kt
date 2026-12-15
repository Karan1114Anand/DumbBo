package com.dumbbo.domain.moments

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MomentCryptoTest {
    private fun rnd(n: Int) = ByteArray(n).also { java.security.SecureRandom().nextBytes(it) }

    @Test fun keyPairSizes() {
        val k = MomentCrypto.newKeyPair()
        assertEquals(32, k.publicKey.size)
        assertEquals(32, k.privateKey.size)
        assertEquals(32, MomentCrypto.newContentKey().size)
        assertFalse(k.toString().contains(k.privateKey[0].toString() + ","))
    }

    @Test fun roundTripSizes() {
        val key = MomentCrypto.newContentKey()
        for (n in listOf(0, 1, 5 * 1024 * 1024)) {
            val p = rnd(n)
            val blob = MomentCrypto.encrypt(p, key)
            assertEquals(n + 12 + 16, blob.size)
            assertArrayEquals(p, MomentCrypto.decrypt(blob, key))
        }
    }

    @Test fun sameDataDiffers() {
        val key = MomentCrypto.newContentKey()
        val p = rnd(100)
        assertFalse(MomentCrypto.encrypt(p, key).contentEquals(MomentCrypto.encrypt(p, key)))
    }

    @Test fun tamperTruncatedWrongKey() {
        val key = MomentCrypto.newContentKey()
        val blob = MomentCrypto.encrypt(rnd(200), key)
        for (i in listOf(0, 11, 12, 50, blob.size - 1)) {
            val t = blob.copyOf(); t[i] = (t[i].toInt() xor 1).toByte()
            assertNull("byte $i", MomentCrypto.decrypt(t, key))
        }
        assertNull(MomentCrypto.decrypt(blob.copyOf(blob.size - 1), key))
        assertNull(MomentCrypto.decrypt(blob.copyOf(5), key))
        assertNull(MomentCrypto.decrypt(ByteArray(0), key))
        assertNull(MomentCrypto.decrypt(blob, MomentCrypto.newContentKey()))
        assertNull(MomentCrypto.decrypt(blob, ByteArray(5)))
    }

    @Test fun wrapForThreeRecipients() {
        val ck = MomentCrypto.newContentKey()
        val rs = List(4) { MomentCrypto.newKeyPair() }
        val wrapped = rs.take(3).map { MomentCrypto.wrapKey(ck, it.publicKey) }
        for (i in 0 until 3) {
            assertEquals(92, wrapped[i].size)
            assertArrayEquals(ck, MomentCrypto.unwrapKey(wrapped[i], rs[i]))
        }
        for (w in wrapped) assertNull(MomentCrypto.unwrapKey(w, rs[3]))
        assertNull(MomentCrypto.unwrapKey(wrapped[0], rs[1]))
    }

    @Test fun wrapDiffersEachTime() {
        val ck = MomentCrypto.newContentKey()
        val r = MomentCrypto.newKeyPair()
        assertFalse(MomentCrypto.wrapKey(ck, r.publicKey).contentEquals(MomentCrypto.wrapKey(ck, r.publicKey)))
    }

    @Test fun wrapBadPublicKeyThrows() {
        val ck = MomentCrypto.newContentKey()
        for (n in listOf(0, 31, 33)) {
            try { MomentCrypto.wrapKey(ck, ByteArray(n)); throw AssertionError("no throw") }
            catch (_: IllegalArgumentException) {}
        }
        try { MomentCrypto.wrapKey(ByteArray(5), MomentCrypto.newKeyPair().publicKey); throw AssertionError() }
        catch (_: IllegalArgumentException) {}
    }

    @Test fun unwrapGarbageNull() {
        val r = MomentCrypto.newKeyPair()
        assertNull(MomentCrypto.unwrapKey(ByteArray(0), r))
        assertNull(MomentCrypto.unwrapKey(ByteArray(92), r))
        assertNull(MomentCrypto.unwrapKey(rnd(92), r))
        assertNull(MomentCrypto.unwrapKey(rnd(500), r))
        val w = MomentCrypto.wrapKey(MomentCrypto.newContentKey(), r.publicKey)
        assertNull(MomentCrypto.unwrapKey(w.copyOf(91), r))
        assertNotNull(MomentCrypto.unwrapKey(w, r))
        assertNull(MomentCrypto.unwrapKey(w, KeyPair32(ByteArray(3), ByteArray(3))))
    }

    @Test fun x25519KnownAnswer() {
        // RFC 7748 section 6.1
        fun h(s: String) = s.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
        val aPriv = h("77076d0a7318a57d3c16c17251b26645df4c2f87ebc0992ab177fba51db92c2a")
        val aPub = h("8520f0098930a754748b7ddcb43ef75a0dbf3a0d26381af4eba4a98eaa9b4e6a")
        val bPriv = h("5dab087e624a8a4b79e17f8b83800ee66f3bb1292618b6fd1c2f8b27ff88e0eb")
        val bPub = h("de9edb7d7b7dc1b4d35b61c2ece435373f8343c85b78674dadfc7e146f882b4f")
        val shared = h("4a5d9d5ba4ce2de1728e3bf480350f25e07e21c947d19e3376f09b3c1e161742")
        assertArrayEquals(shared, MomentCrypto.x25519(aPriv, bPub))
        assertArrayEquals(shared, MomentCrypto.x25519(bPriv, aPub))
        assertArrayEquals(aPub, MomentCrypto.publicFromPrivate(aPriv))
    }

    @Test fun contextBinding() {
        val ck = MomentCrypto.newContentKey()
        val r = MomentCrypto.newKeyPair()
        val w = MomentCrypto.wrapKey(ck, r.publicKey, "m1|s1".toByteArray())
        assertArrayEquals(ck, MomentCrypto.unwrapKey(w, r, "m1|s1".toByteArray()))
        assertNull(MomentCrypto.unwrapKey(w, r, "m2|s1".toByteArray()))
        assertNull(MomentCrypto.unwrapKey(w, r))
    }

    @Test fun zeroAndLowOrderKeysRejected() {
        val ck = MomentCrypto.newContentKey()
        val low = ByteArray(32).also { it[0] = 1 }
        for (k in listOf(ByteArray(32), low)) {
            assertFalse(MomentCrypto.isValidPublicKey(k))
            try { MomentCrypto.wrapKey(ck, k); throw AssertionError("no throw") } catch (_: IllegalArgumentException) {}
        }
        val r = MomentCrypto.newKeyPair()
        val w = MomentCrypto.wrapKey(ck, r.publicKey)
        assertNull(MomentCrypto.unwrapKey(ByteArray(32) + w.copyOfRange(32, w.size), r))
        assertTrue(MomentCrypto.isValidPublicKey(r.publicKey))
    }
}
