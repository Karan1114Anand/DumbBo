package com.dumbbo.domain

/** A HOME activity of another launcher, with its human label for the original-launcher picker. */
data class LauncherEntry(val packageName: String, val label: String, val activityName: String)

object LauncherChoices {
    /** Declares HOME only for FallbackHome, a direct-boot placeholder that finishes at once. */
    const val SETTINGS_PACKAGE = "com.android.settings"

    /**
     * Launchers the owner may pick as the original launcher: never DumbBo itself, never Settings or any
     * FallbackHome placeholder (forwarding there flashes blank or loops). One entry per package, by label.
     */
    fun from(all: List<LauncherEntry>, ownPackage: String?): List<LauncherEntry> =
        all.asSequence()
            .filter { it.packageName != ownPackage && it.packageName != SETTINGS_PACKAGE }
            .filter { !it.activityName.endsWith("FallbackHome") }
            .distinctBy { it.packageName }
            .sortedWith(compareBy({ it.label.lowercase() }, { it.packageName }))
            .toList()
}
