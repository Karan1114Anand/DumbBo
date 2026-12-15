package com.dumbbo.domain

import org.junit.Assert.assertEquals
import org.junit.Test

class DockTest {
    private fun app(pkg: String) = AppEntry(pkg, pkg, "$pkg.Main")
    private val dialer = app("com.dialer")
    private val wa = app("com.whatsapp")
    private val waBiz = app("com.whatsapp.w4b")
    private val gpay = app("com.google.android.apps.nbu.paisa.user")
    private val cam = app("com.android.camera2")

    @Test fun picksFirstInstalledPerRole_inDockOrder() {
        val r = Dock.pick(listOf(cam, waBiz, wa, gpay, dialer), phonePackages = setOf("com.dialer"))
        assertEquals(
            listOf(
                DockItem("phone", dialer),
                DockItem("whatsapp", wa),
                DockItem("upi", gpay),
                DockItem("camera", cam),
            ),
            r,
        )
    }

    @Test fun missingRolesAreSkipped() {
        val r = Dock.pick(listOf(cam), phonePackages = setOf("com.dialer"))
        assertEquals(listOf(DockItem("camera", cam)), r)
    }

    @Test fun emptyVisible_emptyDock() {
        assertEquals(emptyList<DockItem>(), Dock.pick(emptyList(), setOf("com.dialer")))
    }

    @Test fun onePlusCamera_fillsCameraSlot() {
        val oplus = app("com.oplus.camera")
        assertEquals(listOf(DockItem("camera", oplus)), Dock.pick(listOf(oplus), setOf("com.dialer")))
    }

    @Test fun unknownCamera_resolvedThroughSystemCameraHandler() {
        val vendor = app("com.vendor.cam")
        val r = Dock.pick(listOf(vendor), setOf("com.dialer"), cameraPackages = setOf("com.vendor.cam"))
        assertEquals(listOf(DockItem("camera", vendor)), r)
    }

    @Test fun knownCamera_preferredOverHandlerFallback() {
        val vendor = app("com.vendor.cam")
        val r = Dock.pick(listOf(vendor, cam), setOf("com.dialer"), cameraPackages = setOf("com.vendor.cam"))
        assertEquals(listOf(DockItem("camera", cam)), r)
    }

    @Test fun cameraHandlerNotVisible_slotStaysEmpty() {
        assertEquals(emptyList<DockItem>(), Dock.pick(listOf(wa).drop(1), setOf("com.dialer"), setOf("com.vendor.cam")))
    }
}

class DockUpiSlotTest {
    private fun app(pkg: String) = AppEntry(pkg, pkg, "$pkg.Main")
    private val dialer = app("com.dialer")
    private val wa = app("com.whatsapp")
    private val gpay = app("com.google.android.apps.nbu.paisa.user")
    private val phonepe = app("com.phonepe.app")
    private val cam = app("com.android.camera2")

    @Test fun selectedUpiAppFillsTheUpiSlot_evenWhenNotVisible() {
        val r = Dock.pick(listOf(cam, wa, gpay, dialer), setOf("com.dialer"), upiApp = phonepe)
        assertEquals(listOf("phone", "whatsapp", "upi", "camera"), r.map { it.label })
        assertEquals(phonepe, r[2].app)
    }

    @Test fun selectedUpiAppAddsSlotWhenNoUpiMatch() {
        val r = Dock.pick(listOf(cam, wa, dialer), setOf("com.dialer"), upiApp = phonepe)
        assertEquals(listOf("phone", "whatsapp", "upi", "camera"), r.map { it.label })
    }

    @Test fun noSelection_keepsExistingBehaviour() {
        val r = Dock.pick(listOf(cam, wa, gpay, dialer), setOf("com.dialer"), upiApp = null)
        assertEquals(gpay, r[2].app)
    }
}
