package com.dumbbo.domain.moments

/**
 * Text format for the friend list. First line `v1`, then `F|id|nickname|keyHex|close` lines and an optional
 * `C|id,id,...` line (custom audience). `%`, `|`, `,`, `\n`, `\r` are percent-escaped in fields. Decoding never
 * throws: corrupt lines are skipped, duplicate ids keep the first, at most [MAX_FRIENDS] are kept, and custom ids
 * are reduced to existing friends.
 */
object FriendCodec {
    const val MAX_FRIENDS = Audience.MAX_FRIENDS
    private const val HEADER = "v1"
    private const val SEP = '|'
    private val ESCAPED = setOf('%', SEP, ',', '\n', '\r')
    private val VERSION_LINE = Regex("v\\d+")
    private val HEX = "0123456789abcdef"

    fun normalize(friends: List<Friend>, customIds: Set<String>): Pair<List<Friend>, Set<String>> {
        val seen = HashSet<String>()
        val out = ArrayList<Friend>()
        for (f in friends) {
            if (out.size >= MAX_FRIENDS) break
            val nick = FriendCode.sanitizeNickname(f.nickname)
            if (!FriendCode.isValidId(f.id) || nick.isEmpty() || !MomentCrypto.isValidPublicKey(f.publicKey) || !seen.add(f.id)) continue
            out += if (nick == f.nickname) f else f.copy(nickname = nick)
        }
        return out to customIds.filterTo(LinkedHashSet()) { it in seen }
    }

    fun encode(friends: List<Friend>, customIds: Set<String>): String {
        val (fs, cs) = normalize(friends, customIds)
        val lines = ArrayList<String>()
        lines += HEADER
        for (f in fs) {
            lines += "F$SEP${escape(f.id)}$SEP${escape(f.nickname)}$SEP${hex(f.publicKey)}$SEP${if (f.close) 1 else 0}" +
                if (f.username.isEmpty()) "" else "$SEP${escape(f.username)}"
        }
        if (cs.isNotEmpty()) lines += "C$SEP" + cs.joinToString(",") { escape(it) }
        return lines.joinToString("\n")
    }

    fun decode(text: String?): Pair<List<Friend>, Set<String>> {
        if (text.isNullOrBlank()) return emptyList<Friend>() to emptySet()
        val friends = ArrayList<Friend>()
        val custom = LinkedHashSet<String>()
        for (rawLine in text.split('\n')) {
            val line = rawLine.trimEnd('\r')
            if (line.isBlank() || VERSION_LINE.matches(line)) continue
            runCatching {
                val f = line.split(SEP)
                when (f[0]) {
                    "F" -> decodeFriend(f)?.let { friends += it }
                    "C" -> if (f.size == 2) {
                        f[1].split(',').filter { it.isNotEmpty() }.forEach { s -> unescape(s)?.let { custom += it } }
                    }
                }
            }
        }
        return normalize(friends, custom)
    }

    private fun decodeFriend(f: List<String>): Friend? {
        if (f.size != 5 && f.size != 6) return null
        val id = unescape(f[1]) ?: return null
        val nick = unescape(f[2]) ?: return null
        val key = unhex(f[3]) ?: return null
        val close = when (f[4]) { "0" -> false; "1" -> true; else -> return null }
        val username = if (f.size == 6) unescape(f[5]) ?: return null else ""
        if (id.isEmpty() || key.size != 32) return null
        return Friend(id, nick, key, close, username)
    }

    private fun hex(b: ByteArray): String {
        val sb = StringBuilder(b.size * 2)
        for (x in b) sb.append(HEX[(x.toInt() shr 4) and 15]).append(HEX[x.toInt() and 15])
        return sb.toString()
    }

    private fun unhex(s: String): ByteArray? {
        if (s.length % 2 != 0) return null
        val out = ByteArray(s.length / 2)
        for (i in out.indices) {
            val hi = Character.digit(s[2 * i], 16)
            val lo = Character.digit(s[2 * i + 1], 16)
            if (hi < 0 || lo < 0) return null
            out[i] = (hi * 16 + lo).toByte()
        }
        return out
    }

    private fun escape(s: String): String {
        val sb = StringBuilder(s.length)
        for (c in s) if (c in ESCAPED) sb.append('%').append("%02X".format(c.code)) else sb.append(c)
        return sb.toString()
    }

    private fun unescape(s: String): String? {
        val sb = StringBuilder(s.length)
        var i = 0
        while (i < s.length) {
            val c = s[i]
            if (c != '%') { sb.append(c); i++; continue }
            if (i + 3 > s.length) return null
            val hex = s.substring(i + 1, i + 3)
            if (!hex.all { it in '0'..'9' || it in 'A'..'F' || it in 'a'..'f' }) return null
            val ch = hex.toInt(16).toChar()
            if (ch !in ESCAPED) return null
            sb.append(ch)
            i += 3
        }
        return sb.toString()
    }
}
