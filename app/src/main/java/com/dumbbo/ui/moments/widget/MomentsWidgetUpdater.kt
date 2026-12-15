package com.dumbbo.ui.moments.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.os.Bundle
import android.widget.RemoteViews
import com.dumbbo.MainActivity
import com.dumbbo.R
import com.dumbbo.ui.moments.decodeCapped
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.io.File

/** What the app last told the widget. Only ids, names and times: photos are read from the app cache at render time. */
data class WidgetSnapshot(val enabled: Boolean, val showPhoto: Boolean, val moment: WidgetMoment?)

/**
 * Renders every widget instance from the stored [WidgetSnapshot] and the app-private decrypted cache.
 * It never decrypts, never touches the network and never throws.
 */
object MomentsWidgetUpdater {
    private const val PREFS = "moments_widget"
    private const val REQ_OPEN = 7201
    private const val REQ_POST = 7202

    fun save(context: Context, snap: WidgetSnapshot) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().apply {
            putBoolean("enabled", snap.enabled)
            putBoolean("show_photo", snap.showPhoto)
            val m = snap.moment
            if (m == null) remove("id") else {
                putString("id", m.id); putString("nick", m.nickname); putLong("created", m.createdAtMillis); putBoolean("seen", m.seen)
            }
        }.apply()
    }

    /** The last widget instance is gone: drop the stored friend nickname and ids. */
    fun clear(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().clear().apply()
    }

    fun load(context: Context): WidgetSnapshot {
        val p = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val id = p.getString("id", null)
        val m = if (id == null) null else WidgetMoment(id, p.getString("nick", "").orEmpty(), p.getLong("created", 0L), p.getBoolean("seen", false))
        return WidgetSnapshot(p.getBoolean("enabled", false), p.getBoolean("show_photo", true), m)
    }

    /** Stores [snap] and redraws all instances. */
    suspend fun publish(context: Context, snap: WidgetSnapshot) {
        save(context, snap)
        refresh(context)
    }

    /** Redraws all instances (or one) from the stored snapshot. Never throws (except cancellation). */
    suspend fun refresh(context: Context, onlyId: Int? = null, nowMillis: Long = System.currentTimeMillis()) {
        try {
            val mgr = AppWidgetManager.getInstance(context)
            val ids = onlyId?.let { intArrayOf(it) } ?: mgr.getAppWidgetIds(ComponentName(context, MomentsWidgetProvider::class.java))
            if (ids.isEmpty()) return
            val snap = load(context)
            val chosen = snap.moment
            val state0 = WidgetLogic.stateFor(snap.enabled, chosen, snap.showPhoto, nowMillis)
            val cache = File(context.cacheDir, "moments")
            val pal = (context.applicationContext as? com.dumbbo.app.DumbBoApp)?.let {
                runCatching { com.dumbbo.ui.widgets.WidgetPalette.of(it.settings.settings.first().theme) }.getOrNull()
            }
            val bg = pal?.background ?: android.graphics.Color.WHITE
            val ink = pal?.ink ?: android.graphics.Color.BLACK
            for (id in ids) {
                val (w, h) = sizeFor(context, mgr.getAppWidgetOptions(id))
                val state = withContext(Dispatchers.IO) {
                    WidgetLogic.withFiles(state0, state0 !is WidgetState.Photo || photosPresent(cache, state0.moment))
                }
                val bmp = withContext(Dispatchers.Default) { draw(state, cache, w, h, nowMillis, bg, ink) }
                val views = RemoteViews(context.packageName, R.layout.moments_widget)
                views.setImageViewBitmap(R.id.widget_image, bmp)
                views.setContentDescription(R.id.widget_image, describe(state))
                views.setOnClickPendingIntent(R.id.widget_image, open(context, REQ_OPEN, MainActivity.EXTRA_OPEN_MOMENTS))
                views.setOnClickPendingIntent(R.id.widget_post, open(context, REQ_POST, MainActivity.EXTRA_OPEN_POST))
                try {
                    mgr.updateAppWidget(id, views)
                } catch (_: RuntimeException) { // e.g. TransactionTooLargeException: keep the previous frame
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
        }
    }

    private fun photosPresent(cache: File, m: WidgetMoment): Boolean =
        File(File(cache, m.id), "rear.jpg").isFile && File(File(cache, m.id), "selfie.jpg").isFile

    private fun draw(state: WidgetState, cache: File, w: Int, h: Int, now: Long, bg: Int, ink: Int): Bitmap = when (state) {
        WidgetState.Off -> WidgetBitmap.renderText("MOMENTS OFF", null, w, h, bg, ink)
        WidgetState.Empty -> WidgetBitmap.renderText("NO MOMENTS", "+ POST ONE", w, h, bg, ink)
        is WidgetState.Hidden -> WidgetBitmap.renderText(WidgetLogic.hiddenText(state.moment), null, w, h, bg, ink)
        is WidgetState.Photo -> {
            val dir = File(cache, state.moment.id)
            val rear = decodeCapped(File(dir, "rear.jpg"), WidgetLogic.MAX_SIDE)
            val selfie = decodeCapped(File(dir, "selfie.jpg"), WidgetLogic.MAX_SIDE / 2)
            try {
                WidgetBitmap.render(
                    rear, selfie, state.moment.nickname.ifBlank { "FRIEND" },
                    com.dumbbo.ui.moments.MomentsLogic.ageText(now - state.moment.createdAtMillis),
                    w, h, isNew = !state.moment.seen, bg = bg, ink = ink,
                )
            } finally {
                rear?.recycle(); selfie?.recycle()
            }
        }
    }

    private fun describe(state: WidgetState): String = when (state) {
        WidgetState.Off -> "Moments is off"
        WidgetState.Empty -> "No Moments. Tap to open."
        is WidgetState.Hidden -> "Moment from ${WidgetLogic.nickname(state.moment)}. Tap to open."
        is WidgetState.Photo -> "Moment from ${WidgetLogic.nickname(state.moment)}. Tap to open."
    }

    /** Widget size in px from the host's options, clamped so the bitmap stays small. */
    private fun sizeFor(context: Context, o: Bundle): Pair<Int, Int> {
        val d = context.resources.displayMetrics.density
        val wDp = o.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 0)
        val hDp = o.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 0)
        return WidgetLogic.clampSize((wDp * d).toInt(), (hDp * d).toInt())
    }

    private fun open(context: Context, code: Int, extra: String): PendingIntent =
        PendingIntent.getActivity(
            context, code,
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).putExtra(extra, true),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
}
