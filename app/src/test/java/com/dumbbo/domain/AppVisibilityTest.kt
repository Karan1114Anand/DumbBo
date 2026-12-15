package com.dumbbo.domain

import org.junit.Assert.assertEquals
import org.junit.Test

class AppVisibilityTest {
    private fun app(pkg: String, label: String = pkg) = AppEntry(pkg, label, "$pkg.Main")

    private val wa = app("com.whatsapp", "WhatsApp")
    private val spotify = app("com.spotify.music", "spotify")
    private val clock = app("com.clock", "Clock")
    private val dialer = app("com.dialer", "Phone")
    private val sms = app("com.sms", "Messages")
    private val game = app("com.game", "Game")
    private val all = listOf(wa, spotify, clock, dialer, sms, game)
    private val ess = SleepEssentials(alarm = setOf("com.clock"), phone = setOf("com.dialer"))
    private val smsPk = setOf("com.sms")

    private fun vis(
        allApps: List<AppEntry> = all,
        allowed: Set<String>,
        focus: FocusMode,
        presence: Presence,
        e: SleepEssentials = ess,
    ) = AppVisibility.visible(allApps, allowed, focus, presence, e, smsPk)

    @Test fun simpleAwake_showsOnlyAllowed() {
        val r = vis(allowed = setOf("com.whatsapp", "com.spotify.music", "com.clock"), focus = FocusMode.SIMPLE, presence = Presence.AWAKE)
        assertEquals(listOf(clock, spotify, wa), r) // sorted case-insensitively by label
    }

    @Test fun simpleAwake_excludesSms_evenIfAllowed() {
        val r = vis(allowed = setOf("com.whatsapp", "com.sms"), focus = FocusMode.SIMPLE, presence = Presence.AWAKE)
        assertEquals(listOf(wa), r)
    }

    @Test fun sleep_showsOnlyAlarmAndPhone() {
        val r = vis(allowed = all.map { it.packageName }.toSet(), focus = FocusMode.SIMPLE, presence = Presence.SLEEP)
        assertEquals(listOf(clock, dialer), r)
    }

    @Test fun normal_showsAllApps_includingSms() {
        val r = vis(allowed = emptySet(), focus = FocusMode.NORMAL, presence = Presence.AWAKE)
        assertEquals(listOf(clock, game, sms, dialer, spotify, wa).sortedBy { it.label.lowercase() }, r)
        assertEquals(6, r.size)
    }

    @Test fun normal_ignoresSleep_showsAllApps() {
        val r = vis(allowed = emptySet(), focus = FocusMode.NORMAL, presence = Presence.SLEEP)
        assertEquals(all.size, r.size)
    }

    @Test fun sleep_withNoPhoneInstalled_returnsOnlyAlarm() {
        val r = vis(allApps = listOf(wa, clock), allowed = emptySet(), focus = FocusMode.SIMPLE, presence = Presence.SLEEP)
        assertEquals(listOf(clock), r)
    }

    @Test fun sleep_withNoEssentialsInstalled_returnsEmpty() {
        val r = vis(allApps = listOf(wa, game), allowed = setOf("com.whatsapp"), focus = FocusMode.SIMPLE, presence = Presence.SLEEP)
        assertEquals(emptyList<AppEntry>(), r)
    }

    @Test fun newlyInstalledApp_notInAllowed_hidden() {
        val newApp = app("com.new.app", "Newbie")
        val r = vis(allApps = all + newApp, allowed = setOf("com.whatsapp"), focus = FocusMode.SIMPLE, presence = Presence.AWAKE)
        assertEquals(listOf(wa), r)
    }

    @Test fun allowedButUninstalled_isIgnored() {
        val r = vis(allowed = setOf("com.whatsapp", "com.not.installed"), focus = FocusMode.SIMPLE, presence = Presence.AWAKE)
        assertEquals(listOf(wa), r)
    }
}
