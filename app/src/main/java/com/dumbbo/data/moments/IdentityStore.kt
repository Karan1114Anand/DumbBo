package com.dumbbo.data.moments

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import com.dumbbo.domain.moments.KeyPair32
import com.dumbbo.domain.moments.MomentCrypto
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

sealed interface IdentityResult {
    class Ready(val pair: KeyPair32) : IdentityResult {
        override fun toString() = "Ready(<redacted>)"
    }

    /** The stored identity cannot be read right now (Keystore error, corrupt file). It is NEVER regenerated implicitly. */
    data object Unavailable : IdentityResult
}

/** Our long-lived X25519 identity. Created only on first run; replaced only by an explicit [reset]. */
interface IdentityStore {
    suspend fun identity(): IdentityResult

    /** Explicit identity reset: forgets the key pair so the next [identity] creates a new one. */
    suspend fun reset()
}

suspend fun IdentityStore.keyPairOrNull(): KeyPair32? = (identity() as? IdentityResult.Ready)?.pair

class InMemoryIdentityStore(private var pair: KeyPair32? = MomentCrypto.newKeyPair()) : IdentityStore {
    var unavailable = false
    override suspend fun identity(): IdentityResult =
        if (unavailable) IdentityResult.Unavailable else IdentityResult.Ready(pair ?: MomentCrypto.newKeyPair().also { pair = it })
    override suspend fun reset() { pair = null }
}

/**
 * Private key encrypted with a non-exportable Android Keystore AES-GCM key, stored in the app-private [file]
 * (`moments_identity`): `nonce(12) | AES-GCM(private(32) | public(32))`.
 */
class KeystoreIdentityStore(
    private val file: File,
    private val alias: String = "dumbbo_moments_identity",
) : IdentityStore {
    private val lock = Mutex()
    private var cached: KeyPair32? = null

    override suspend fun identity(): IdentityResult = lock.withLock {
        cached?.let { return@withLock IdentityResult.Ready(it) }
        withContext(Dispatchers.IO) {
            try {
                // Only a missing file means "first run". An existing file that cannot be read stays untouched.
                val pair = if (file.exists()) load() else create()
                if (pair == null) IdentityResult.Unavailable else IdentityResult.Ready(pair).also { cached = pair }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) { // GeneralSecurityException, ProviderException, IOException ...
                IdentityResult.Unavailable
            }
        }
    }

    override suspend fun reset() {
        lock.withLock {
            withContext(Dispatchers.IO) {
                cached = null
                file.delete()
                runCatching { KeyStore.getInstance("AndroidKeyStore").apply { load(null) }.deleteEntry(alias) }
            }
        }
    }

    private fun secretKey(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(alias, null) as? SecretKey)?.let { return it }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(
            KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        return gen.generateKey()
    }

    /** Null when the file is malformed; throws on Keystore/decrypt errors. Never writes. */
    private fun load(): KeyPair32? {
        val raw = file.readBytes()
        if (raw.size < 12 + 64 + 16) return null
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE, secretKey(), GCMParameterSpec(128, raw.copyOfRange(0, 12)))
        val plain = c.doFinal(raw, 12, raw.size - 12)
        return if (plain.size != 64) null else KeyPair32(plain.copyOfRange(32, 64), plain.copyOfRange(0, 32))
    }

    private fun create(): KeyPair32 {
        val pair = MomentCrypto.newKeyPair()
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, secretKey())
        val ct = c.doFinal(pair.privateKey + pair.publicKey)
        val tmp = File(file.parentFile, file.name + ".tmp")
        tmp.writeBytes(c.iv + ct)
        if (!tmp.renameTo(file)) throw IOException("cannot store identity")
        return pair
    }
}
