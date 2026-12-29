package com.dumbbo.ui.widgets

import android.app.AlarmManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Bundle
import android.widget.RemoteViews
import com.dumbbo.MainActivity
import com.dumbbo.R
import com.dumbbo.app.DumbBoApp
import com.dumbbo.data.PhotoStore
import com.dumbbo.domain.MoodMath
import com.dumbbo.domain.NowPlaying
import com.dumbbo.domain.Presence
import com.dumbbo.domain.PresenceResolver
import com.dumbbo.domain.StepsResult
import com.dumbbo.domain.TimelineGeometry
import com.dumbbo.domain.WalkmanState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import java.io.File
import java.time.ZonedDateTime

/** The provider receiver class of each widget kind. */
internal fun providerClass(kind: WidgetKind): Class<*> = when (kind) {
    WidgetKind.CLOCK -> ClockWidgetProvider::class.java
    WidgetKind.STEPS -> StepsWidgetProvider::class.java
    WidgetKind.MOOD -> MoodBoxWidgetProvider::class.java
    WidgetKind.WALKMAN -> WalkmanWidgetProvider::class.java
    WidgetKind.PHOTO -> PhotoBoxWidgetProvider::class.java
}

/**
 * What the app last told the widgets about live data the widget host cannot read itself: today's steps (Health Connect
 * has no background read here) and the Walkman now-playing. Titles only; cleared when the last such widget is removed.
 */
object WidgetCache {
    private const val PREFS = "widgets_cache"
    private const val ART = "widget_art.png"

    fun saveSteps(context: Context, steps: StepsResult?, day: Long) {
        val (code, n) = when (steps) {
            null -> 0 to 0L
            is StepsResult.Count -> 1 to steps.steps
            StepsResult.NeedsPermission -> 2 to 0L
            StepsResult.Unavailable -> 3 to 0L
            StepsResult.Failed -> 4 to 0L
        }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putInt("steps_code", code).putLong("steps_n", n).putLong("steps_day", day).apply()
    }

    fun loadSteps(context: Context, today: Long): StepsResult? {
        val p = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (!WidgetMath.stepsFresh(p.getLong("steps_day", -1L), today)) return null
        return when (p.getInt("steps_code", 0)) {
            1 -> StepsResult.Count(p.getLong("steps_n", 0L))
            2 -> StepsResult.NeedsPermission
            3 -> StepsResult.Unavailable
            4 -> StepsResult.Failed
            else -> null
        }
    }

    fun saveWalkman(context: Context, state: WalkmanState, art: Bitmap?) {
        val np: NowPlaying? = (state as? WalkmanState.Active)?.nowPlaying
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString("w_kind", when (state) { WalkmanState.NoAccess -> "N"; WalkmanState.Idle -> "I"; is WalkmanState.Active -> "A" })
            .putString("w_title", np?.title.orEmpty()).putString("w_artist", np?.artist.orEmpty())
            .putBoolean("w_playing", np?.isPlaying == true)
            .putBoolean("w_prev", np?.canPrevious == true).putBoolean("w_next", np?.canNext == true).putBoolean("w_seek", np?.canSeek == true)
            .apply()
        val f = File(context.filesDir, ART)
        if (art == null || state !is WalkmanState.Active) { f.delete(); return }
        runCatching {
            val side = 160
            val s = minOf(1f, side.toFloat() / maxOf(art.width, art.height))
            val small = if (s < 1f) Bitmap.createScaledBitmap(art, maxOf(1, (art.width * s).toInt()), maxOf(1, (art.height * s).toInt()), true) else art
            f.outputStream().use { small.compress(Bitmap.CompressFormat.PNG, 100, it) }
            if (small !== art) small.recycle()
        }
    }

    fun loadWalkman(context: Context): WidgetDrawers.Walk {
        val p = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val kind = when (p.getString("w_kind", "N")) {
            "A" -> WidgetMath.WalkKind.ACTIVE
            "I" -> WidgetMath.WalkKind.IDLE
            else -> WidgetMath.WalkKind.NO_ACCESS
        }
        val art = if (kind == WidgetMath.WalkKind.ACTIVE) File(context.filesDir, ART).takeIf { it.isFile }?.let { BitmapFactory.decodeFile(it.path) } else null
        return WidgetDrawers.Walk(
            kind, p.getString("w_title", "").orEmpty(), p.getString("w_artist", "").orEmpty(), p.getBoolean("w_playing", false),
            p.getBoolean("w_prev", false), p.getBoolean("w_next", false), p.getBoolean("w_seek", false), art,
        )
    }

    fun clearWalkman(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .remove("w_kind").remove("w_title").remove("w_artist").remove("w_playing").remove("w_prev").remove("w_next").remove("w_seek").apply()
        File(context.filesDir, ART).delete()
    }
}

/** Draws every placed widget into one bitmap each and pushes it to the host. Never throws (except cancellation). */
object WidgetRefresher {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val lock = Mutex()
    private const val TIMEOUT_MS = 8_000L
    const val ACTION_TICK = "com.dumbbo.widgets.TICK"
    private const val REQ_TICK = 7310
    private const val REQ_TAP = 7300

    /** Fire and forget, for app hooks (resume, settings, mood, photo, steps, now-playing). */
    fun request(context: Context, kinds: Set<WidgetKind> = WidgetKind.values().toSet()) {
        val app = context.applicationContext
        scope.launch {
            try {
                withTimeout(TIMEOUT_MS) { refresh(app, kinds, null) }
            } catch (_: CancellationException) {
            } catch (_: Exception) {
            }
        }
    }

    fun idsOf(context: Context, kind: WidgetKind): IntArray =
        AppWidgetManager.getInstance(context).getAppWidgetIds(ComponentName(context, providerClass(kind)))

    fun hasWidgets(context: Context, kind: WidgetKind): Boolean = idsOf(context, kind).isNotEmpty()

    suspend fun refresh(context: Context, kinds: Set<WidgetKind>, onlyId: Int?, now: ZonedDateTime? = null) {
        try {
            lock.withLock {
                val app = context.applicationContext as? DumbBoApp ?: return
                val mgr = AppWidgetManager.getInstance(app)
                val placed = kinds.associateWith { k -> onlyId?.let { intArrayOf(it) } ?: idsOf(app, k) }.filterValues { it.isNotEmpty() }
                if (placed.isEmpty()) return
                val settings = app.settings.settings.first()
                val momentsOnly = settings.appMode == com.dumbbo.domain.AppMode.MOMENTS_ONLY
                val pal = WidgetPalette.of(settings.theme)
                val at = now ?: ZonedDateTime.now(app.clock)
                val shared = Shared(app, settings.schedule, PresenceResolver.resolve(settings.schedule, settings.manualPresence, at), settings.stepGoal, momentsOnly, at)
                for ((kind, ids) in placed) {
                    val content = withContext(Dispatchers.IO) { shared.load(kind) }
                    for (id in ids) {
                        val (w, h) = sizeFor(app, mgr.getAppWidgetOptions(id))
                        val bmp = withContext(Dispatchers.Default) { draw(app, kind, w, h, pal, content) }
                        val views = RemoteViews(app.packageName, R.layout.widget_image)
                        views.setImageViewBitmap(R.id.widget_image, bmp)
                        views.setContentDescription(R.id.widget_image, describe(kind))
                        tap(app, kind)?.let { views.setOnClickPendingIntent(R.id.widget_image, it) }
                        try {
                            mgr.updateAppWidget(id, views)
                        } catch (_: RuntimeException) { // too large for the binder: keep the previous frame
                        }
                    }
                    content.recycle()
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
        }
    }

    /** The data one refresh needs, read once per kind. */
    private class Shared(val app: DumbBoApp, val schedule: com.dumbbo.domain.SleepSchedule, val presence: Presence, val goal: Int, val momentsOnly: Boolean, val now: ZonedDateTime) {
        suspend fun load(kind: WidgetKind): Content = when {
            kind == WidgetKind.CLOCK -> {
                val habits = app.habitStore.habits.first()
                Content(
                    now = now,
                    timeline = TimelineGeometry.build(schedule, now),
                    fill = TimelineGeometry.fillStyle(presence),
                    dots = TimelineGeometry.reminderDots(habits, now.toLocalDate(), now.zone),
                )
            }
            kind == WidgetKind.STEPS -> {
                val day = now.toLocalDate().toEpochDay()
                val cached = WidgetCache.loadSteps(app, day)
                // Health Connect is read here too, so the widget works without the launcher UI.
                val fresh = try {
                    kotlinx.coroutines.withTimeoutOrNull(4_000L) { app.stepsSource.today(now) }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) { null }
                val steps = WidgetMath.mergeSteps(fresh, cached)
                if (fresh is StepsResult.Count) WidgetCache.saveSteps(app, fresh, day)
                Content(steps = steps, goal = goal)
            }
            kind == WidgetKind.MOOD -> {
                val score = MoodMath.dailyScores(app.moodStore.checkIns.first(), now.zone).entries.lastOrNull()?.value
                Content(
                    moodScore = score, moodPrompt = app.pendingStore.state.first().moodPending,
                    character = app.settings.settings.first().character,
                )
            }
            kind == WidgetKind.WALKMAN -> {
                // The Home view model keeps the cache current in launcher mode; without it, ask the media source once.
                if (momentsOnly) readNowPlaying()
                Content(walk = WidgetCache.loadWalkman(app))
            }
            else -> {
                val files = PhotoStore(app).list()
                Content(photoFile = files.getOrNull(WidgetMath.photoIndex(System.currentTimeMillis(), files.size)))
            }
        }
    }

    private fun Shared.readNowPlaying() {
        try {
            val src = app.mediaSource
            src.refreshAccess()
            val art = (src.albumArt.value)
            WidgetCache.saveWalkman(app, src.state.value, art)
            src.release()
        } catch (_: Exception) {
        } catch (_: LinkageError) {
        }
    }

    private class Content(
        val timeline: com.dumbbo.domain.Timeline? = null, val dots: List<Float> = emptyList(),
        val steps: StepsResult? = null, val moodScore: Double? = null, val moodPrompt: Boolean = false,
        val walk: WidgetDrawers.Walk? = null, val photoFile: File? = null,
        val fill: com.dumbbo.domain.FillStyle = com.dumbbo.domain.FillStyle.SOLID,
        val goal: Int = 10_000, val now: ZonedDateTime? = null,
        val character: com.dumbbo.domain.MascotCharacter = com.dumbbo.domain.MascotCharacter.PIKACHU,
    ) {
        fun recycle() { walk?.art?.recycle() }
    }

    private fun draw(context: Context, kind: WidgetKind, wPx: Int, hPx: Int, pal: WidgetPalette, c: Content): Bitmap {
        val (refW, refH) = when (kind) {
            WidgetKind.CLOCK -> WidgetRef.CLOCK_W to WidgetRef.CLOCK_H
            WidgetKind.STEPS -> WidgetRef.STEPS_W to WidgetRef.STEPS_H
            WidgetKind.WALKMAN -> WidgetRef.WALK_W to WidgetRef.WALK_H
            else -> WidgetRef.SQUARE to WidgetRef.SQUARE
        }
        val (w, h) = WidgetMath.fit(wPx, hPx)
        val k = Kit(context, w, h, WidgetMath.unit(w, h, refW, refH), pal)
        when {
            kind == WidgetKind.CLOCK -> WidgetDrawers.clock(k, c.now!!, c.timeline!!, c.dots, c.fill)
            kind == WidgetKind.STEPS -> WidgetDrawers.steps(k, c.steps, c.goal)
            kind == WidgetKind.MOOD -> WidgetDrawers.mood(k, context, c.moodScore, c.moodPrompt, c.character)
            kind == WidgetKind.WALKMAN -> WidgetDrawers.walkman(k, c.walk!!)
            else -> {
                val bmp = c.photoFile?.let { PhotoStore.decode(it, maxOf(w, h)) }
                try { WidgetDrawers.photo(k, bmp) } finally { bmp?.recycle() }
            }
        }
        return k.bmp
    }

    private fun describe(kind: WidgetKind): String = when (kind) {
        WidgetKind.CLOCK -> "DumbBo clock and day timeline. Tap to open."
        WidgetKind.STEPS -> "DumbBo steps. Tap to open."
        WidgetKind.MOOD -> "DumbBo mood. Tap to check in."
        WidgetKind.WALKMAN -> "DumbBo Walkman. Tap to open."
        WidgetKind.PHOTO -> "DumbBo photo. Tap to open."
    }

    /** Widget size in px from the host's options, scaled under the binder budget by [WidgetMath.fit] at draw time. */
    private fun sizeFor(context: Context, o: Bundle): Pair<Int, Int> {
        val d = context.resources.displayMetrics.density
        val wDp = o.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 0)
        val hDp = o.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 0)
        return (wDp * d).toInt() to (hDp * d).toInt()
    }

    /** Only the Walkman widget reacts to a tap: it opens Spotify (if installed). Every other widget does nothing. */
    private fun tap(context: Context, kind: WidgetKind): PendingIntent? {
        if (kind != WidgetKind.WALKMAN) return null
        val i = listOf("com.spotify.music", "com.spotify.lite")
            .firstNotNullOfOrNull { pkg -> runCatching { context.packageManager.getLaunchIntentForPackage(pkg) }.getOrNull() }
            ?: return null
        return PendingIntent.getActivity(context, REQ_TAP + kind.ordinal, i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }

    // ---- Minute tick for the clock widget: one inexact, non-waking alarm, re-armed each time it fires. ----

    private fun tickIntent(context: Context): PendingIntent = PendingIntent.getBroadcast(
        context, REQ_TICK,
        Intent(context, ClockWidgetProvider::class.java).setAction(ACTION_TICK),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    fun armTick(context: Context, nowMs: Long = System.currentTimeMillis()) {
        runCatching {
            context.getSystemService(AlarmManager::class.java).set(AlarmManager.RTC, nowMs + WidgetMath.msToNextMinute(nowMs), tickIntent(context))
        }
    }

    fun cancelTick(context: Context) {
        runCatching { context.getSystemService(AlarmManager::class.java).cancel(tickIntent(context)) }
    }
}
