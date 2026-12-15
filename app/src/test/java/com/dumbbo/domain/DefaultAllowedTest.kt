package com.dumbbo.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DefaultAllowedTest {
    private fun app(pkg: String) = AppEntry(pkg, pkg, "$pkg.Main")
    private val none = SleepEssentials(emptySet(), emptySet())

    @Test fun defaults_matchesWhatsAppAndSpotifyWhenInstalled() {
        val r = DefaultAllowed.match(listOf(app("com.whatsapp"), app("com.spotify.music"), app("com.other")), none)
        assertEquals(setOf("com.whatsapp", "com.spotify.music"), r)
    }

    @Test fun defaults_ignoresUnknownApps() {
        val r = DefaultAllowed.match(listOf(app("com.random.game"), app("com.foo.bar")), none)
        assertTrue(r.isEmpty())
    }

    @Test fun defaults_includesAlarmAndPhoneEssentials() {
        val ess = SleepEssentials(alarm = setOf("com.oem.clock"), phone = setOf("com.oem.dialer"))
        val r = DefaultAllowed.match(listOf(app("com.oem.clock"), app("com.oem.dialer"), app("com.random")), ess)
        assertEquals(setOf("com.oem.clock", "com.oem.dialer"), r)
    }

    @Test fun defaults_matchOnePlusAndColorOsVariants() {
        val oem = listOf(
            "com.oplus.camera", "com.oneplus.camera", "com.oneplus.gallery", "com.coloros.gallery3d",
            "com.oneplus.calculator", "com.coloros.calculator", "com.oneplus.filemanager", "com.coloros.filemanager",
            "com.android.contacts",
        )
        val r = DefaultAllowed.match(oem.map { app(it) } + app("com.random"), none)
        assertEquals(oem.toSet(), r)
    }

    @Test fun ownersPhone_cameraAndGalleryAreDefaults() {
        val r = DefaultAllowed.match(listOf(app("com.oplus.camera"), app("com.oneplus.gallery")), none)
        assertEquals(setOf("com.oplus.camera", "com.oneplus.gallery"), r)
    }

    @Test fun defaults_includeTheSystemCameraHandler() {
        val r = DefaultAllowed.match(listOf(app("com.vendor.cam"), app("com.random")), none, camera = setOf("com.vendor.cam"))
        assertEquals(setOf("com.vendor.cam"), r)
    }
}
