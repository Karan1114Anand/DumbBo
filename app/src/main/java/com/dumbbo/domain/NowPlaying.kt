package com.dumbbo.domain

enum class MediaAccess { GRANTED, NOT_GRANTED }

sealed interface WalkmanState {
    data object NoAccess : WalkmanState
    data object Idle : WalkmanState
    data class Active(val nowPlaying: NowPlaying) : WalkmanState
}

/** Album art is held separately by the UI layer (Bitmap?) so this model stays JVM-testable. */
data class NowPlaying(
    val title: String,
    val artist: String,
    val durationMs: Long,
    val positionMs: Long,
    val positionUpdatedAtMs: Long,
    val speed: Float,
    val isPlaying: Boolean,
    val canPrevious: Boolean,
    val canNext: Boolean,
    val canSeek: Boolean,
)
