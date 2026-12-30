package com.dumbbo.domain

import org.junit.Assert.assertEquals
import org.junit.Test

class DockOrderTest {
    private val items = Dock.DEFAULT_ORDER.map { DockItem(it, AppEntry(it, it, it)) }
    private fun labels(order: List<String>) = Dock.arrange(items, order).map { it.label }

    @Test fun noOrder_keepsDefault() = assertEquals(Dock.DEFAULT_ORDER, labels(emptyList()))

    @Test fun swap_tradesTwoPlaces() =
        assertEquals(listOf("camera", "whatsapp", "upi", "phone"), labels(Dock.swapped(emptyList(), "phone", "camera")))

    @Test fun swapTwice_restores() =
        assertEquals(Dock.DEFAULT_ORDER, Dock.swapped(Dock.swapped(emptyList(), "upi", "phone"), "upi", "phone"))
}
