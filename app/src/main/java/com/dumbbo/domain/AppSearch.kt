package com.dumbbo.domain

import java.text.Normalizer

object AppSearch {
    private val combiningMarks = Regex("\\p{M}+")

    private fun fold(s: String): String =
        Normalizer.normalize(s, Normalizer.Form.NFD).replace(combiningMarks, "").lowercase()

    fun filter(apps: List<AppEntry>, query: String): List<AppEntry> {
        if (query.isBlank()) return apps
        val q = fold(query.trim())
        return apps.filter { fold(it.label).contains(q) }
    }
}
