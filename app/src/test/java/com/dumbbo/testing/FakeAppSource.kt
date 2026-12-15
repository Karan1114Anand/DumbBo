package com.dumbbo.testing

import com.dumbbo.data.AppCatalogStore
import com.dumbbo.data.AppSource
import com.dumbbo.domain.AppEntry
import com.dumbbo.domain.LauncherEntry
import com.dumbbo.domain.SleepEssentials
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope

/** In-memory [AppSource] that counts the expensive queries. */
class FakeAppSource(
    var apps: List<AppEntry> = emptyList(),
    var launcherList: List<LauncherEntry> = emptyList(),
    var ess: SleepEssentials = SleepEssentials(emptySet(), emptySet()),
    var defaultSms: String? = null,
    var camera: Set<String> = emptySet(),
) : AppSource {
    var launchableCalls = 0
    var launchersCalls = 0
    var signature = "sig-0"
    var failNextLoad = false

    override fun launchable(): List<AppEntry> {
        launchableCalls++
        if (failNextLoad) {
            failNextLoad = false
            throw IllegalStateException("package manager died")
        }
        return apps
    }

    override fun launchers(): List<LauncherEntry> {
        launchersCalls++
        return launcherList
    }

    override fun essentials() = ess
    override fun defaultSmsPackage() = defaultSms
    override fun cameraPackages() = camera
    override fun roleSignature() = signature
}

fun launcher(pkg: String, label: String = pkg, activity: String = "$pkg.Home") = LauncherEntry(pkg, label, activity)

/** A catalog store whose loads run on [dispatcher]; call refreshIfStale() (or let a ViewModel do it). */
fun catalogStore(source: AppSource, dispatcher: CoroutineDispatcher, ownPackage: String? = null) =
    AppCatalogStore(source, CoroutineScope(dispatcher), dispatcher, ownPackage)
