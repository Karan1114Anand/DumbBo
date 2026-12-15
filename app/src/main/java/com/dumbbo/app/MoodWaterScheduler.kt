package com.dumbbo.app

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import com.dumbbo.data.Pending
import com.dumbbo.data.Settings
import com.dumbbo.domain.CheckInPlanner
import java.time.ZonedDateTime

enum class MoodWaterKind(val code: Int, val notificationId: Int) {
    MOOD(1, 900),
    WATER(2, 901),
}

/** Two inexact, idle-tolerant alarms (mood, water); no exact-alarm permission. */
class MoodWaterScheduler(private val context: Context) {
    private val alarms = context.getSystemService(AlarmManager::class.java)

    /** Trigger times for both alarms; null means "no alarm". Pure, so it is testable. */
    @Synchronized
    fun rearm(settings: Settings, pending: Pending, now: ZonedDateTime) {
        val mood = CheckInPlanner.nextCheckIn(now, settings.schedule, pending.lastMoodMillis)
        set(MoodWaterKind.MOOD, mood?.toInstant()?.toEpochMilli())
        set(MoodWaterKind.WATER, nextWaterAt(settings, pending, now))
    }

    /** Moments-only mode: no mood or water alarm may stay armed. */
    @Synchronized
    fun cancelAll() {
        set(MoodWaterKind.MOOD, null)
        set(MoodWaterKind.WATER, null)
    }

    @Synchronized
    fun scheduleRetry(kind: MoodWaterKind, atMs: Long) = set(kind, atMs)

    private fun set(kind: MoodWaterKind, atMs: Long?) {
        try {
            if (atMs == null) {
                pendingIntent(context, kind, create = false)?.let { alarms.cancel(it) }
                return
            }
            val pi = pendingIntent(context, kind, create = true) ?: return
            alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, atMs, pi)
        } catch (_: SecurityException) {
        } catch (_: RuntimeException) {
        }
    }

    companion object {
        const val EXTRA_KIND = "kind"
        const val RETRY_MS = 15 * 60_000L

        /** Outside waking hours no prompt, popup or snooze may linger. */
        fun clearedWhenAsleep(p: Pending, schedule: com.dumbbo.domain.SleepSchedule, now: ZonedDateTime): Pending =
            if (com.dumbbo.domain.ReminderPlanner.insideWaking(now.hour * 60 + now.minute, schedule)) p
            else p.copy(moodPending = false, waterPending = false, waterSnoozeAtMillis = null)

        /** The earlier of the next water slot and a still-future snooze. */
        fun nextWaterAt(settings: Settings, pending: Pending, now: ZonedDateTime): Long? {
            val slot = CheckInPlanner.nextWater(now, settings.schedule, settings.waterIntervalHours, pending.lastWaterMillis)
                ?.toInstant()?.toEpochMilli()
            val nowMs = now.toInstant().toEpochMilli()
            val snooze = pending.waterSnoozeAtMillis?.takeIf { it > nowMs }
            return listOfNotNull(slot, snooze).minOrNull()
        }

        fun pendingIntent(context: Context, kind: MoodWaterKind, create: Boolean): PendingIntent? {
            val intent = Intent(context, MoodWaterReceiver::class.java)
                .setData(Uri.fromParts("dumbbo-moodwater", kind.name, null))
                .putExtra(EXTRA_KIND, kind.name)
            val flags = PendingIntent.FLAG_IMMUTABLE or
                if (create) PendingIntent.FLAG_UPDATE_CURRENT else PendingIntent.FLAG_NO_CREATE
            return PendingIntent.getBroadcast(context, kind.code, intent, flags)
        }
    }
}
