package com.dumbbo.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.dumbbo.ui.theme.AppTheme
import com.dumbbo.ui.theme.LocalPalette
import java.time.LocalTime
import java.util.Locale

/** [state] is null until the stored settings have loaded; only the header shows until then. */
@Composable
fun SettingsScreen(
    state: SettingsUiState?,
    vm: SettingsViewModel,
    onBack: () -> Unit,
    /** False when this build has no Moments backend: the MOMENTS section is hidden. */
    momentsConfigured: Boolean = false,
    onResetIdentity: () -> Unit = {},
) {
    val ink = LocalPalette.current.ink
    Column(
        Modifier.fillMaxSize().background(LocalPalette.current.background).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 16.dp),
    ) {
        Text(
            "← SETTINGS",
            style = MaterialTheme.typography.labelLarge,
            color = ink,
            modifier = Modifier.clickable(role = Role.Button, onClick = onBack).padding(vertical = 4.dp),
        )
        if (state != null) SettingsBody(state, vm, momentsConfigured, onResetIdentity)
    }
}

@Composable
private fun SettingsBody(state: SettingsUiState, vm: SettingsViewModel, momentsConfigured: Boolean, onResetIdentity: () -> Unit) {
    val ink = LocalPalette.current.ink
    val s = state.settings
    Column {
        if (state.saveFailed) {
            Spacer(Modifier.height(12.dp))
            Text("COULD NOT SAVE. TRY AGAIN.", style = MaterialTheme.typography.labelMedium, color = ink)
        }

        Section("THEME") {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AppTheme.values().forEach { t ->
                    Chip(t.label, selected = s.theme == t, onClick = { vm.setTheme(t) })
                }
            }
        }

        Section("NAME") {
            // Composed only once the stored settings arrived, so this starts from the real name. The field
            // then owns the text (no cursor jumps); blank edits are not stored (see SettingsViewModel.setName).
            var text by rememberSaveable { mutableStateOf(s.name) }
            val style = MaterialTheme.typography.bodyLarge.copy(color = ink)
            BasicTextField(
                value = text,
                onValueChange = { text = it; vm.setName(it) },
                singleLine = true,
                textStyle = style,
                cursorBrush = SolidColor(ink),
                modifier = Modifier.fillMaxWidth(),
                decorationBox = { inner ->
                    Box(Modifier.border(1.dp, ink).padding(horizontal = 12.dp, vertical = 10.dp)) {
                        if (text.isEmpty()) Text("your name", style = style)
                        inner()
                    }
                },
            )
        }

        Section("SLEEP SCHEDULE") {
            TimeStepperRow("BEDTIME", s.schedule.bedtime, vm::stepBedtimeHours, vm::stepBedtimeMinutes)
            Spacer(Modifier.height(12.dp))
            TimeStepperRow("WAKE", s.schedule.wake, vm::stepWakeHours, vm::stepWakeMinutes)
            ScheduleNote.forSchedule(s.schedule)?.let {
                Spacer(Modifier.height(12.dp))
                Text(it, style = MaterialTheme.typography.labelMedium, color = ink)
            }
        }

        Section("WATER INTERVAL") {
            Row(verticalAlignment = Alignment.CenterVertically) {
                StepButton("-") { vm.stepWater(-1) }
                ValueText("${s.waterIntervalHours}H")
                StepButton("+") { vm.stepWater(1) }
            }
        }

        Section("STEP GOAL") {
            Row(verticalAlignment = Alignment.CenterVertically) {
                StepButton("-") { vm.stepStepGoal(-1) }
                ValueText(String.format(java.util.Locale.US, "%,d", s.stepGoal))
                StepButton("+") { vm.stepStepGoal(1) }
            }
        }

        Section("UPI APP (SHOWN ON HOME)") {
            RadioRow("NONE", s.upiPackage == null) { vm.setUpiApp(null) }
            // Known UPI apps first; if none is installed, every app can be picked.
            val known = state.apps.filter { it.app.packageName in KNOWN_UPI }
            (known.ifEmpty { state.apps }).forEach { c ->
                RadioRow(c.app.label, s.upiPackage == c.app.packageName) { vm.setUpiApp(c.app.packageName) }
            }
        }

        Section("ORIGINAL LAUNCHER") {
            RadioRow("NONE", s.originalLauncher == null) { vm.setOriginalLauncher(null) }
            state.launchers.forEach { l ->
                RadioRow(l.label, s.originalLauncher == l.packageName, secondary = l.packageName) {
                    vm.setOriginalLauncher(l.packageName)
                }
            }
        }

        if (momentsConfigured) Section("MOMENTS") {
            CheckRow(if (s.momentsEnabled) "MOMENTS: ON" else "MOMENTS: OFF", s.momentsEnabled) { vm.setMomentsEnabled(!s.momentsEnabled) }
            CheckRow("SHOW PHOTO ON WIDGET", s.widgetShowPhoto) { vm.setWidgetShowPhoto(!s.widgetShowPhoto) }
            CheckRow("DAILY MOMENT REMINDER", s.momentsNudge) { vm.setMomentsNudge(!s.momentsNudge) }
            Spacer(Modifier.height(8.dp))
            var confirm by rememberSaveable { mutableStateOf(false) }
            if (!confirm) {
                Chip("RESET IDENTITY", selected = false, onClick = { confirm = true })
            } else {
                Text("RESET IDENTITY? FRIENDS AND PHOTOS GO.", style = MaterialTheme.typography.labelMedium, color = ink)
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Chip("YES", selected = false, onClick = { confirm = false; onResetIdentity() })
                    Chip("NO", selected = false, onClick = { confirm = false })
                }
            }
        }

        Section("MODE") {
            var confirmMode by rememberSaveable { mutableStateOf(false) }
            if (!confirmMode) {
                Chip("MOMENTS ONLY", selected = false, onClick = { confirmMode = true })
            } else {
                Text(
                    "MOMENTS ONLY? HOME, APPS, STEPS, MOOD, WATER AND HABITS STOP. FRIENDS AND MOMENTS STAY. If DumbBo is your Home app, Home will open your original launcher.",
                    style = MaterialTheme.typography.labelMedium, color = ink,
                )
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Chip("YES", selected = false, onClick = { confirmMode = false; vm.setAppMode(com.dumbbo.domain.AppMode.MOMENTS_ONLY) })
                    Chip("NO", selected = false, onClick = { confirmMode = false })
                }
            }
        }

        Section("ALLOWED APPS") {
            state.apps.forEach { choice ->
                CheckRow(choice.app.label, choice.allowed) { vm.toggleAllowed(choice.app.packageName) }
            }
        }
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun Section(title: String, content: @Composable () -> Unit) {
    val ink = LocalPalette.current.ink
    Spacer(Modifier.height(28.dp))
    Text(title, style = MaterialTheme.typography.labelLarge, color = ink)
    Box(Modifier.fillMaxWidth().padding(top = 6.dp, bottom = 12.dp).height(1.dp).background(ink))
    content()
}

@Composable
private fun Chip(label: String, selected: Boolean, onClick: () -> Unit) {
    val p = LocalPalette.current
    Text(
        label,
        style = MaterialTheme.typography.labelLarge,
        color = if (selected) p.background else p.ink,
        modifier = Modifier
            .border(1.dp, p.ink)
            .background(if (selected) p.ink else p.background)
            .clickable(role = Role.RadioButton, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 10.dp),
    )
}

@Composable
internal fun StepButton(label: String, onClick: () -> Unit) {
    val ink = LocalPalette.current.ink
    Box(
        Modifier.size(40.dp).border(1.dp, ink).clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Text(label, style = MaterialTheme.typography.titleMedium, color = ink) }
}

@Composable
internal fun ValueText(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleMedium,
        color = LocalPalette.current.ink,
        modifier = Modifier.padding(horizontal = 8.dp),
    )
}

/**
 * HH and MM are each a compact [-] value [+] group (40 + ~36 + 40 = ~116.dp). Two groups plus a 12.dp gap
 * is ~244.dp, inside the 280.dp usable on a 320.dp screen; FlowRow wraps MM below HH if text is scaled up.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun TimeStepperRow(label: String, time: LocalTime, onHours: (Int) -> Unit, onMinutes: (Int) -> Unit) {
    Text(label, style = MaterialTheme.typography.labelMedium, color = LocalPalette.current.ink)
    Spacer(Modifier.height(6.dp))
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            StepButton("-") { onHours(-1) }
            ValueText(String.format(Locale.ENGLISH, "%02d", time.hour))
            StepButton("+") { onHours(1) }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            StepButton("-") { onMinutes(-1) }
            ValueText(String.format(Locale.ENGLISH, "%02d", time.minute))
            StepButton("+") { onMinutes(1) }
        }
    }
}

@Composable
private fun RadioRow(label: String, selected: Boolean, secondary: String? = null, onClick: () -> Unit) {
    val ink = LocalPalette.current.ink
    Row(
        Modifier.fillMaxWidth().clickable(role = Role.RadioButton, onClick = onClick).padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(14.dp).border(1.dp, ink, CircleShape)
                .background(if (selected) ink else LocalPalette.current.background, CircleShape),
        )
        Spacer(Modifier.size(12.dp))
        Column(Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.bodyMedium, color = ink)
            if (secondary != null) Text(secondary, style = MaterialTheme.typography.labelSmall, color = ink)
        }
    }
}

@Composable
internal fun CheckRow(label: String, checked: Boolean, onClick: () -> Unit) {
    val ink = LocalPalette.current.ink
    Row(
        Modifier.fillMaxWidth().clickable(role = Role.Checkbox, onClick = onClick).padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(14.dp).border(1.dp, ink).background(if (checked) ink else LocalPalette.current.background),
        )
        Spacer(Modifier.size(12.dp))
        Text(label, style = MaterialTheme.typography.bodyMedium, color = ink, modifier = Modifier.weight(1f))
    }
}

private val KNOWN_UPI = setOf(
    "com.google.android.apps.nbu.paisa.user", "com.phonepe.app", "net.one97.paytm", "in.org.npci.upiapp",
    "in.amazon.mShop.android.shopping", "com.dreamplug.androidapp", "com.mobikwik_new", "com.freecharge.android",
    "com.csam.icici.bank.imobile", "com.sbi.upi", "com.axis.mobile", "com.snapwork.hdfc", "com.fampay.in",
    "money.super.payments", "com.whatsapp",
)
