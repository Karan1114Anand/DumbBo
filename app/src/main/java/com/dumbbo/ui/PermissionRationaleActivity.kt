package com.dumbbo.ui

import android.graphics.Color
import android.os.Bundle
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.dumbbo.ui.theme.AppTheme
import com.dumbbo.ui.theme.DumbBoTheme
import com.dumbbo.ui.theme.LocalPalette

/** Health Connect's privacy rationale screen; the system opens it from the permission dialog. */
class PermissionRationaleActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val bars = SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT) // Paper background
        enableEdgeToEdge(statusBarStyle = bars, navigationBarStyle = bars)
        setContent {
            DumbBoTheme(AppTheme.PAPER) {
                val palette = LocalPalette.current
                Column(Modifier.fillMaxSize().background(palette.background).safeDrawingPadding().padding(20.dp)) {
                    Text(
                        "DumbBo reads your step count to show your progress. It stays on your phone.",
                        style = MaterialTheme.typography.bodyLarge,
                        color = palette.ink,
                    )
                    Spacer(Modifier.height(24.dp))
                    Text(
                        "BACK",
                        style = MaterialTheme.typography.labelLarge,
                        color = palette.ink,
                        modifier = Modifier.clickable(role = Role.Button) { finish() }.padding(vertical = 8.dp),
                    )
                }
            }
        }
    }
}
