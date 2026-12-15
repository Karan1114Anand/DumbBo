package com.dumbbo.domain

enum class HomeAction { STAY, FORWARD_TO_ORIGINAL }

/**
 * Owner's call (2026-12-16): Normal mode keeps DumbBo on screen (it then lists every app); a Home press never hands
 * over to the original launcher. The forward machinery stays in place but is switched off here.
 */
object HomeRouter {
    const val FORWARD_IN_NORMAL = false

    fun onHomePressed(
        focus: FocusState,
        originalLauncher: String?,
        installedLaunchers: Set<String>,
        widgetSession: Boolean = false,
    ): HomeAction =
        if (FORWARD_IN_NORMAL && !widgetSession && focus is FocusState.Normal && originalLauncher != null && originalLauncher in installedLaunchers) {
            HomeAction.FORWARD_TO_ORIGINAL
        } else {
            HomeAction.STAY
        }
}
