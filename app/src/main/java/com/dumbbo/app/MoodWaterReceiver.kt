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
import com.dumbbo.data.Pending
import com.dumbbo.data.launcherFeaturesEnabled
import com.dumbbo.data.Settings
import com.dumbbo.domain.CheckInPlanner
import com.dumbbo.domain.Presence
import com.dumbbo.domain.PresenceResolver
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import java.time.ZonedDateTime

/** Fired by the mood or water alarm: sets the pending flag, posts a quiet notification, always re-arms. */
class MoodWaterReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val kind = runCatching { MoodWaterKind.valueOf(intent.getStringExtra(MoodWaterScheduler.EXTRA_KIND).orEmpty()) }.getOrNull()
        val pending = goAsync()
        val app = context.dumbBoApp
        CoroutineScope(Dispatchers.Default).launch {
            var rearmed = false
            try {
                withTimeout(TIMEOUT_MS) {
                    val gate = app.settings.settings.first()
                    if (!launcherFeaturesEnabled(gate)) {
                        // Moments only: a leftover alarm must neither notify nor stay armed.
                        app.moodWaterScheduler.cancelAll()
                        rearmed = true
                        return@withTimeout
                    }
                    if (kind != null) {
                        val settings = gate
                        val now = ZonedDateTime.now(app.clock)
                        if (shouldFire(kind, settings, app.pendingStore.state.first(), now)) {
                            app.pendingStore.update {
                                when (kind) {
                                    MoodWaterKind.MOOD -> it.copy(moodPending = true)
                                    MoodWaterKind.WATER -> it.copy(waterPending = true, waterSnoozeAtMillis = null)
                                }
                            }
                            // Even if the flag could not be stored, still tell the user.
                            // Normal mode shows none of DumbBo's own UI, so no notification either (the flag still waits).
                            if (app.focus.state.value !is com.dumbbo.domain.FocusState.Normal) {
                                runCatching { post(context, kind, settings.name) }
                            }
                        } else if (kind == MoodWaterKind.WATER) {
                            // A due snooze that is not allowed to fire (asleep) must not linger.
                            app.pendingStore.update { it.copy(waterSnoozeAtMillis = null) }
                        }
                    }
                    rearmed = app.rearmMoodWaterNow()
                }
            } catch (_: CancellationException) {
            } catch (_: Exception) {
            } finally {
                if (!rearmed && kind != null) {
                    runCatching { app.moodWaterScheduler.scheduleRetry(kind, System.currentTimeMillis() + MoodWaterScheduler.RETRY_MS) }
                }
                pending.finish()
            }
        }
    }

    private fun post(context: Context, kind: MoodWaterKind, name: String) {
        if (context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        val manager = context.getSystemService(NotificationManager::class.java)
        if (!manager.areNotificationsEnabled()) return
        val (channel, channelName, text) = when (kind) {
            MoodWaterKind.MOOD -> Triple("mood", "Mood check-in", "How are you feeling?")
            MoodWaterKind.WATER -> Triple("water", "Water", "Hey ${name.ifBlank { "there" }}, drink some water")
        }
        manager.createNotificationChannel(NotificationChannel(channel, channelName, NotificationManager.IMPORTANCE_LOW))
        val open = PendingIntent.getActivity(
            context,
            kind.code,
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                .apply { if (kind == MoodWaterKind.MOOD) putExtra(MainActivity.EXTRA_OPEN_MOOD, true) },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val n = Notification.Builder(context, channel)
            .setSmallIcon(R.drawable.ic_stat_mode)
            .setContentTitle(text)
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        try {
            manager.notify(kind.notificationId, n)
        } catch (_: SecurityException) {
        }
    }

    companion object {
        private const val TIMEOUT_MS = 8_000L

        /** Awake by schedule and by presence (a manual SLEEP also silences), and the slot is not already answered. */
        fun shouldFire(kind: MoodWaterKind, s: Settings, p: Pending, now: ZonedDateTime): Boolean {
            if (PresenceResolver.resolve(s.schedule, s.manualPresence, now) == Presence.SLEEP) return false
            return when (kind) {
                MoodWaterKind.MOOD -> CheckInPlanner.isPendingCheckIn(now, s.schedule, p.lastMoodMillis)
                MoodWaterKind.WATER -> {
                    val nowMs = now.toInstant().toEpochMilli()
                    val snoozeDue = p.waterSnoozeAtMillis?.let { it <= nowMs } == true
                    (snoozeDue && com.dumbbo.domain.ReminderPlanner.insideWaking(now.hour * 60 + now.minute, s.schedule)) ||
                        CheckInPlanner.isPendingWater(now, s.schedule, s.waterIntervalHours, p.lastWaterMillis)
                }
            }
        }
    }
}
