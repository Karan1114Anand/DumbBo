package com.dumbbo.app

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import com.dumbbo.MainActivity
import com.dumbbo.R
import com.dumbbo.data.tryUpdate
import com.dumbbo.domain.FocusState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import java.time.ZonedDateTime

/** Fired by the daily nudge alarm: maybe one quiet notification (nickname-free), then always re-arms. */
class MomentsNudgeReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val pending = goAsync()
        val app = context.dumbBoApp
        CoroutineScope(Dispatchers.Default).launch {
            var rearmed = false
            try {
                withTimeout(TIMEOUT_MS) {
                    val settings = app.settings.settings.first()
                    val now = ZonedDateTime.now(app.clock)
                    val granted = context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
                    val normal = app.focus.state.value is FocusState.Normal
                    if (MomentsNudgeScheduler.shouldNotify(app.momentsConfigured, settings, now, normal, granted)) {
                        if (runCatching { post(context) }.getOrDefault(false)) {
                            app.settings.tryUpdate { it.copy(lastNudgeDay = now.toLocalDate().toEpochDay()) }
                        }
                    }
                    rearmed = app.rearmNudgeNow()
                    // Expiry moves with the clock; the widget redraws from its snapshot (no network, no decrypt).
                    com.dumbbo.ui.moments.widget.MomentsWidgetUpdater.refresh(context)
                }
            } catch (_: CancellationException) {
            } catch (_: Exception) {
            } finally {
                if (!rearmed) {
                    // Settings unreadable: a single retry alarm in 15 minutes, the next successful re-arm replaces it.
                    runCatching {
                        context.getSystemService(android.app.AlarmManager::class.java).setAndAllowWhileIdle(
                            android.app.AlarmManager.RTC_WAKEUP, System.currentTimeMillis() + RETRY_MS,
                            MomentsNudgeScheduler.pendingIntent(context, create = true) ?: return@runCatching,
                        )
                    }
                }
                pending.finish()
            }
        }
    }

    /** True when the notification was handed to the system. */
    private fun post(context: Context): Boolean {
        val manager = context.getSystemService(NotificationManager::class.java)
        if (!manager.areNotificationsEnabled()) return false
        manager.createNotificationChannel(NotificationChannel(MomentsNudgeScheduler.CHANNEL, "Moments reminder", NotificationManager.IMPORTANCE_LOW))
        val open = PendingIntent.getActivity(
            context,
            OPEN_REQUEST_CODE,
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                .putExtra(MainActivity.EXTRA_OPEN_POST, true),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val n = Notification.Builder(context, MomentsNudgeScheduler.CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_mode)
            .setContentTitle("Time for a Moment")
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        return try {
            manager.notify(MomentsNudgeScheduler.NOTIFICATION_ID, n)
            true
        } catch (_: SecurityException) {
            false
        }
    }

    private companion object {
        const val TIMEOUT_MS = 8_000L
        const val RETRY_MS = 15 * 60_000L
        const val OPEN_REQUEST_CODE = 7102
    }
}
