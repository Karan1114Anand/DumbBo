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
import com.dumbbo.data.launcherFeaturesEnabled
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout

/** Fired by a habit's alarm: posts a quiet notification if the habit is still due, then re-arms. */
class HabitReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getStringExtra(HabitReminderScheduler.EXTRA_HABIT_ID)
        val pending = goAsync()
        val app = context.dumbBoApp
        CoroutineScope(Dispatchers.Default).launch {
            var rearmed = false
            try {
                withTimeout(TIMEOUT_MS) {
                    val settings = app.settings.settings.first()
                    val now = java.time.ZonedDateTime.now(app.clock)
                    // Moments only: a leftover alarm must neither notify nor stay armed.
                    if (!launcherFeaturesEnabled(settings)) {
                        app.reminderScheduler.rearmAll(emptyList(), settings, now)
                        rearmed = true
                        return@withTimeout
                    }
                    val habits = app.habitStore.habits.first()
                    val habit = habits.firstOrNull { it.id == id }
                    if (habit != null && HabitReminderScheduler.shouldPost(habit, now, settings.schedule)) {
                        runCatching { post(context, habit.id, habit.name) }
                    }
                    app.reminderScheduler.rearmAll(habits, settings, now)
                    rearmed = true
                }
            } catch (_: CancellationException) {
                // timed out: fall through to the retry
            } catch (_: Exception) {
            } finally {
                if (!rearmed && id != null) {
                    runCatching {
                        app.reminderScheduler.scheduleRetry(id, System.currentTimeMillis() + RETRY_MS)
                    }
                }
                pending.finish()
            }
        }
    }

    private fun post(context: Context, id: String, name: String) {
        if (context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        val manager = context.getSystemService(NotificationManager::class.java)
        if (!manager.areNotificationsEnabled()) return
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "Habits", NotificationManager.IMPORTANCE_LOW),
        )
        val open = PendingIntent.getActivity(
            context,
            0,
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val n = Notification.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_mode)
            .setContentTitle("Habit: $name")
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        try {
            manager.notify(HabitReminderScheduler.notificationId(id), n)
        } catch (_: SecurityException) {
        }
    }

    private companion object {
        const val CHANNEL_ID = "habits"
        const val TIMEOUT_MS = 8_000L
        const val RETRY_MS = 15 * 60_000L
    }
}
