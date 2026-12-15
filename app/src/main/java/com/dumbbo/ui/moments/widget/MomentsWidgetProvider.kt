package com.dumbbo.ui.moments.widget

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.os.Bundle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout

/** The one resizable Moments widget. Draws from the stored snapshot only (no decrypt, no network). */
class MomentsWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) = refreshAsync(context, null)

    override fun onDisabled(context: Context) = MomentsWidgetUpdater.clear(context)

    override fun onAppWidgetOptionsChanged(context: Context, appWidgetManager: AppWidgetManager, appWidgetId: Int, newOptions: Bundle) =
        refreshAsync(context, appWidgetId)

    private fun refreshAsync(context: Context, only: Int?) {
        val pending = goAsync()
        CoroutineScope(Dispatchers.Default).launch {
            try {
                withTimeout(8_000L) { MomentsWidgetUpdater.refresh(context, only) }
            } catch (_: CancellationException) {
            } catch (_: Exception) {
            } finally {
                pending.finish()
            }
        }
    }
}
