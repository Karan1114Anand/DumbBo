package com.dumbbo.domain

enum class MomentsHomeAction { STAY, FORWARD_TO_ORIGINAL, OPEN_HOME_SETTINGS }

/**
 * Moments-only mode must never leave the owner without a launcher when DumbBo is still the default Home app:
 * a Home press goes to the original launcher, or (none stored) to the system's default Home app chooser.
 * Debounced like [ForwardGuard], so a launcher that bounces Home back never loops.
 */
object MomentsHomeRouter {
    fun route(isHomeIntent: Boolean, originalLauncher: String?, nowMillis: Long, lastForwardMillis: Long?): MomentsHomeAction = when {
        !isHomeIntent -> MomentsHomeAction.STAY
        lastForwardMillis != null && nowMillis - lastForwardMillis < ForwardGuard.DEBOUNCE_MILLIS -> MomentsHomeAction.STAY
        originalLauncher != null -> MomentsHomeAction.FORWARD_TO_ORIGINAL
        else -> MomentsHomeAction.OPEN_HOME_SETTINGS
    }
}
