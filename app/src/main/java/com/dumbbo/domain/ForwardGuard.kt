package com.dumbbo.domain

/**
 * Last check before handing Home to the original launcher. Forwarding hides every DumbBo screen,
 * so it is only allowed when the "Back to Simple" notification can be shown (otherwise the owner
 * could not get back to Simple), and not again within [DEBOUNCE_MILLIS] of the last forward
 * (guards against a launcher that bounces Home back to us).
 */
object ForwardGuard {
    const val DEBOUNCE_MILLIS = 500L

    fun shouldForward(
        action: HomeAction,
        notificationsUsable: Boolean,
        nowMillis: Long,
        lastForwardMillis: Long?,
    ): Boolean =
        action == HomeAction.FORWARD_TO_ORIGINAL &&
            notificationsUsable &&
            (lastForwardMillis == null || nowMillis - lastForwardMillis >= DEBOUNCE_MILLIS)

    enum class Decision { LAUNCH, ALREADY_FORWARDED, STAY }

    /**
     * Like [shouldForward], but tells a duplicate request inside the debounce window (the same hand-over
     * reached via focus collector, onResume and onNewIntent) from a real "stay": a duplicate must not
     * launch again and must not bring DumbBo's UI back while the first launch is still on its way.
     */
    fun decide(action: HomeAction, notificationsUsable: Boolean, nowMillis: Long, lastForwardMillis: Long?): Decision = when {
        action != HomeAction.FORWARD_TO_ORIGINAL || !notificationsUsable -> Decision.STAY
        lastForwardMillis != null && nowMillis - lastForwardMillis < DEBOUNCE_MILLIS -> Decision.ALREADY_FORWARDED
        else -> Decision.LAUNCH
    }
}
