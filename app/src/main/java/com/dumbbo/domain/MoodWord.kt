package com.dumbbo.domain

enum class MoodGroup { GOOD, NEUTRAL, BAD }

/** A check-in word with hidden mood and energy, both in -2..2 (never shown in the UI). */
data class MoodWord(val name: String, val mood: Double, val energy: Double, val group: MoodGroup)

object MoodWords {
    /** UI order: good, neutral, bad. Moods are distinct inside the good and bad groups so the nearest word is unambiguous. */
    val all: List<MoodWord> = listOf(
        MoodWord("happy", 1.7, 1.0, MoodGroup.GOOD),
        MoodWord("pumped", 2.0, 2.0, MoodGroup.GOOD),
        MoodWord("calm", 1.0, -1.0, MoodGroup.GOOD),
        MoodWord("content", 1.3, 0.0, MoodGroup.GOOD),
        MoodWord("okay", 0.0, 0.0, MoodGroup.NEUTRAL),
        MoodWord("bored", 0.0, -1.0, MoodGroup.NEUTRAL),
        MoodWord("tired", 0.0, -2.0, MoodGroup.NEUTRAL),
        MoodWord("tense", -1.0, 1.0, MoodGroup.BAD),
        MoodWord("anxious", -1.2, 2.0, MoodGroup.BAD),
        MoodWord("angry", -1.4, 2.0, MoodGroup.BAD),
        MoodWord("sad", -1.5, -1.0, MoodGroup.BAD),
        MoodWord("low", -1.8, -2.0, MoodGroup.BAD),
        MoodWord("depressed", -2.0, -2.0, MoodGroup.BAD),
    )

    private val index: Map<String, MoodWord> = all.associateBy { it.name }

    fun byName(name: String): MoodWord? = index[name]

    fun group(g: MoodGroup): List<MoodWord> = all.filter { it.group == g }
}
