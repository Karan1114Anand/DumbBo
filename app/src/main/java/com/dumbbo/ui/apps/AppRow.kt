package com.dumbbo.ui.apps

import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.dumbbo.data.AppIconLoader
import com.dumbbo.domain.AppEntry
import com.dumbbo.ui.theme.LocalPalette

internal val ICON_SIZE = 40.dp

/** Pill corner: a pill at the usual row height, a rounded box when large text makes the row taller. */
private val PILL_CORNER = 28.dp

/**
 * One app on the reel: coloured icon + mono label (up to 2 lines). One TalkBack button reading the label.
 * [highlighted] is read only while drawing, so the 1dp outline pill moves without recomposing rows.
 * The pill is filled with the page background so the backdrop lines never run through the selected label.
 */
@Composable
internal fun AppRow(
    app: AppEntry,
    iconLoader: AppIconLoader?,
    highlighted: () -> Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = LocalPalette.current
    val ink = palette.ink
    Box(
        modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clickable(role = Role.Button, onClick = onClick)
            .clearAndSetSemantics {
                contentDescription = app.label
                role = Role.Button
                onClick { onClick(); true }
            }
            .drawBehind {
                if (!highlighted()) return@drawBehind
                val sw = 1.dp.toPx()
                val half = sw / 2f
                val corner = minOf(PILL_CORNER.toPx(), size.height / 2f)
                // Paper/black fill masks the backdrop cassette lines behind the selected app.
                drawRoundRect(palette.background, Offset(half, half), Size(size.width - sw, size.height - sw), CornerRadius(corner))
                drawRoundRect(
                    ink, Offset(half, half), Size(size.width - sw, size.height - sw), CornerRadius(corner),
                    style = Stroke(sw),
                )
            }
            .padding(horizontal = 12.dp, vertical = 8.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            AppIcon(app, iconLoader)
            Spacer(Modifier.width(12.dp))
            Text(
                app.label,
                style = MaterialTheme.typography.bodyLarge,
                color = ink,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

/** The launcher icon, loaded off the main thread; an outlined square with the first letter meanwhile or on failure. */
@Composable
private fun AppIcon(app: AppEntry, iconLoader: AppIconLoader?) {
    val density = LocalDensity.current
    val sizePx = with(density) { ICON_SIZE.roundToPx() }
    // A cache hit shows at once (no placeholder frame while flinging); misses load off the main thread.
    val icon by produceState(iconLoader?.cached(app, sizePx), app, sizePx, iconLoader) {
        if (value == null) value = iconLoader?.icon(app, sizePx)
    }
    val bitmap = icon
    if (bitmap != null) {
        Image(bitmap, contentDescription = null, modifier = Modifier.size(ICON_SIZE))
    } else {
        val ink = LocalPalette.current.ink
        // Decorative (the row reads the label), so its letter is sized in dp: it must not outgrow the box at large font scales.
        val letterSize = with(density) { 18.dp.toSp() }
        Box(Modifier.size(ICON_SIZE).border(1.dp, ink), contentAlignment = Alignment.Center) {
            Text(
                ReelLayout.placeholderLetter(app.label),
                style = MaterialTheme.typography.labelLarge.copy(fontSize = letterSize, lineHeight = letterSize),
                color = ink,
                maxLines = 1,
            )
        }
    }
}
