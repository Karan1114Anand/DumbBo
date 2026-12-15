package com.dumbbo.domain

import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import org.junit.Assert.assertEquals
import org.junit.Test

class FillStyleTest {
    private val z = ZoneId.of("Asia/Kolkata")
    private val s = SleepSchedule(LocalTime.of(23, 0), LocalTime.of(6, 30))
    private fun at(h: Int, m: Int = 0) = ZonedDateTime.of(LocalDate.of(2026, 12, 14), LocalTime.of(h, m), z)
    private fun style(manual: ManualPresence?, now: ZonedDateTime) =
        TimelineGeometry.fillStyle(PresenceResolver.resolve(s, manual, now))

    @Test fun awake_isSolid() = assertEquals(FillStyle.SOLID, TimelineGeometry.fillStyle(Presence.AWAKE))
    @Test fun sleep_isDashed() = assertEquals(FillStyle.DASHED, TimelineGeometry.fillStyle(Presence.SLEEP))
    @Test fun scheduledAwakeMidday_solid() = assertEquals(FillStyle.SOLID, style(null, at(14)))
    @Test fun scheduledSleepNight_dashed() = assertEquals(FillStyle.DASHED, style(null, at(2)))
    @Test fun manualSleepAtMidday_dashed() =
        assertEquals(FillStyle.DASHED, style(ManualPresence(Presence.SLEEP, at(13)), at(14)))
    @Test fun manualAwakeAtNight_solidUntilWake() {
        val m = ManualPresence(Presence.AWAKE, at(2))
        assertEquals(FillStyle.SOLID, style(m, at(4)))
        assertEquals(FillStyle.SOLID, style(m, at(6, 29)))
    }
    @Test fun manualAwakeAtNight_endsAtNextTransition() =
        assertEquals(PresenceResolver.scheduled(s, at(6, 30)), PresenceResolver.resolve(s, ManualPresence(Presence.AWAKE, at(2)), at(6, 30)))
    @Test fun manualSleepMidday_endsAtBedtime() =
        assertEquals(Presence.SLEEP, PresenceResolver.resolve(s, ManualPresence(Presence.SLEEP, at(13)), at(23, 0)))
    @Test fun manualSleepMidday_honouredBeforeBedtime() =
        assertEquals(Presence.SLEEP, PresenceResolver.resolve(s, ManualPresence(Presence.SLEEP, at(13)), at(22, 59)))
}
