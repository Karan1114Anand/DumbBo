package com.dumbbo.ui.theme

import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Layout tokens shared by the Home page. */
object Tokens {
    /** The one horizontal content margin: every Home element starts and ends on it. */
    val PageMargin = 24.dp
    val Hairline = 1.dp
    val Emphasis = 2.dp
    /** Vertical breathing space between sections. */
    val Section = 12.dp
    val TileCorner = 12.dp
    /** Faint dot-grid texture. */
    val GridStep = 16.dp
    const val GridAlpha = 0.05f
    /** Glyph size inside rail icons. */
    val Glyph = 16.sp
}

/** Type scale: display = the dot-matrix clock; label = CAPS 11sp tracked; body = 13sp. */
object Type {
    val label = TextStyle(fontFamily = MonoFont, fontSize = 11.sp, letterSpacing = 1.2.sp)
    val labelStrong = label.copy(fontWeight = FontWeight.Medium)
    val body = TextStyle(fontFamily = MonoFont, fontSize = 13.sp)
    val bodyStrong = body.copy(fontWeight = FontWeight.Bold)
}
