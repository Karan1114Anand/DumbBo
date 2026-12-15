package com.dumbbo.app

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout

/** Re-arms the habit reminders after boot, time-zone change or clock change (alarms do not survive boot). */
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
                withTimeout(8_000L) { app.rearmRemindersNow() }
            } catch (_: CancellationException) {
            } catch (_: Exception) {
            } finally {
                pending.finish()
            }
        }
    }
}
