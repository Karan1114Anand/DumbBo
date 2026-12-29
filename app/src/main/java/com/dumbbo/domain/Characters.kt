package com.dumbbo.domain

/** The mascot the owner can pick. [id] is what gets stored; never rename one. */
enum class MascotCharacter(val id: String, val displayName: String) {
    PIKACHU("pikachu", "Pikachu"),
    MOCHI("mochi", "Mochi"),
    ROBOT("robot", "Bolt"),
    CAT("cat", "Miso"),
    CHICK("chick", "Pip"),
    GHOST("ghost", "Wisp"),
    SPROUT("sprout", "Sprout"),
    CLOUD("cloud", "Nimbus"),
    OCTOPUS("octopus", "Inky"),
    FLAME("flame", "Ember"),
    FROG("frog", "Lily"),
    PENGUIN("penguin", "Waddle"),
    BUNNY("bunny", "Clover"),
    PANDA("panda", "Bao"),
    MUSHROOM("mushroom", "Truffle"),
    STAR("star", "Comet"),
    CAPED("caped", "Biscuit"),
    SPEEDSTER("speedster", "Zippy"),
    ROCKET("rocket", "Orbit"),
    KNIGHT("knight", "Pebble"),
    NINJA("ninja", "Moko"),
    RANGER("ranger", "Bramble"),
}

object Characters {
    fun byId(id: String?): MascotCharacter = MascotCharacter.entries.firstOrNull { it.id == id } ?: MascotCharacter.PIKACHU
}
