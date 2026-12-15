package com.dumbbo.domain

import java.text.NumberFormat
import java.util.Locale

object StepDots {
    const val COUNT = 12

    /** Number of filled dots (floor). Invalid goal (<= 0) gives 0; negative steps count as 0. */
    fun filled(steps: Long, goal: Int): Int {
        if (goal <= 0) return 0
        val s = steps.coerceAtLeast(0L)
        if (s >= goal) return COUNT
        // s < goal <= Int.MAX_VALUE, so s * COUNT cannot overflow a Long.
        return (s * COUNT / goal).toInt()
    }

    fun label(steps: Long, goal: Int): String {
        val nf = NumberFormat.getIntegerInstance(Locale.ENGLISH)
        return "STEPS: ${nf.format(steps.coerceAtLeast(0L))} / ${nf.format(goal)}"
    }
}
