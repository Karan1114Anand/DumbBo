package com.dumbbo.ui.home

import androidx.compose.foundation.layout.size

object DotFont {
    const val W = 5
    const val H = 7

    private val BLANK = List(H) { ".".repeat(W) }

    private val GLYPHS: Map<Char, List<String>> = mapOf(
        // A plain closed ring: a slash or dots inside read as "8" or "Ø" at clock size.
        '0' to listOf(".###.", "#...#", "#...#", "#...#", "#...#", "#...#", ".###."),
        '1' to listOf("..#..", ".##..", "..#..", "..#..", "..#..", "..#..", ".###."),
        '2' to listOf(".###.", "#...#", "....#", "...#.", "..#..", ".#...", "#####"),
        '3' to listOf("#####", "...#.", "..#..", "...#.", "....#", "#...#", ".###."),
        '4' to listOf("...#.", "..##.", ".#.#.", "#..#.", "#####", "...#.", "...#."),
        '5' to listOf("#####", "#....", "####.", "....#", "....#", "#...#", ".###."),
        '6' to listOf("..##.", ".#...", "#....", "####.", "#...#", "#...#", ".###."),
        '7' to listOf("#####", "....#", "...#.", "..#..", ".#...", ".#...", ".#..."),
        '8' to listOf(".###.", "#...#", "#...#", ".###.", "#...#", "#...#", ".###."),
        '9' to listOf(".###.", "#...#", "#...#", ".####", "....#", "...#.", ".##.."),
        ':' to listOf(".....", "..#..", "..#..", ".....", "..#..", "..#..", "....."),
    )

    fun glyph(c: Char): List<String> = GLYPHS[c] ?: BLANK
}
