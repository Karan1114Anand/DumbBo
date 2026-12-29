package com.dumbbo.domain.moments

object Username {
    private val VALID = Regex("[a-z0-9_.]{3,20}")

    /** Trimmed and lowercased; null when it breaks the rules. */
    fun normalize(raw: String): String? = raw.trim().lowercase().takeIf { VALID.matches(it) }
}

object Phone {
    private val VALID = Regex("\\+?[0-9]{6,15}")
    private val PUNCTUATION = Regex("[\\s().-]")

    /** Digits with an optional leading `+`, common separators removed; null when it is not a phone number. */
    fun normalize(raw: String): String? = raw.replace(PUNCTUATION, "").takeIf { VALID.matches(it) }
}

object Password {
    /** 72 is bcrypt's limit: anything longer would be silently truncated. */
    fun isValid(raw: String): Boolean = raw.length >= 8 && raw.toByteArray().size <= 72
}
