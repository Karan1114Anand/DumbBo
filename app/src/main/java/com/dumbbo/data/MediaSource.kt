package com.dumbbo.data

import android.graphics.Bitmap
import com.dumbbo.domain.WalkmanState
import kotlinx.coroutines.flow.StateFlow

/** The Walkman's view of the current Spotify session, and its transport controls. */
interface MediaSource {
    val state: StateFlow<WalkmanState>
    val albumArt: StateFlow<Bitmap?>

    /** Re-checks whether notification access is granted and updates [state]. */
    fun refreshAccess()

    /** Drops all platform listeners; [refreshAccess] registers them again. Never throws. */
    fun release()

    fun play()
    fun pause()
    fun next()
    fun previous()
    fun seekTo(positionMs: Long)
}
