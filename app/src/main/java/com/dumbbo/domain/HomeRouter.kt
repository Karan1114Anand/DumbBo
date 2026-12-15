package com.dumbbo.domain

enum class HomeAction { STAY, FORWARD_TO_ORIGINAL }

object HomeRouter {
    fun onHomePressed(
        focus: FocusState,
        originalLauncher: String?,
        installedLaunchers: Set<String>,
    ): HomeAction =
        if (focus is FocusState.Normal && originalLauncher != null && originalLauncher in installedLaunchers) {
            HomeAction.FORWARD_TO_ORIGINAL
        } else {
            HomeAction.STAY
        }
}
