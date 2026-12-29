package com.dumbbo.domain

import org.junit.Assert.assertEquals
import org.junit.Test

class CharactersTest {
    @Test fun unknownOrMissingIdFallsBackToPikachu() {
        assertEquals(MascotCharacter.PIKACHU, Characters.byId(null))
        assertEquals(MascotCharacter.PIKACHU, Characters.byId(""))
        assertEquals(MascotCharacter.PIKACHU, Characters.byId("removed_in_a_later_version"))
    }

    @Test fun everyCharacterIsFoundByItsId() {
        for (c in MascotCharacter.entries) assertEquals(c, Characters.byId(c.id))
    }

    @Test fun twentyTwoCharactersWithDistinctIdsAndNames() {
        assertEquals(22, MascotCharacter.entries.size)
        assertEquals(22, MascotCharacter.entries.map { it.id }.toSet().size)
        assertEquals(22, MascotCharacter.entries.map { it.displayName }.toSet().size)
    }
}
