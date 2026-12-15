package com.dumbbo.domain

/**
 * One snapshot of everything the UI needs from the package manager, read off the main thread and
 * shared by home, settings and onboarding (see data.AppCatalogStore).
 */
data class AppCatalog(
    /** Launchable apps (DumbBo excluded), in package-manager order. */
    val all: List<AppEntry>,
    val essentials: SleepEssentials,
    /** Packages hidden as SMS apps: only the default SMS app ([SmsApps]). */
    val sms: Set<String>,
    /** The system's camera handler(s), for the dock and the defaults. */
    val camera: Set<String>,
    /** Selectable original launchers, by label ([LauncherChoices]). */
    val launchers: List<LauncherEntry>,
) {
    val launcherPackages: Set<String> = launchers.mapTo(HashSet()) { it.packageName }

    /** Apps the owner may tick: everything launchable except SMS, by label. */
    val choosable: List<AppEntry> = all.filter { it.packageName !in sms }.sortedBy { it.label.lowercase() }

    /** What is pre-ticked before the owner chooses. */
    val defaults: Set<String> = DefaultAllowed.match(choosable, essentials, camera)

    companion object {
        val EMPTY = AppCatalog(emptyList(), SleepEssentials(emptySet(), emptySet()), emptySet(), emptySet(), emptyList())
    }
}
