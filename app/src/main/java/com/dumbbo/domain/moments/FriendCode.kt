package com.dumbbo.domain.moments

/** Name and id rules shared by friends and accounts. (The old shareable friend code is gone.) */
object FriendCode {
    const val MAX_NICKNAME = 20

    private val ID_REGEX = Regex("[A-Za-z0-9_-]{1,64}")

    /** Friend/user ids: ASCII letters, digits, `_`, `-`, 1..64 chars. */
    fun isValidId(id: String): Boolean = ID_REGEX.matches(id)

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
}
