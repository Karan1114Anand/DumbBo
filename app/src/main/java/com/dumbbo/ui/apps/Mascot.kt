package com.dumbbo.ui.apps

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import com.dumbbo.R

/** Size rule for the header mascot: as tall as allowed, narrower if the header leaves little room, else hidden. */
internal object MascotSize {
    /** Width / height of `pikachu.png` (480 x 513). */
    const val ASPECT = 480f / 513f
    const val MAX_HEIGHT_DP = 60f
    const val MIN_HEIGHT_DP = 28f

    /** Height in dp for [availableWidthDp] of free header width; null = hide (too narrow to read as a picture). */
    fun heightDp(availableWidthDp: Float): Float? {
        if (availableWidthDp.isNaN()) return null
        val h = minOf(MAX_HEIGHT_DP, availableWidthDp / ASPECT)
        return if (h >= MIN_HEIGHT_DP) h else null
    }
}

/**
 * The owner's Pikachu, right-aligned in whatever header width [modifier] leaves it. Decorative: no
 * description, no click handling, full colour (images are the only coloured things).
 */
@Composable
internal fun HeaderMascot(modifier: Modifier = Modifier) {
    BoxWithConstraints(modifier, contentAlignment = Alignment.CenterEnd) {
        val h = MascotSize.heightDp(maxWidth.value) ?: return@BoxWithConstraints
        Image(
            painterResource(R.drawable.pikachu),
            contentDescription = null,
            contentScale = ContentScale.Fit,
            modifier = Modifier.size(width = (h * MascotSize.ASPECT).dp, height = h.dp),
        )
    }
}
