package com.dumbbo.domain

import org.junit.Assert.assertEquals
import org.junit.Test

class SmsAppsTest {
    private val ess = SleepEssentials(alarm = setOf("com.clock"), phone = setOf("com.dialer"))

    @Test fun onlyTheDefaultSmsAppIsSms() {
        assertEquals(setOf("com.google.android.apps.messaging"), SmsApps.classify("com.google.android.apps.messaging", ess))
    }

    @Test fun noDefaultSmsApp_nothingIsSms() {
        assertEquals(emptySet<String>(), SmsApps.classify(null, ess))
    }

    @Test fun defaultSmsAppThatIsAlsoTheDialer_staysVisible() {
        assertEquals(emptySet<String>(), SmsApps.classify("com.dialer", ess))
    }

    @Test fun defaultSmsAppThatIsAlsoTheAlarm_staysVisible() {
        assertEquals(emptySet<String>(), SmsApps.classify("com.clock", ess))
    }
}
