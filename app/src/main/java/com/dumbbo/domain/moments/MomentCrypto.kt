package com.dumbbo.domain.moments

import java.security.GeneralSecurityException
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.SecureRandom
import java.security.spec.PKCS8EncodedKeySpec
import java.security.spec.X509EncodedKeySpec
import javax.crypto.Cipher
import javax.crypto.KeyAgreement
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/** X25519 key pair as raw 32-byte arrays. [toString] never prints key material. */
class KeyPair32(val publicKey: ByteArray, val privateKey: ByteArray) {
    override fun toString() = "KeyPair32(<redacted>)"
}

/**
 * End-to-end crypto with platform primitives only: AES-256-GCM for photos, ECIES-style key wrapping
 * (ephemeral X25519 -> HKDF-SHA256 -> AES-256-GCM) per recipient. Decrypt/unwrap return null on any failure.
 */
object MomentCrypto {
    private const val KEY = 32
    private const val NONCE = 12
    private const val TAG_BITS = 128
    private val INFO = "dumbbo-moment-v1".toByteArray(Charsets.US_ASCII)
    private val random = SecureRandom()
    private val SPKI_PREFIX = hexBytes("302a300506032b656e032100")
    private val PKCS8_PREFIX = hexBytes("302e020100300506032b656e04220420")

    private fun hexBytes(h: String) = ByteArray(h.length / 2) { h.substring(2 * it, 2 * it + 2).toInt(16).toByte() }

    /** True when [publicKey] is 32 bytes and gives a non-zero shared secret (rejects all-zero and low-order points). */
    fun isValidPublicKey(publicKey: ByteArray): Boolean {
        if (publicKey.size != KEY) return false
        return try {
            x25519(newKeyPair().privateKey, publicKey)
            true
        } catch (_: GeneralSecurityException) {
            false
        } catch (_: RuntimeException) {
            false
        }
    }

    fun newKeyPair(): KeyPair32 {
        val kp = KeyPairGenerator.getInstance("X25519").generateKeyPair()
        val priv = kp.private.encoded
        val pub = kp.public.encoded
        check(priv.size == PKCS8_PREFIX.size + KEY && pub.size == SPKI_PREFIX.size + KEY) { "unexpected X25519 encoding" }
        return KeyPair32(pub.copyOfRange(SPKI_PREFIX.size, pub.size), priv.copyOfRange(PKCS8_PREFIX.size, priv.size))
    }

    fun newContentKey(): ByteArray = ByteArray(KEY).also { random.nextBytes(it) }

    /** @return 12-byte random nonce || ciphertext+tag. @throws IllegalArgumentException when the key is not 32 bytes. */
    fun encrypt(plain: ByteArray, contentKey: ByteArray): ByteArray {
        require(contentKey.size == KEY) { "bad content key" }
        return seal(plain, contentKey)
    }

    fun decrypt(blob: ByteArray, contentKey: ByteArray): ByteArray? = open(blob, contentKey)

    /** @return ephemeral public(32) || nonce(12) || AES-GCM(content key). @throws IllegalArgumentException on bad key sizes. */
    fun wrapKey(contentKey: ByteArray, recipientPublic: ByteArray, context: ByteArray = ByteArray(0)): ByteArray {
        require(contentKey.size == KEY) { "bad content key" }
        require(recipientPublic.size == KEY) { "bad recipient key" }
        val eph = newKeyPair()
        val shared = try {
            x25519(eph.privateKey, recipientPublic)
        } catch (e: GeneralSecurityException) {
            throw IllegalArgumentException("invalid recipient key", e)
        }
        val info = bindInfo(eph.publicKey, recipientPublic, context)
        return eph.publicKey + seal(contentKey, hkdf(shared, info), info)
    }

    fun unwrapKey(wrapped: ByteArray, recipient: KeyPair32, context: ByteArray = ByteArray(0)): ByteArray? {
        if (wrapped.size != KEY + NONCE + KEY + TAG_BITS / 8) return null
        if (recipient.privateKey.size != KEY) return null
        return try {
            val eph = wrapped.copyOfRange(0, KEY)
            val shared = x25519(recipient.privateKey, eph)
            val info = bindInfo(eph, recipient.publicKey, context)
            open(wrapped.copyOfRange(KEY, wrapped.size), hkdf(shared, info), info)?.takeIf { it.size == KEY }
        } catch (_: GeneralSecurityException) {
            null
        } catch (_: RuntimeException) {
            null
        }
    }

    /** Raw X25519 shared secret. Throws GeneralSecurityException (e.g. all-zero result for small-order points). */
    internal fun x25519(privateKey: ByteArray, publicKey: ByteArray): ByteArray {
        if (privateKey.size != KEY || publicKey.size != KEY) throw java.security.InvalidKeyException("bad key size")
        val kf = KeyFactory.getInstance("X25519")
        val priv = kf.generatePrivate(PKCS8EncodedKeySpec(PKCS8_PREFIX + privateKey))
        val u = publicKey.copyOf().also { it[KEY - 1] = (it[KEY - 1].toInt() and 0x7F).toByte() } // RFC 7748: mask top bit
        val pub = kf.generatePublic(X509EncodedKeySpec(SPKI_PREFIX + u))
        val ka = KeyAgreement.getInstance("X25519")
        ka.init(priv)
        ka.doPhase(pub, true)
        val secret = ka.generateSecret()
        var acc = 0
        for (b in secret) acc = acc or b.toInt()
        if (secret.size != KEY || acc == 0) throw java.security.InvalidKeyException("all-zero shared secret")
        return secret
    }

    private fun bindInfo(eph: ByteArray, recipient: ByteArray, context: ByteArray) = INFO + eph + recipient + context

    internal fun publicFromPrivate(privateKey: ByteArray): ByteArray {
        val basePoint = ByteArray(KEY).also { it[0] = 9 }
        return x25519(privateKey, basePoint)
    }

    private fun seal(plain: ByteArray, key: ByteArray, aad: ByteArray? = null): ByteArray {
        val nonce = ByteArray(NONCE).also { random.nextBytes(it) }
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(TAG_BITS, nonce))
        aad?.let { c.updateAAD(it) }
        return nonce + c.doFinal(plain)
    }

    private fun open(blob: ByteArray, key: ByteArray, aad: ByteArray? = null): ByteArray? {
        if (key.size != KEY || blob.size < NONCE + TAG_BITS / 8) return null
        return try {
            val c = Cipher.getInstance("AES/GCM/NoPadding")
            c.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(TAG_BITS, blob.copyOfRange(0, NONCE)))
            aad?.let { c.updateAAD(it) }
            c.doFinal(blob, NONCE, blob.size - NONCE)
        } catch (_: GeneralSecurityException) {
            null
        } catch (_: RuntimeException) {
            null
        }
    }

    /** HKDF-SHA256 (RFC 5869), empty salt, one 32-byte output block. */
    private fun hkdf(ikm: ByteArray, info: ByteArray): ByteArray {
        val extract = Mac.getInstance("HmacSHA256")
        extract.init(SecretKeySpec(ByteArray(32), "HmacSHA256"))
        val prk = extract.doFinal(ikm)
        val expand = Mac.getInstance("HmacSHA256")
        expand.init(SecretKeySpec(prk, "HmacSHA256"))
        expand.update(info)
        expand.update(1)
        return expand.doFinal()
    }
}
