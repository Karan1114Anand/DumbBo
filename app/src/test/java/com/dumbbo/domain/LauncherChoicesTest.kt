package com.dumbbo.domain

import org.junit.Assert.assertEquals
import org.junit.Test

class LauncherChoicesTest {
    private fun l(pkg: String, label: String, activity: String = "$pkg.Home") = LauncherEntry(pkg, label, activity)

    @Test fun sortedByLabel_settingsAndFallbackHomeExcluded() {
        val r = LauncherChoices.from(
            listOf(
                l("com.android.settings", "Settings", "com.android.settings.FallbackHome"),
                l("net.oneplus.launcher", "System launcher"),
                l("com.teslacoilsw.launcher", "Nova Launcher"),
                l("com.oem.setup", "Setup", "com.oem.setup.FallbackHome"),
            ),
            ownPackage = null,
        )
        assertEquals(listOf("Nova Launcher", "System launcher"), r.map { it.label })
    }

    @Test fun ownPackageExcluded_andDuplicatesCollapsed() {
        val r = LauncherChoices.from(
            listOf(l("com.dumbbo.launcher", "DumbBo"), l("com.a", "A"), l("com.a", "A", "com.a.Other")),
            ownPackage = "com.dumbbo.launcher",
        )
        assertEquals(listOf("com.a"), r.map { it.packageName })
    }

    @Test fun sameLabel_tieBrokenByPackage() {
        val r = LauncherChoices.from(listOf(l("com.z", "Launcher"), l("com.b", "launcher")), ownPackage = null)
        assertEquals(listOf("com.b", "com.z"), r.map { it.packageName })
    }
}
