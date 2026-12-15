package com.dumbbo.data

import com.dumbbo.domain.AppEntry
import com.dumbbo.domain.SleepEssentials
import com.dumbbo.testing.FakeAppSource
import com.dumbbo.testing.launcher
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppCatalogTest {
    private fun app(pkg: String, label: String = pkg) = AppEntry(pkg, label, "$pkg.Main")
    private val messages = app("com.google.android.apps.messaging", "Messages")
    private val wa = app("com.whatsapp", "WhatsApp")
    private val truecaller = app("com.truecaller", "Truecaller")
    private val dialer = app("com.google.android.dialer", "Phone")
    private val clock = app("com.google.android.deskclock", "Clock")
    private val self = app("com.dumbbo.launcher", "DumbBo")
    private val ess = SleepEssentials(alarm = setOf(clock.packageName), phone = setOf(dialer.packageName))

    /** Owner's phone: WhatsApp and Truecaller also handle SENDTO smsto:, but only Messages is the SMS app. */
    private fun ownersPhone() = FakeAppSource(
        apps = listOf(messages, wa, truecaller, dialer, clock),
        ess = ess,
        defaultSms = messages.packageName,
    )

    @Test fun onlyDefaultSmsAppHidden_whatsAppAndTruecallerStayChoosable() {
        val c = ownersPhone().loadCatalog(ownPackage = null)
        assertEquals(setOf(messages.packageName), c.sms)
        assertTrue(wa in c.choosable)
        assertTrue(truecaller in c.choosable)
        assertFalse(messages in c.choosable)
        assertTrue(wa.packageName in c.defaults)
    }

    @Test fun choosable_sortedByLabel() {
        val c = ownersPhone().loadCatalog(ownPackage = null)
        assertEquals(listOf("Clock", "Phone", "Truecaller", "WhatsApp"), c.choosable.map { it.label })
    }

    @Test fun ownPackage_neverListed() {
        val src = ownersPhone().apply {
            apps = apps + self
            launcherList = listOf(launcher(self.packageName, "DumbBo"), launcher("net.oneplus.launcher", "System launcher"))
        }
        val c = src.loadCatalog(ownPackage = self.packageName)
        assertFalse(c.all.any { it.packageName == self.packageName })
        assertFalse(c.choosable.any { it.packageName == self.packageName })
        assertEquals(setOf("net.oneplus.launcher"), c.launcherPackages)
    }

    @Test fun defaultCameraHandler_isDefaultAllowed() {
        val cam = app("com.vendor.camera", "Camera")
        val src = ownersPhone().apply { apps = apps + cam; camera = setOf(cam.packageName) }
        val c = src.loadCatalog(ownPackage = null)
        assertTrue(cam.packageName in c.defaults)
        assertEquals(setOf(cam.packageName), c.camera)
    }

    @Test fun launchers_labelledChoices_withoutSettings() {
        val src = ownersPhone().apply {
            launcherList = listOf(
                launcher("com.android.settings", "Settings", "com.android.settings.FallbackHome"),
                launcher("net.oneplus.launcher", "System launcher"),
            )
        }
        val c = src.loadCatalog(ownPackage = null)
        assertEquals(listOf("System launcher"), c.launchers.map { it.label })
        assertEquals(setOf("net.oneplus.launcher"), c.launcherPackages)
    }
}
