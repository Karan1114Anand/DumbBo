package com.dumbbo.app

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import com.dumbbo.data.Settings
import com.dumbbo.data.launcherFeaturesEnabled
import com.dumbbo.domain.AppMode
import com.dumbbo.domain.Presence
import com.dumbbo.domain.PresenceResolver
import com.dumbbo.domain.ReminderPlanner
import com.dumbbo.domain.moments.NudgePlanner
import java.time.ZonedDateTime

/** One inexact, idle-tolerant alarm per day for the "Time for a Moment" nudge; no exact-alarm permission. */
class MomentsNudgeScheduler(private val context: Context) {
    private val alarms = context.getSystemService(AlarmManager::class.java)

    /** Arms the next nudge, or cancels the alarm when the nudge cannot apply. Never throws. */
    @Synchronized
    fun rearm(settings: Settings, configured: Boolean, now: ZonedDateTime) {
        try {
            val at = if (shouldArm(configured, settings)) {
                // A day the owner already posted on gets no nudge: lastPostDay counts like lastNudgeDay.
                val last = listOfNotNull(settings.lastNudgeDay, settings.lastPostDay).maxOrNull()
                NudgePlanner.next(now, settings.schedule, { NudgePlanner.seededFor(it) }, last)?.toInstant()?.toEpochMilli()
            } else null
            if (at == null) {
                pendingIntent(context, create = false)?.let { alarms.cancel(it) }
                return
            }
            val pi = pendingIntent(context, create = true) ?: return
            alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
        } catch (_: SecurityException) {
        } catch (_: RuntimeException) {
        }
    }

    @Synchronized
    fun cancel() {
        runCatching { pendingIntent(context, create = false)?.let { alarms.cancel(it) } }
    }

    companion object {
        const val REQUEST_CODE = 7101
        const val CHANNEL = "moments_nudge"
        /** Clear of habits (1000..~1.05M), mood/water 900/901, mode 1 and the sync notification 2_000_000. */
        const val NOTIFICATION_ID = 2_000_001

        /** Moments is configured and on, and the nudge setting is on. Works in both app modes. */
        fun shouldArm(configured: Boolean, s: Settings): Boolean = configured && s.momentsEnabled && s.momentsNudge

        /**
         * Whether the fired alarm may show the notification: still armed-worthy, awake by schedule and presence,
         * no post today, and not while the launcher is in Normal focus mode (M6 behaviour).
         */
        fun shouldNotify(
            configured: Boolean, s: Settings, now: ZonedDateTime, normalFocus: Boolean, permissionGranted: Boolean,
        ): Boolean {
            if (!shouldArm(configured, s) || !permissionGranted) return false
            if (PresenceResolver.resolve(s.schedule, s.manualPresence, now) == Presence.SLEEP) return false
            if (!ReminderPlanner.insideWaking(now.hour * 60 + now.minute, s.schedule)) return false
            val today = now.toLocalDate().toEpochDay()
            if (s.lastPostDay == today) return false
            if (normalFocus && s.appMode == AppMode.LAUNCHER && launcherFeaturesEnabled(s)) return false
            return true
        }

        fun pendingIntent(context: Context, create: Boolean): PendingIntent? {
            val intent = Intent(context, MomentsNudgeReceiver::class.java).setData(Uri.fromParts("dumbbo-nudge", "daily", null))
            val flags = PendingIntent.FLAG_IMMUTABLE or
                if (create) PendingIntent.FLAG_UPDATE_CURRENT else PendingIntent.FLAG_NO_CREATE
            return PendingIntent.getBroadcast(context, REQUEST_CODE, intent, flags)
        }
    }
}
