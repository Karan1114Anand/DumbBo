package com.dumbbo.ui.apps

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.dumbbo.domain.MascotCharacter
import com.dumbbo.ui.theme.LocalPalette

/** Grid of every character; the current one is outlined. Picking one closes the picker. */
@Composable
internal fun CharacterPicker(onPick: (MascotCharacter) -> Unit, onBack: () -> Unit) {
    val p = LocalPalette.current
    val current = LocalCharacter.current
    Column(Modifier.fillMaxSize().background(p.background).padding(horizontal = 20.dp, vertical = 16.dp)) {
        Text(
            "← CHARACTER",
            style = MaterialTheme.typography.labelLarge,
            color = p.ink,
            modifier = Modifier
                .heightIn(min = 48.dp)
                .clickable(role = Role.Button, onClick = onBack)
                .wrapContentHeight(Alignment.CenterVertically),
        )
        LazyVerticalGrid(
            columns = GridCells.Adaptive(96.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.fillMaxSize().padding(top = 16.dp),
        ) {
            items(MascotCharacter.entries, key = { it.id }) { c ->
                Column(
                    Modifier
                        .fillMaxWidth()
                        .border(if (c == current) 2.dp else 0.dp, if (c == current) p.ink else p.background)
                        .semantics { selected = c == current }
                        .clickable(role = Role.RadioButton) { onPick(c) }
                        .padding(8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Image(
                        painterResource(c.drawableRes),
                        contentDescription = null,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxWidth().aspectRatio(1f),
                    )
                    Text(c.displayName.uppercase(), style = MaterialTheme.typography.labelSmall, color = p.ink, maxLines = 1)
                }
            }
        }
    }
}
