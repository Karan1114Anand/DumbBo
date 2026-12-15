package com.dumbbo.domain

data class AppEntry(val packageName: String, val label: String, val activityName: String)

data class SleepEssentials(val alarm: Set<String>, val phone: Set<String>)

object AppVisibility {
    fun visible(
        all: List<AppEntry>,
        allowed: Set<String>,
        focus: FocusMode,
        presence: Presence,
        essentials: SleepEssentials,
        smsPackages: Set<String>,
    ): List<AppEntry> {
        val filtered = when (focus) {
            FocusMode.NORMAL -> all
            FocusMode.SIMPLE -> when (presence) {
                Presence.AWAKE -> all.filter { it.packageName in allowed && it.packageName !in smsPackages }
                Presence.SLEEP -> {
                    val keep = essentials.alarm + essentials.phone
                    all.filter { it.packageName in keep && it.packageName !in smsPackages }
                }
            }
        }
        return filtered.sortedBy { it.label.lowercase() }
    }
}
