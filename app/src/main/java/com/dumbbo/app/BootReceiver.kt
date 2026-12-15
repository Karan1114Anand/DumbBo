package com.dumbbo.app

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout

/** Re-arms the habit reminders, mood/water and the Moments nudge, and redraws the widget, after boot, time-zone change or clock change (alarms do not survive boot). */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_TIMEZONE_CHANGED, Intent.ACTION_TIME_CHANGED -> Unit
            else -> return
        }
        val pending = goAsync()
        val app = context.dumbBoApp
        CoroutineScope(Dispatchers.Default).launch {
            try {
                withTimeout(8_000L) {
                    app.rearmRemindersNow() // gated: cancels every launcher alarm in Moments-only mode
                    app.rearmNudgeNow()
                    // Widgets are redrawn from the stored snapshot (also after a time or time-zone change: ages, expiry).
                    com.dumbbo.ui.moments.widget.MomentsWidgetUpdater.refresh(context)
                }
            } catch (_: CancellationException) {
            } catch (_: Exception) {
            } finally {
                pending.finish()
            }
        }
    }
}
