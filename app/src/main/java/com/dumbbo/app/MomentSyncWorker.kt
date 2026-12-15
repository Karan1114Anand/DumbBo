package com.dumbbo.app

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.dumbbo.MainActivity
import com.dumbbo.R
import com.dumbbo.data.Settings
import com.dumbbo.data.moments.RefreshOutcome
import com.dumbbo.data.moments.VisibleMoment
import com.dumbbo.domain.FocusState
import com.dumbbo.domain.Presence
import com.dumbbo.domain.PresenceResolver
import com.dumbbo.domain.ReminderPlanner
import kotlinx.coroutines.flow.first
import java.time.ZonedDateTime
import java.util.concurrent.TimeUnit

/** Periodic Moments sync: refresh the inbox, then at most one quiet notification for newly received Moments. */
class MomentSyncWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val app = applicationContext.dumbBoApp
        val settings = app.settings.settings.first()
        if (!app.momentsConfigured || !settings.momentsEnabled) return Result.success()
        val now = ZonedDateTime.now(app.clock)
        if (!shouldSync(true, settings.momentsEnabled, settings, now)) return Result.success()
        val repo = app.momentRepository
        return when (val r = repo.refresh()) {
            is RefreshOutcome.Refreshed -> {
                val granted = applicationContext.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) ==
                    PackageManager.PERMISSION_GRANTED
                val normal = app.focus.state.value is FocusState.Normal
                if (shouldNotify(granted, normal, r.newlyReceived.size)) runCatching { post(r.newlyReceived) }
                Result.success()
            }
            // Transient (offline, 5xx, auth hiccup): the next period tries again; no tight retry loop.
            is RefreshOutcome.Failed -> Result.success()
        }
    }

    private fun post(moments: List<VisibleMoment>) {
        val manager = applicationContext.getSystemService(NotificationManager::class.java)
        if (!manager.areNotificationsEnabled()) return
        manager.createNotificationChannel(NotificationChannel(CHANNEL, "Moments", NotificationManager.IMPORTANCE_LOW))
        val text = notificationText(moments.map { it.senderNickname })
        val open = PendingIntent.getActivity(
            applicationContext, NOTIFICATION_ID,
            Intent(applicationContext, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val n = Notification.Builder(applicationContext, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_mode)
            .setContentTitle(text)
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        try {
            manager.notify(NOTIFICATION_ID, n)
        } catch (_: SecurityException) {
        }
    }

    companion object {
        const val CHANNEL = "moments"
        /** Habit ids are 1000..~1.05M, mood/water 900/901, mode 1: this is clear of all of them. */
        const val NOTIFICATION_ID = 2_000_000
        const val WORK_NAME = "moment-sync"

        /** Configured, opted in, awake by schedule and by presence (manual Sleep silences), inside waking hours. */
        fun shouldSync(configured: Boolean, enabled: Boolean, s: Settings, now: ZonedDateTime): Boolean {
            if (!configured || !enabled) return false
            if (PresenceResolver.resolve(s.schedule, s.manualPresence, now) == Presence.SLEEP) return false
            return ReminderPlanner.insideWaking(now.hour * 60 + now.minute, s.schedule)
        }

        /** Quiet notification only for new unseen Moments, with permission, and never in Normal focus mode. */
        fun shouldNotify(permissionGranted: Boolean, normalFocus: Boolean, newUnseen: Int): Boolean =
            permissionGranted && !normalFocus && newUnseen > 0

        fun notificationText(nicknames: List<String>): String {
            val names = nicknames.map { it.ifBlank { "A friend" } }
            return if (names.size == 1) "${names[0]} posted a Moment" else "${names.size} new Moments"
        }

        /** Enqueues the 15 minute periodic sync (KEEP: an existing schedule is untouched), or cancels it. */
        fun schedule(context: Context, configured: Boolean) {
            val wm = WorkManager.getInstance(context)
            if (!configured) {
                wm.cancelUniqueWork(WORK_NAME)
                return
            }
            val req = PeriodicWorkRequestBuilder<MomentSyncWorker>(15, TimeUnit.MINUTES)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build()
            wm.enqueueUniquePeriodicWork(WORK_NAME, ExistingPeriodicWorkPolicy.KEEP, req)
        }
    }
}
