package com.dumbbo.ui.moments

import org.junit.Assert.assertEquals
import org.junit.Test

class PreviewSlotsTest {
    @Test fun none_drawsFourEmptyBoxes() = assertEquals(listOf<String?>(null, null, null, null), MomentsLogic.previewSlots(emptyList()))

    @Test fun few_arePaddedToFour() = assertEquals(listOf("a", "b", null, null), MomentsLogic.previewSlots(listOf("a", "b")))

    @Test fun many_areAllKeptInOrder() {
        val ids = listOf("a", "b", "c", "d", "e", "f")
        assertEquals(ids, MomentsLogic.previewSlots(ids))
    }
}
