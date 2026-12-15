package com.dumbbo.data

import com.dumbbo.domain.AppEntry
import com.dumbbo.domain.LauncherEntry
import com.dumbbo.domain.SleepEssentials

/**
 * Raw package-manager queries; [InstalledApps] is the Android implementation. Every call may be slow,
 * so only [AppCatalogStore] calls them, off the main thread.
 */
interface AppSource {
    fun launchable(): List<AppEntry>

    /** HOME activities of other launchers, with labels. */
    fun launchers(): List<LauncherEntry>

    fun essentials(): SleepEssentials

    /** The system's default SMS app, or null if there is none. */
    fun defaultSmsPackage(): String?

    /** Apps that take pictures for the system (the default camera handler, else every handler). */
    fun cameraPackages(): Set<String>

    /**
     * Cheap fingerprint of things that change without a package broadcast (default SMS app, default
     * dialer, the package-change sequence number). A different value forces a full reload.
     */
    fun roleSignature(): String
}
