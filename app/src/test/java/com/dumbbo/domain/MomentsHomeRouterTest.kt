package com.dumbbo.domain

import org.junit.Assert.assertEquals
import org.junit.Test

class MomentsHomeRouterTest {
    @Test fun appIconStartShowsTheSlimRoot() =
        assertEquals(MomentsHomeAction.STAY, MomentsHomeRouter.route(false, "com.other", 10_000, null))

    @Test fun homePressForwardsToOriginalLauncher() =
        assertEquals(MomentsHomeAction.FORWARD_TO_ORIGINAL, MomentsHomeRouter.route(true, "com.other", 10_000, null))

    @Test fun noOriginalLauncherOpensHomeChooser() =
        assertEquals(MomentsHomeAction.OPEN_HOME_SETTINGS, MomentsHomeRouter.route(true, null, 10_000, null))

    @Test fun bounceWithinDebounceStaysSoItNeverLoops() {
        assertEquals(MomentsHomeAction.STAY, MomentsHomeRouter.route(true, "com.other", 10_100, 10_000))
        assertEquals(MomentsHomeAction.STAY, MomentsHomeRouter.route(true, null, 10_100, 10_000))
        assertEquals(MomentsHomeAction.FORWARD_TO_ORIGINAL, MomentsHomeRouter.route(true, "com.other", 10_500, 10_000))
    }
}
