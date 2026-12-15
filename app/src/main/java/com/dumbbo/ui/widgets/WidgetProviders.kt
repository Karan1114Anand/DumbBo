package com.dumbbo.ui.widgets

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.PowerManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout

/** Shared behaviour: redraw on update and resize, off the main thread, under goAsync. */
abstract class BaseWidgetProvider(private val kind: WidgetKind) : AppWidgetProvider() {
    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) = refreshAsync(context, null)

    override fun onAppWidgetOptionsChanged(context: Context, appWidgetManager: AppWidgetManager, appWidgetId: Int, newOptions: Bundle) =
        refreshAsync(context, appWidgetId)

    protected fun refreshAsync(context: Context, only: Int?) {
        val pending = goAsync()
        CoroutineScope(Dispatchers.Default).launch {
            try {
                withTimeout(8_000L) { WidgetRefresher.refresh(context, setOf(kind), only) }
            } catch (_: CancellationException) {
            } catch (_: Exception) {
            } finally {
                pending.finish()
            }
        }
    }
}

/** Clock, date and day timeline. Redraws about once a minute through one inexact alarm while at least one is placed. */
class ClockWidgetProvider : BaseWidgetProvider(WidgetKind.CLOCK) {
    override fun onEnabled(context: Context) = WidgetRefresher.armTick(context)

    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        WidgetRefresher.armTick(context)
        super.onUpdate(context, appWidgetManager, appWidgetIds)
    }

    override fun onDisabled(context: Context) = WidgetRefresher.cancelTick(context)

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != WidgetRefresher.ACTION_TICK) return super.onReceive(context, intent)
        if (!WidgetRefresher.hasWidgets(context, WidgetKind.CLOCK)) return WidgetRefresher.cancelTick(context)
        WidgetRefresher.armTick(context)
        // A dark screen needs no frame; the next resume or tick after wake draws it.
        if (context.getSystemService(PowerManager::class.java)?.isInteractive != false) refreshAsync(context, null)
    }
}

class StepsWidgetProvider : BaseWidgetProvider(WidgetKind.STEPS)

class MoodBoxWidgetProvider : BaseWidgetProvider(WidgetKind.MOOD)

class PhotoBoxWidgetProvider : BaseWidgetProvider(WidgetKind.PHOTO)

/** Now-playing is cached by the app; removing the last Walkman widget drops the cached title and art. */
class WalkmanWidgetProvider : BaseWidgetProvider(WidgetKind.WALKMAN) {
    override fun onDisabled(context: Context) = WidgetCache.clearWalkman(context)
}
