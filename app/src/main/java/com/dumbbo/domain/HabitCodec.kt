package com.dumbbo.domain

/**
 * Text format for the habit list. First line `v1`, then one line per habit:
 * `id|name|day,day,...|weekdays[|reminderMinute]` (epoch days; weekdays is a decimal bitmask 1..127, bit 0 = Monday). The 4th field is optional on decode: a missing or invalid (not 1..127) value reads as all days (127); encode always writes it. The optional 5th field is the reminder minute of day (0..1439); it is written only when set, and a missing or invalid value reads as no reminder. In every field `%`, `|`, `,`, `\n` and `\r` are percent-escaped
 * (`%` plus the two hex digits of the character code; all five are ASCII), so sanitized names round-trip. Decoding never throws: bad lines are skipped, a blank
 * id is rejected, names are run through [HabitMath.sanitizeName] (line dropped if nothing is left),
 * at most [MAX_HABITS] habits are kept, the first of duplicate ids wins, and a missing or unknown header is read as v1.
 */
object HabitCodec {
    const val MAX_HABITS = 12
    private const val HEADER = "v1"
    private const val SEP = '|'
    private val ESCAPED = setOf('%', SEP, ',', '\n', '\r')
    private val VERSION_LINE = Regex("v\\d+")

    fun encode(list: List<Habit>): String =
        (listOf(HEADER) + list.map { h ->
            escape(h.id) + SEP + escape(h.name) + SEP + h.doneDays.sorted().joinToString(",") + SEP + h.weekdays +
                (h.reminderMinute?.let { "" + SEP + it } ?: "")
        }).joinToString("\n")

    fun decode(s: String?): List<Habit> {
        if (s.isNullOrBlank()) return emptyList()
        val seen = HashSet<String>()
        val out = ArrayList<Habit>()
        for (raw in s.split('\n')) {
            val line = raw.trimEnd('\r')
            if (line.isBlank() || VERSION_LINE.matches(line)) continue
            val h = runCatching { decodeLine(line) }.getOrNull() ?: continue
            if (seen.add(h.id)) out += h
            if (out.size >= MAX_HABITS) break
        }
        return out
    }

    private fun decodeLine(line: String): Habit? {
        val f = line.split(SEP)
        if (f.size !in 3..5) return null
        val id = unescape(f[0]) ?: return null
        val name = unescape(f[1])?.let { HabitMath.sanitizeName(it) } ?: return null
        if (id.isBlank()) return null
        val days = HashSet<Long>()
        if (f[2].isNotEmpty()) {
            for (d in f[2].split(',')) days += d.toLongOrNull() ?: return null
        }
        val wd = f.getOrNull(3)?.toIntOrNull()?.takeIf { it in 1..Habit.ALL_DAYS } ?: Habit.ALL_DAYS
        val rm = f.getOrNull(4)?.toIntOrNull()?.takeIf { it in 0..1439 }
        return Habit(id, name, days, wd, rm)
    }

    private fun escape(s: String): String {
        val sb = StringBuilder(s.length)
        for (c in s) {
            if (c in ESCAPED) sb.append('%').append("%02X".format(c.code)) else sb.append(c)
        }
        return sb.toString()
    }

    /** Only the five escaped characters are ever encoded, so every escape is `%` plus two hex digits. */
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
            val code = hex.toInt(16)
            val ch = code.toChar()
            if (ch !in ESCAPED) return null
            sb.append(ch)
            i += 3
        }
        return sb.toString()
    }
}
