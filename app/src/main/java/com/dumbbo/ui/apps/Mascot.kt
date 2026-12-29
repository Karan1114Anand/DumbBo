package com.dumbbo.ui.apps

import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.dumbbo.R
import com.dumbbo.domain.MascotCharacter

/** The chosen character, for everything that shows the mascot. */
internal val LocalCharacter = staticCompositionLocalOf { MascotCharacter.PIKACHU }

internal val MascotCharacter.drawableRes: Int
    get() = when (this) {
        MascotCharacter.PIKACHU -> R.drawable.pikachu
        MascotCharacter.MOCHI -> R.drawable.char_mochi
        MascotCharacter.ROBOT -> R.drawable.char_robot
        MascotCharacter.CAT -> R.drawable.char_cat
        MascotCharacter.CHICK -> R.drawable.char_chick
        MascotCharacter.GHOST -> R.drawable.char_ghost
        MascotCharacter.SPROUT -> R.drawable.char_sprout
        MascotCharacter.CLOUD -> R.drawable.char_cloud
        MascotCharacter.OCTOPUS -> R.drawable.char_octopus
        MascotCharacter.FLAME -> R.drawable.char_flame
        MascotCharacter.FROG -> R.drawable.char_frog
        MascotCharacter.PENGUIN -> R.drawable.char_penguin
        MascotCharacter.BUNNY -> R.drawable.char_bunny
        MascotCharacter.PANDA -> R.drawable.char_panda
        MascotCharacter.MUSHROOM -> R.drawable.char_mushroom
        MascotCharacter.STAR -> R.drawable.char_star
        MascotCharacter.CAPED -> R.drawable.char_caped
        MascotCharacter.SPEEDSTER -> R.drawable.char_speedster
        MascotCharacter.ROCKET -> R.drawable.char_rocket
        MascotCharacter.KNIGHT -> R.drawable.char_knight
        MascotCharacter.NINJA -> R.drawable.char_ninja
        MascotCharacter.RANGER -> R.drawable.char_ranger
    }

/** Size rule for the header mascot: as tall as allowed, narrower if the header leaves little room, else hidden. */
internal object MascotSize {
    const val MAX_HEIGHT_DP = 60f
    const val MIN_HEIGHT_DP = 28f

    fun widthDp(heightDp: Float, aspect: Float): Float = heightDp * aspect

    /**
     * Height in dp for [availableWidthDp] of free header width and a picture of [aspect] (width / height);
     * null = hide (too narrow to read as a picture).
     */
    fun heightDp(availableWidthDp: Float, aspect: Float): Float? {
        if (availableWidthDp.isNaN()) return null
        val h = minOf(MAX_HEIGHT_DP, availableWidthDp / aspect)
        return if (h >= MIN_HEIGHT_DP) h else null
    }
}

/** The chosen mascot, right-aligned in whatever header width [modifier] leaves it, full colour. Tap to change it. */
@Composable
internal fun HeaderMascot(onClick: () -> Unit, modifier: Modifier = Modifier) {
    BoxWithConstraints(modifier, contentAlignment = Alignment.CenterEnd) {
        val painter = painterResource(LocalCharacter.current.drawableRes)
        val aspect = painter.intrinsicSize.width / painter.intrinsicSize.height
        val h = MascotSize.heightDp(maxWidth.value, aspect) ?: return@BoxWithConstraints
        Image(
            painter,
            contentDescription = "Change character",
            contentScale = ContentScale.Fit,
            modifier = Modifier
                .size(width = MascotSize.widthDp(h, aspect).dp, height = h.dp)
                .clickable(role = Role.Button, onClick = onClick),
        )
    }
}
