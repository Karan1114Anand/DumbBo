package com.dumbbo.domain

/**
 * Text format for check-ins. First line `v1`, then one line per check-in: `epochMillis|word,word,...`.
 * In the word field `%`, `|`, `,`, `\n` and `\r` are percent-escaped like [HabitCodec]. Decoding never throws:
 * bad lines are skipped, words are reduced to known names (deduplicated, table order kept), lines left with no word
 * or with a negative time are dropped, the first of duplicate timestamps wins, the result is sorted by time and only
 * the newest [MAX_CHECKINS] are kept. A missing or unknown header is read as v1. [encode] applies the same rules.
 */
object MoodCodec {
    const val MAX_CHECKINS = 6000
    private const val HEADER = "v1"
    private const val SEP = '|'
    private val ESCAPED = setOf('%', SEP, ',', '\n', '\r')
    private val VERSION_LINE = Regex("v\\d+")

    /** Known words only, deduplicated, in table order. */
    fun sanitizeWords(words: List<String>): List<String> {
        val set = words.toSet()
        return MoodWords.all.map { it.name }.filter { it in set }
    }

    /** Drops invalid entries, dedups by time (first wins), sorts, and keeps the newest [MAX_CHECKINS]. */
    fun normalize(list: List<CheckIn>): List<CheckIn> {
        val seen = HashSet<Long>()
        val out = ArrayList<CheckIn>()
        for (c in list) {
            if (c.epochMillis < 0) continue
            val w = sanitizeWords(c.words)
            if (w.isEmpty() || !seen.add(c.epochMillis)) continue
            out += CheckIn(c.epochMillis, w)
        }
        out.sortBy { it.epochMillis }
        return if (out.size > MAX_CHECKINS) ArrayList(out.subList(out.size - MAX_CHECKINS, out.size)) else out
    }

    fun encode(list: List<CheckIn>): String =
        (listOf(HEADER) + normalize(list).map { c ->
            c.epochMillis.toString() + SEP + c.words.joinToString(",") { escape(it) }
        }).joinToString("\n")

    fun decode(s: String?): List<CheckIn> {
        if (s.isNullOrBlank()) return emptyList()
        val raw = ArrayList<CheckIn>()
        for (rawLine in s.split('\n')) {
            val line = rawLine.trimEnd('\r')
            if (line.isBlank() || VERSION_LINE.matches(line)) continue
            runCatching { decodeLine(line) }.getOrNull()?.let { raw += it }
        }
        return normalize(raw)
    }

    private fun decodeLine(line: String): CheckIn? {
        val f = line.split(SEP)
        if (f.size != 2) return null
        val t = f[0].toLongOrNull() ?: return null
        val words = f[1].split(',').map { unescape(it) ?: return null }
        return CheckIn(t, words)
    }

    private fun escape(s: String): String {
        val sb = StringBuilder(s.length)
        for (c in s) {
            if (c in ESCAPED) sb.append('%').append("%02X".format(c.code)) else sb.append(c)
        }
        return sb.toString()
    }

    private fun unescape(s: String): String? {
        val sb = StringBuilder(s.length)
        var i = 0
        while (i < s.length) {
            val c = s[i]
            if (c != '%') {
                sb.append(c)
                i++
                continue
            }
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
