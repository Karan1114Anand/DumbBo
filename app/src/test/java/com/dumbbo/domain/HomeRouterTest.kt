package com.dumbbo.domain

import java.time.Instant
import org.junit.Test
import org.junit.Assert.assertEquals

class HomeRouterTest {
    private val installed = setOf("com.orig.launcher", "com.other")

    @Test
    fun simple_stays() = assertEquals(
        HomeAction.STAY,
        HomeRouter.onHomePressed(FocusState.Simple, "com.orig.launcher", installed),
    )

    @Test
    fun countdown_stays() = assertEquals(
        HomeAction.STAY,
        HomeRouter.onHomePressed(FocusState.Countdown(Instant.EPOCH), "com.orig.launcher", installed),
    )

    @Test
    fun normal_withInstalledOriginal_staysBecauseForwardingIsOff() = assertEquals(
        HomeAction.STAY,
        HomeRouter.onHomePressed(FocusState.Normal, "com.orig.launcher", installed),
    )

    @Test
    fun normal_withNullOriginal_stays() = assertEquals(
        HomeAction.STAY,
        HomeRouter.onHomePressed(FocusState.Normal, null, installed),
    )

    @Test
    fun normal_withUninstalledOriginal_stays() = assertEquals(
        HomeAction.STAY,
        HomeRouter.onHomePressed(FocusState.Normal, "com.gone", installed),
    )

    @Test
    fun widgetSession_neverForwards() = assertEquals(
        HomeAction.STAY,
        HomeRouter.onHomePressed(FocusState.Normal, "com.orig.launcher", installed, widgetSession = true),
    )
}
