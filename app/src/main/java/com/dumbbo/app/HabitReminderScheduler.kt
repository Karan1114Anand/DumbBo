package com.dumbbo.app

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import com.dumbbo.data.Settings
import com.dumbbo.domain.Habit
import com.dumbbo.domain.ReminderPlanner
import java.time.ZonedDateTime

/** Asks for the habit reminder alarms to be recomputed from the stores. Must never throw. */
fun interface ReminderRearmer {
    fun rearm()
}

/** Result of [HabitReminderScheduler.plan]: alarms to cancel, and the (id -> trigger epoch ms) to (re)arm. */
data class ReminderPlan(val toCancel: Set<String>, val toSchedule: Map<String, Long>)

/**
 * One inexact, idle-tolerant alarm per habit (no exact-alarm permission). The ids armed last time are
 * remembered in preferences so alarms of removed habits or cleared reminders get cancelled.
 */
class HabitReminderScheduler(private val context: Context) {
    private val alarms = context.getSystemService(AlarmManager::class.java)
    private val prefs = context.getSharedPreferences("habit_reminders", Context.MODE_PRIVATE)

    @Synchronized
    fun rearmAll(habits: List<Habit>, settings: Settings, now: ZonedDateTime) {
        val desired = HashMap<String, Long>()
        for (h in habits) {
            val t = ReminderPlanner.nextTrigger(h, now, settings.schedule) ?: continue
            desired[h.id] = t.toInstant().toEpochMilli()
        }
        val current = prefs.getStringSet(KEY_ARMED, emptySet()).orEmpty()
        val plan = plan(current, desired)
        for (id in plan.toCancel) runCatching { alarms.cancel(pendingIntent(context, id, create = false) ?: return@runCatching) }
        // Failed ids stay in the set so a stale PendingIntent is cancelled later.
        val armed = HashSet<String>()
        for ((id, at) in plan.toSchedule) {
            armed += id
            val pi = pendingIntent(context, id, create = true) ?: continue
            try {
                alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
            } catch (_: SecurityException) {
            }
        }
        prefs.edit().putStringSet(KEY_ARMED, armed).apply()
    }

    /** Fallback when the stores are unreadable: a single retry alarm for [id] at [atMs]. */
    @Synchronized
    fun scheduleRetry(id: String, atMs: Long) {
        val pi = pendingIntent(context, id, create = true) ?: return
        try {
            alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, atMs, pi)
        } catch (_: SecurityException) {
        }
        val cur = prefs.getStringSet(KEY_ARMED, emptySet()).orEmpty()
        prefs.edit().putStringSet(KEY_ARMED, cur + id).apply()
    }

    companion object {
        private const val KEY_ARMED = "armed_ids"
        const val EXTRA_HABIT_ID = "habit_id"

        /** Cancels everything in [current] that is no longer desired; (re)schedules every desired id. */
        fun plan(current: Set<String>, desired: Map<String, Long>): ReminderPlan =
            ReminderPlan(toCancel = current - desired.keys, toSchedule = desired)

        /** Stable across processes (String.hashCode is specified), distinct per id in practice. */
        fun requestCode(id: String): Int = id.hashCode()

        /** Offset keeps habit notification ids clear of ModeNotifier's small ids. */
        fun notificationId(id: String): Int = NOTIFICATION_BASE + (requestCode(id) and 0xFFFFF)
        private const val NOTIFICATION_BASE = 1000

        /** Fire-time gate: due today, and the current time is awake under the current schedule. */
        fun shouldPost(h: Habit?, now: ZonedDateTime, schedule: com.dumbbo.domain.SleepSchedule): Boolean =
            ReminderPlanner.shouldFire(h, now.toLocalDate().toEpochDay()) &&
                ReminderPlanner.insideWaking(now.hour * 60 + now.minute, schedule)

        fun pendingIntent(context: Context, id: String, create: Boolean): PendingIntent? {
            val intent = Intent(context, HabitReminderReceiver::class.java)
                .setData(Uri.fromParts("dumbbo-habit", id, null))
                .putExtra(EXTRA_HABIT_ID, id)
            val flags = PendingIntent.FLAG_IMMUTABLE or
                if (create) PendingIntent.FLAG_UPDATE_CURRENT else PendingIntent.FLAG_NO_CREATE
            return PendingIntent.getBroadcast(context, requestCode(id), intent, flags)
        }
    }
}
