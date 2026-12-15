package com.dumbbo.domain.moments

import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.CodingErrorAction
import java.util.zip.CRC32

/**
 * Text friend code: base32 of `version(1) | idLen | id(UTF-8) | key(32) | nickLen | nick(UTF-8) | crc32(4, big-endian)`,
 * shown in groups of 5 separated by `-`. Decoding ignores case, spaces and dashes and never throws.
 */
object FriendCode {
    const val MAX_NICKNAME = 20
    private const val VERSION = 1
    private const val MAX_ID_BYTES = 64
    private const val KEY_BYTES = 32
    private const val MAX_CODE_CHARS = 400

    private val ID_REGEX = Regex("[A-Za-z0-9_-]{1,64}")

    /** Friend/user ids: ASCII letters, digits, `_`, `-`, 1..64 chars. */
    fun isValidId(id: String): Boolean = ID_REGEX.matches(id)

    class Decoded(val userId: String, val publicKey: ByteArray, val nickname: String) {
        /** Never prints the key. */
        override fun toString() = "Decoded(userId=$userId, nickname=$nickname)"
    }

    /** @throws IllegalArgumentException for an empty/oversized id, a key not 32 bytes, or an empty sanitised nickname. */
    fun encode(userId: String, publicKey: ByteArray, nickname: String): String {
        val id = userId.toByteArray(Charsets.UTF_8)
        require(isValidId(userId)) { "bad user id" }
        require(publicKey.size == KEY_BYTES) { "bad key" }
        val nick = sanitizeNickname(nickname).toByteArray(Charsets.UTF_8)
        require(nick.isNotEmpty()) { "empty nickname" }
        val body = ByteBuffer.allocate(1 + 1 + id.size + KEY_BYTES + 1 + nick.size)
            .put(VERSION.toByte()).put(id.size.toByte()).put(id).put(publicKey)
            .put(nick.size.toByte()).put(nick).array()
        val raw = body + crc(body)
        return Base32.encode(raw).chunked(5).joinToString("-")
    }

    fun decode(text: String): Decoded? = try {
        decodeOrNull(text)
    } catch (_: RuntimeException) {
        null
    }

    private fun decodeOrNull(text: String): Decoded? {
        if (text.length > MAX_CODE_CHARS * 2) return null
        val compact = text.filter { !it.isWhitespace() && it != '-' }
        if (compact.isEmpty() || compact.length > MAX_CODE_CHARS) return null
        val raw = Base32.decode(compact) ?: return null
        if (raw.size < 1 + 1 + 1 + KEY_BYTES + 1 + 1 + 4) return null
        val body = raw.copyOf(raw.size - 4)
        if (!crc(body).contentEquals(raw.copyOfRange(raw.size - 4, raw.size))) return null
        if (body[0].toInt() != VERSION) return null
        var p = 1
        val idLen = body[p++].toInt() and 0xFF
        if (idLen == 0 || idLen > MAX_ID_BYTES || p + idLen + KEY_BYTES + 1 > body.size) return null
        val id = strictUtf8(body.copyOfRange(p, p + idLen)) ?: return null
        if (!isValidId(id)) return null
        p += idLen
        val key = body.copyOfRange(p, p + KEY_BYTES)
        p += KEY_BYTES
        if (!MomentCrypto.isValidPublicKey(key)) return null
        val nickLen = body[p++].toInt() and 0xFF
        if (nickLen == 0 || p + nickLen != body.size) return null
        val nick = sanitizeNickname(strictUtf8(body.copyOfRange(p, p + nickLen)) ?: return null)
        if (nick.isEmpty()) return null
        return Decoded(id, key, nick)
    }

    /** Trim, drop control/format/unpaired-surrogate chars, collapse whitespace, cap at [MAX_NICKNAME] code points. */
    fun sanitizeNickname(raw: String): String {
        val sb = StringBuilder()
        var count = 0
        var pendingSpace = false
        var i = 0
        while (i < raw.length && count < MAX_NICKNAME) {
            val cp = raw.codePointAt(i)
            i += Character.charCount(cp)
            when (Character.getType(cp).toByte()) {
                Character.CONTROL, Character.FORMAT, Character.SURROGATE, Character.UNASSIGNED, Character.PRIVATE_USE -> {
                    if (cp == '\t'.code || cp == '\n'.code || cp == '\r'.code) pendingSpace = true
                    continue
                }
            }
            if (Character.isWhitespace(cp) || Character.isSpaceChar(cp)) {
                pendingSpace = true
                continue
            }
            if (pendingSpace && sb.isNotEmpty()) {
                sb.append(' ')
                count++
                if (count >= MAX_NICKNAME) break
            }
            pendingSpace = false
            sb.appendCodePoint(cp)
            count++
        }
        return sb.toString().trim()
    }

    private fun crc(b: ByteArray): ByteArray {
        val v = CRC32().apply { update(b) }.value
        return ByteArray(4) { (v shr (8 * (3 - it))).toByte() }
    }

    private fun strictUtf8(b: ByteArray): String? = try {
        Charsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
            .decode(ByteBuffer.wrap(b)).toString()
    } catch (_: CharacterCodingException) {
        null
    }
}
