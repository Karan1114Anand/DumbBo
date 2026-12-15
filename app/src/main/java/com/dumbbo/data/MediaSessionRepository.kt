package com.dumbbo.data

import android.content.ComponentName
import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import androidx.annotation.MainThread
import androidx.core.app.NotificationManagerCompat
import com.dumbbo.app.DumbBoNotificationListener
import com.dumbbo.domain.NowPlaying
import com.dumbbo.domain.SpotifyFilter
import com.dumbbo.domain.WalkmanState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** BUFFERING counts as playing only while the speed is positive. */
internal fun isPlayingState(state: Int, speed: Float): Boolean = when (state) {
    PlaybackState.STATE_PLAYING -> true
    PlaybackState.STATE_BUFFERING -> speed > 0f
    else -> false
}

/** MediaMetadata.getLong returns 0 when the key is absent; any non-positive duration means unknown (-1). */
internal fun normalizeDuration(durationMs: Long): Long = if (durationMs > 0L) durationMs else -1L

/** Clamps a seek target to >= 0 and, when the duration is known, to the duration. */
internal fun clampSeek(positionMs: Long, durationMs: Long): Long {
    val nonNegative = positionMs.coerceAtLeast(0L)
    return if (durationMs > 0L) nonNegative.coerceAtMost(durationMs) else nonNegative
}

/** Identity of the current art: the same track and bitmap size mean the same picture. */
internal fun artKey(title: CharSequence?, artist: CharSequence?, durationMs: Long, width: Int, height: Int): String =
    "${title ?: ""}\u0000${artist ?: ""}\u0000$durationMs\u0000${width}x$height"

internal fun toNowPlaying(
    title: CharSequence?,
    artist: CharSequence?,
    durationMs: Long,
    position: Long,
    updatedAt: Long,
    speed: Float,
    state: Int,
    actions: Long,
): NowPlaying = NowPlaying(
    title = title?.toString()?.takeIf { it.isNotBlank() } ?: "UNKNOWN",
    artist = artist?.toString() ?: "",
    durationMs = normalizeDuration(durationMs),
    positionMs = position,
    positionUpdatedAtMs = updatedAt,
    speed = speed,
    isPlaying = isPlayingState(state, speed),
    canPrevious = actions and PlaybackState.ACTION_SKIP_TO_PREVIOUS != 0L,
    canNext = actions and PlaybackState.ACTION_SKIP_TO_NEXT != 0L,
    canSeek = actions and PlaybackState.ACTION_SEEK_TO != 0L,
)

/**
 * Follows the active Spotify media session. Needs notification access (granted by the user) and no
 * notification content. Call [refreshAccess] on resume and [release] when done.
 */
class MediaSessionRepository(
    context: Context,
    @Suppress("unused") private val scope: CoroutineScope,
) : MediaSource {
    private val appContext = context.applicationContext
    private val handler = Handler(Looper.getMainLooper())
    private val listenerComponent = ComponentName(appContext, DumbBoNotificationListener::class.java)

    private val _state = MutableStateFlow<WalkmanState>(WalkmanState.NoAccess)
    override val state: StateFlow<WalkmanState> = _state
    private val _albumArt = MutableStateFlow<Bitmap?>(null)
    override val albumArt: StateFlow<Bitmap?> = _albumArt

    private var sessionManager: MediaSessionManager? = null
    private var sessionsListener: MediaSessionManager.OnActiveSessionsChangedListener? = null
    private var controller: MediaController? = null

    private val callback = object : MediaController.Callback() {
        override fun onMetadataChanged(metadata: MediaMetadata?) = publish()
        override fun onPlaybackStateChanged(state: PlaybackState?) = publish()
        override fun onSessionDestroyed() = refresh()
    }

    /** Call on the main thread (e.g. on resume); callbacks are also delivered on the main handler. */
    @MainThread
    override fun refreshAccess() = refresh()

    /** Unregisters every listener and drops the controller; safe to call repeatedly. */
    override fun release() {
        unregisterSessions()
        detachController()
    }

    private fun hasAccess(): Boolean = try {
        appContext.packageName in NotificationManagerCompat.getEnabledListenerPackages(appContext)
    } catch (e: Exception) {
        false
    } catch (e: LinkageError) {
        false
    }

    private fun refresh() {
        if (!hasAccess()) {
            release()
            _state.value = WalkmanState.NoAccess
            clearArt()
            return
        }
        try {
            val manager = sessionManager
                ?: (appContext.getSystemService(Context.MEDIA_SESSION_SERVICE) as? MediaSessionManager)
                    ?.also { sessionManager = it }
                ?: run { setIdle(); return }
            registerSessions(manager)
            attachBest(manager.getActiveSessions(listenerComponent))
        } catch (e: SecurityException) {
            release()
            _state.value = WalkmanState.NoAccess
            clearArt()
        } catch (e: Exception) {
            detachController()
            setIdle()
        } catch (e: LinkageError) {
            detachController()
            setIdle()
        }
    }

    /** Idempotent: a no-op when a listener is already registered. */
    private fun registerSessions(manager: MediaSessionManager) {
        if (sessionsListener != null) return
        val listener = MediaSessionManager.OnActiveSessionsChangedListener { list ->
            try {
                attachBest(list)
            } catch (e: SecurityException) {
                release()
                _state.value = WalkmanState.NoAccess
                clearArt()
            } catch (e: Exception) {
                detachController()
                setIdle()
            } catch (e: LinkageError) {
                detachController()
                setIdle()
            }
        }
        manager.addOnActiveSessionsChangedListener(listener, listenerComponent, handler)
        sessionsListener = listener
    }

    private fun unregisterSessions() {
        val listener = sessionsListener ?: return
        sessionsListener = null
        try {
            sessionManager?.removeOnActiveSessionsChangedListener(listener)
        } catch (e: Exception) {
            // Already gone or access revoked; nothing left to release.
        } catch (e: LinkageError) {
            // Platform API missing on this device; nothing was registered.
        }
    }

    private fun detachController() {
        val old = controller ?: return
        controller = null
        try {
            old.unregisterCallback(callback)
        } catch (e: Exception) {
            // Session already destroyed; the callback died with it.
        } catch (e: LinkageError) {
            // Platform API missing; nothing to unregister.
        }
    }

    private fun attachBest(sessions: List<MediaController>?) {
        val list = sessions.orEmpty()
        val candidates = list.map {
            SpotifyFilter.Candidate(
                it.packageName,
                isPlayingState(it.playbackState?.state ?: PlaybackState.STATE_NONE, it.playbackState?.playbackSpeed ?: 0f),
            )
        }
        val picked = SpotifyFilter.pick(candidates)
        // The first equal candidate is exactly the one pick() returned (it takes the first match).
        val chosen = picked?.let { p -> candidates.indexOf(p).takeIf { it >= 0 }?.let { list[it] } }
        if (chosen == null) {
            detachController()
            setIdle()
            return
        }
        if (controller?.sessionToken != chosen.sessionToken) {
            detachController()
            chosen.registerCallback(callback, handler)
            controller = chosen
        }
        publish()
    }

    private var artKey: String? = null

    private fun clearArt() {
        artKey = null
        _albumArt.value = null
    }

    /**
     * Copies and emits only when the value key changes. The metadata comes from a binder call, so its
     * Bitmap is a fresh object each time and identity is useless. A failed copy leaves the key unset so
     * the next publish retries.
     */
    private fun updateArt(source: Bitmap?, title: CharSequence?, artist: CharSequence?, durationMs: Long) {
        val key = if (source == null || source.isRecycled) null
        else artKey(title, artist, durationMs, source.width, source.height)
        if (key == null) {
            clearArt()
            return
        }
        if (key == artKey) return
        try {
            // Keep the copy: we must never hold or recycle an instance owned by the metadata.
            _albumArt.value = source!!.copy(Bitmap.Config.ARGB_8888, false)
            artKey = key
        } catch (e: OutOfMemoryError) {
            _albumArt.value = null
            artKey = null
        }
    }

    private fun setIdle() {
        _state.value = WalkmanState.Idle
        clearArt()
    }

    private fun publish() {
        val c = controller ?: return
        try {
            val meta = c.metadata
            val ps = c.playbackState
            if (ps == null && meta == null) {
                setIdle()
                return
            }
            val state = ps?.state ?: PlaybackState.STATE_NONE
            _state.value = WalkmanState.Active(
                toNowPlaying(
                    title = meta?.getText(MediaMetadata.METADATA_KEY_TITLE),
                    artist = meta?.getText(MediaMetadata.METADATA_KEY_ARTIST),
                    durationMs = meta?.getLong(MediaMetadata.METADATA_KEY_DURATION) ?: -1L,
                    position = ps?.position ?: 0L,
                    updatedAt = ps?.lastPositionUpdateTime ?: 0L,
                    speed = ps?.playbackSpeed ?: 0f,
                    state = state,
                    actions = ps?.actions ?: 0L,
                ),
            )
            updateArt(
                meta?.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)
                    ?: meta?.getBitmap(MediaMetadata.METADATA_KEY_ART),
                meta?.getText(MediaMetadata.METADATA_KEY_TITLE),
                meta?.getText(MediaMetadata.METADATA_KEY_ARTIST),
                meta?.getLong(MediaMetadata.METADATA_KEY_DURATION) ?: -1L,
            )
        } catch (e: SecurityException) {
            _state.value = WalkmanState.NoAccess
            clearArt()
        } catch (e: Exception) {
            setIdle()
        } catch (e: LinkageError) {
            setIdle()
        }
    }

    private fun actions(): Long = try {
        controller?.playbackState?.actions ?: 0L
    } catch (e: Exception) {
        0L // No readable state means no command is allowed.
    }

    private inline fun guarded(block: () -> Unit) {
        try {
            block()
        } catch (e: Exception) {
            // A transport command is best-effort; a dead session just ignores it.
        } catch (e: LinkageError) {
            // Platform API missing; ignore the command.
        }
    }

    override fun play() = guarded { controller?.transportControls?.play() }
    override fun pause() = guarded { controller?.transportControls?.pause() }

    override fun next() = guarded {
        if (actions() and PlaybackState.ACTION_SKIP_TO_NEXT != 0L) controller?.transportControls?.skipToNext()
    }

    override fun previous() = guarded {
        if (actions() and PlaybackState.ACTION_SKIP_TO_PREVIOUS != 0L) controller?.transportControls?.skipToPrevious()
    }

    override fun seekTo(positionMs: Long) = guarded {
        if (actions() and PlaybackState.ACTION_SEEK_TO != 0L) controller?.transportControls?.seekTo(
            clampSeek(positionMs, controller?.metadata?.getLong(MediaMetadata.METADATA_KEY_DURATION) ?: -1L),
        )
    }
}
