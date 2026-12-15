package com.dumbbo.app

import org.junit.Assert.*
import org.junit.Test

class MomentSyncWorkerTest {
    @Test fun notifyOnlyWhenAllConditionsHold() {
        assertTrue(MomentSyncWorker.shouldNotify(true, false, 1))
        assertFalse(MomentSyncWorker.shouldNotify(false, false, 1))
        assertFalse(MomentSyncWorker.shouldNotify(true, true, 1))
        assertFalse(MomentSyncWorker.shouldNotify(true, false, 0))
    }

    @Test fun syncGate() {
        val now = java.time.ZonedDateTime.of(2026, 12, 15, 12, 0, 0, 0, java.time.ZoneId.of("UTC"))
        val s = com.dumbbo.data.DEFAULT_SETTINGS
        assertFalse(MomentSyncWorker.shouldSync(false, true, s, now))
        assertTrue(MomentSyncWorker.shouldSync(true, true, s, now))
        assertFalse(MomentSyncWorker.shouldSync(true, true, s, now.withHour(3)))
        val sleeping = s.copy(manualPresence = com.dumbbo.domain.ManualPresence(com.dumbbo.domain.Presence.SLEEP, now))
        assertFalse(MomentSyncWorker.shouldSync(true, true, sleeping, now))
    }

    @Test fun syncOffUnlessOptedIn() {
        val now = java.time.ZonedDateTime.of(2026, 12, 15, 12, 0, 0, 0, java.time.ZoneId.of("UTC"))
        assertFalse(MomentSyncWorker.shouldSync(true, false, com.dumbbo.data.DEFAULT_SETTINGS, now))
        assertFalse(com.dumbbo.data.DEFAULT_SETTINGS.momentsEnabled)
    }

    @Test fun text() {
        assertEquals("Bo posted a Moment", MomentSyncWorker.notificationText(listOf("Bo")))
        assertEquals("A friend posted a Moment", MomentSyncWorker.notificationText(listOf("")))
        assertEquals("3 new Moments", MomentSyncWorker.notificationText(listOf("a", "b", "c")))
    }

    @Test fun notificationIdClearOfOthers() {
        assertTrue(MomentSyncWorker.NOTIFICATION_ID > 1000 + 0xFFFFF)
    }
}
