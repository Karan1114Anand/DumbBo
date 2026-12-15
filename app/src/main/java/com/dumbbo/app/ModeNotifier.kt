package com.dumbbo.app

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.Icon
import com.dumbbo.R

/** Ongoing "Normal mode" notification with a "Back to Simple" action. Skipped silently without permission. */
class ModeNotifier(private val context: Context) {
    private val manager = context.getSystemService(NotificationManager::class.java)

    fun show() {
        if (context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        ensureChannel()
        val back = PendingIntent.getBroadcast(
            context,
            0,
            Intent(context, BackToSimpleReceiver::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val action = Notification.Action.Builder(
            Icon.createWithResource(context, R.drawable.ic_stat_mode),
            "Back to Simple",
            back,
        ).build()
        val n = Notification.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_mode)
            .setContentTitle("Normal mode")
            .setContentText("Tap Back to Simple to return.")
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .addAction(action)
            .build()
        try {
            manager.notify(NOTIFICATION_ID, n)
        } catch (_: SecurityException) {
            // Permission revoked between the check and the post: skip.
        }
    }

    fun cancel() = manager.cancel(NOTIFICATION_ID)

    /**
     * Whether the "Back to Simple" notification can actually reach the owner: notifications enabled
     * for the app (false without POST_NOTIFICATIONS) and the Mode channel not blocked. The channel
     * is created first, so a fresh install is not mistaken for a blocked channel.
     */
    fun usable(): Boolean {
        if (!manager.areNotificationsEnabled()) return false
        ensureChannel()
        val importance = manager.getNotificationChannel(CHANNEL_ID)?.importance ?: return false
        return importance != NotificationManager.IMPORTANCE_NONE
    }

    private fun ensureChannel() {
        val channel = NotificationChannel(CHANNEL_ID, "Mode", NotificationManager.IMPORTANCE_LOW).apply {
            setSound(null, null)
            enableVibration(false)
            setShowBadge(false)
        }
        manager.createNotificationChannel(channel)
    }

    private companion object {
        const val CHANNEL_ID = "mode"
        const val NOTIFICATION_ID = 1
    }
}
