package com.dumbbo.ui.home

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.dumbbo.ui.theme.LocalPalette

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

@Composable
fun DotMatrixText(text: String, dotSize: Dp, modifier: Modifier = Modifier) {
    val ink = LocalPalette.current.ink
    val cols = if (text.isEmpty()) 0 else text.length * (DotFont.W + 1) - 1
    Canvas(modifier.size(dotSize * cols, dotSize * DotFont.H)) {
        val cell = dotSize.toPx()
        val r = cell * 0.42f
        text.forEachIndexed { i, ch ->
            val g = DotFont.glyph(ch)
            val x0 = i * (DotFont.W + 1)
            for (row in 0 until DotFont.H) for (col in 0 until DotFont.W) {
                if (g[row][col] == '#') {
                    drawCircle(
                        ink, r,
                        Offset((x0 + col + 0.5f) * cell, (row + 0.5f) * cell),
                    )
                }
            }
        }
    }
}
