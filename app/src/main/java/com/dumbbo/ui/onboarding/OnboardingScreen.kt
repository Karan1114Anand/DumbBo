package com.dumbbo.ui.onboarding

import android.app.NotificationManager
import android.app.role.RoleManager
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.Manifest
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.dumbbo.domain.AppMode
import com.dumbbo.ui.settings.CheckRow
import com.dumbbo.ui.settings.ScheduleNote
import com.dumbbo.ui.settings.StepButton
import com.dumbbo.ui.settings.TimeStepperRow
import com.dumbbo.ui.settings.ValueText
import com.dumbbo.ui.theme.LocalPalette

/** What the system currently says is granted; the activity calls this on resume. */
fun currentGranted(context: Context): Set<PermissionStep> {
    val out = HashSet<PermissionStep>()
    val roles = context.getSystemService(RoleManager::class.java)
    if (roles != null && roles.isRoleHeld(RoleManager.ROLE_HOME)) out += PermissionStep.HOME_ROLE
    val nm = context.getSystemService(NotificationManager::class.java)
    val permitted = ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
        PackageManager.PERMISSION_GRANTED
    if (permitted && nm != null && nm.areNotificationsEnabled()) out += PermissionStep.NOTIFICATIONS
    val listenerAccess = try {
        context.packageName in NotificationManagerCompat.getEnabledListenerPackages(context)
    } catch (e: Exception) {
        false
    }
    if (listenerAccess) out += PermissionStep.NOTIFICATION_ACCESS
    if (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) out += PermissionStep.CAMERA
    return out
}

@Composable
fun OnboardingScreen(
    state: OnboardingUiState,
    vm: OnboardingViewModel,
    onRequestHealth: () -> Unit = {},
    /** False when this build has no Moments backend: the Moments-only path says so instead of promising a feature. */
    momentsConfigured: Boolean = true,
) {
    val ink = LocalPalette.current.ink
    Column(Modifier.fillMaxSize().background(LocalPalette.current.background).padding(horizontal = 20.dp, vertical = 16.dp)) {
        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState())) {
            if (state.loading && state.step == OnboardingStep.APPS) {
                Question("WHICH APPS STAY AVAILABLE?") { Body("LOADING APPS...") }
            } else when (state.step) {
                OnboardingStep.MODE -> Question("HOW WILL YOU USE DUMBBO?") {
                    Body("As your launcher: Home, apps, steps, mood, water, habits and Moments. Or only for Moments with friends. You can switch later in Settings. DumbBo reports a random install id, its version and daily counts of Moments sent and received. No names or content.")
                    Spacer(Modifier.height(16.dp))
                    Action("USE AS LAUNCHER", Modifier.fillMaxWidth(), filled = true) { vm.chooseMode(AppMode.LAUNCHER) }
                    Spacer(Modifier.height(12.dp))
                    Action("MOMENTS ONLY", Modifier.fillMaxWidth()) { vm.chooseMode(AppMode.MOMENTS_ONLY) }
                }
                OnboardingStep.MOMENTS -> Question("MOMENTS") {
                    Body("Share a selfie and a rear photo with close friends. Photos are encrypted so only the people you send to can open them. Needs a sign-in, internet and camera.")
                    Spacer(Modifier.height(8.dp))
                    if (momentsConfigured) CheckRow(if (state.momentsOn) "TURN ON MOMENTS: YES" else "TURN ON MOMENTS: NO", state.momentsOn) { vm.setMomentsOn(!state.momentsOn) }
                    else Body("MOMENTS IS NOT SET UP IN THIS BUILD.")
                }
                OnboardingStep.NAME -> NameStep(state.name, vm::setName)
                OnboardingStep.WAKE -> Question("WHEN DO YOU WAKE UP?") {
                    TimeStepperRow("WAKE", state.wake, vm::stepWakeHours, vm::stepWakeMinutes)
                }
                OnboardingStep.BEDTIME -> Question("WHEN DO YOU GO TO BED?") {
                    TimeStepperRow("BEDTIME", state.bedtime, vm::stepBedtimeHours, vm::stepBedtimeMinutes)
                    ScheduleNote.forSchedule(state.schedule)?.let {
                        Spacer(Modifier.height(12.dp))
                        Text(it, style = MaterialTheme.typography.labelMedium, color = ink)
                    }
                }
                OnboardingStep.WATER -> Question("DRINK WATER EVERY") {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        StepButton("-") { vm.stepWater(-1) }
                        ValueText("${state.waterHours}H")
                        StepButton("+") { vm.stepWater(1) }
                    }
                }
                OnboardingStep.APPS -> Question("WHICH APPS STAY AVAILABLE?") {
                    Body("Ticked apps show up in Simple mode. You can change this later in Settings.")
                    Spacer(Modifier.height(8.dp))
                    state.apps.forEach { c -> CheckRow(c.app.label, c.allowed) { vm.toggleApp(c.app.packageName) } }
                }
                OnboardingStep.PERMISSIONS -> state.permission?.let { PermissionStepContent(it, state, vm, onRequestHealth) }
                OnboardingStep.DONE -> Question("ALL SET") {
                    Body("${if (state.mode == AppMode.MOMENTS_ONLY) "Moments" else "DumbBo"} is ready${if (state.name.isBlank()) "" else ", ${state.name.trim()}"}.")
                    if (state.saveFailed) {
                        Spacer(Modifier.height(12.dp))
                        Body("COULD NOT SAVE. PRESS FINISH TO TRY AGAIN.")
                    }
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            if (state.canBack) {
                Action("BACK", Modifier.weight(1f), onClick = vm::back)
            }
            when (state.step) {
                OnboardingStep.MODE -> Unit // the two choices above are the way forward
                OnboardingStep.DONE -> Action("FINISH", Modifier.weight(1f), enabled = !state.loading, filled = true, onClick = vm::finish)
                OnboardingStep.PERMISSIONS -> Action("SKIP", Modifier.weight(1f), onClick = vm::next)
                else -> Action("NEXT", Modifier.weight(1f), enabled = state.canNext && !(state.loading && state.step == OnboardingStep.APPS), filled = true, onClick = vm::next)
            }
        }
    }
}

@Composable
private fun NameStep(name: String, onName: (String) -> Unit) {
    val ink = LocalPalette.current.ink
    Question("WHAT SHOULD WE CALL YOU?") {
        val style = MaterialTheme.typography.bodyLarge.copy(color = ink)
        BasicTextField(
            value = name,
            onValueChange = onName,
            singleLine = true,
            textStyle = style,
            cursorBrush = SolidColor(ink),
            modifier = Modifier.fillMaxWidth(),
            decorationBox = { inner ->
                Box(Modifier.border(1.dp, ink).padding(horizontal = 12.dp, vertical = 10.dp)) {
                    if (name.isEmpty()) Text("your name", style = style)
                    inner()
                }
            },
        )
        Spacer(Modifier.height(8.dp))
        Body("A name or nickname is needed to continue.")
    }
}

@Composable
private fun PermissionStepContent(step: PermissionStep, state: OnboardingUiState, vm: OnboardingViewModel, onRequestHealth: () -> Unit) {
    val context = LocalContext.current
    val refresh = { vm.setGranted(currentGranted(context)) }
    val roleLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { refresh() }
    val notifLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { refresh() }
    val cameraLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { refresh() }
    val granted = step in state.granted
    var roleUnavailable by rememberSaveable { mutableStateOf(false) }
    var requestedNotif by rememberSaveable { mutableStateOf(false) }
    var requestedCamera by rememberSaveable { mutableStateOf(false) }
    when (step) {
        PermissionStep.HOME_ROLE -> Question("HOME BUTTON") {
            Body("Make DumbBo your Home app so the Home button opens it")
            Spacer(Modifier.height(16.dp))
            if (granted) Body("GRANTED") else {
                Action("MAKE DUMBBO HOME", Modifier.fillMaxWidth()) {
                    val roles = context.getSystemService(RoleManager::class.java)
                    val action = PermissionActions.homeRole(roles?.isRoleAvailable(RoleManager.ROLE_HOME) == true)
                    if (action == PermissionAction.REQUEST_ROLE && roles != null) {
                        try {
                            roleLauncher.launch(roles.createRequestRoleIntent(RoleManager.ROLE_HOME))
                        } catch (e: ActivityNotFoundException) {
                            roleUnavailable = true
                        }
                    } else {
                        roleUnavailable = true
                    }
                }
                if (roleUnavailable) {
                    Spacer(Modifier.height(12.dp))
                    Body("NOT AVAILABLE ON THIS PHONE. TAP SKIP.")
                }
            }
        }
        PermissionStep.CAMERA -> Question("CAMERA") {
            Body("Moments takes a selfie and a rear photo. The camera is only used while you post. This is optional: you can allow it later.")
            Spacer(Modifier.height(16.dp))
            if (granted) Body("GRANTED") else Action("ALLOW CAMERA", Modifier.fillMaxWidth()) {
                val rationale = context.findActivity()?.shouldShowRequestPermissionRationale(Manifest.permission.CAMERA) == true
                if (!requestedCamera || rationale) {
                    requestedCamera = true
                    cameraLauncher.launch(Manifest.permission.CAMERA)
                } else {
                    context.startActivity(
                        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).setData(android.net.Uri.fromParts("package", context.packageName, null)),
                    )
                }
            }
        }
        PermissionStep.NOTIFICATIONS -> Question("NOTIFICATIONS") {
            if (state.mode == AppMode.MOMENTS_ONLY) {
                Body("Needed for new-Moment alerts and the optional daily reminder. Optional: you can allow it later.")
            } else {
                Body("Needed for the Back to Simple control while in Normal mode")
                Spacer(Modifier.height(8.dp))
                Body("Without it, Normal mode cannot hand over to your old launcher, so DumbBo will stay on screen.")
            }
            Spacer(Modifier.height(16.dp))
            if (granted) Body("GRANTED") else Action("ALLOW NOTIFICATIONS", Modifier.fillMaxWidth()) {
                val held = ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
                    PackageManager.PERMISSION_GRANTED
                val rationale = context.findActivity()
                    ?.shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS) == true
                when (PermissionActions.notifications(held, requestedNotif, rationale)) {
                    PermissionAction.REQUEST_RUNTIME -> {
                        requestedNotif = true
                        notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                    }
                    else -> context.startActivity(
                        Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                            .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName),
                    )
                }
            }
        }
        PermissionStep.HEALTH_CONNECT -> Question("STEPS") {
            Body("Steps: DumbBo reads today's step count from Health Connect. It never leaves your phone.")
            Spacer(Modifier.height(16.dp))
            if (granted) Body("GRANTED") else if (state.healthUnavailable) {
                Body("NOT AVAILABLE ON THIS PHONE. TAP SKIP.")
            } else {
                Action("ALLOW STEPS", Modifier.fillMaxWidth()) { onRequestHealth() }
            }
        }
        PermissionStep.NOTIFICATION_ACCESS -> Question("WALKMAN") {
            Body("Walkman: DumbBo needs notification access to see what Spotify is playing. It does not read your messages.")
            Spacer(Modifier.height(16.dp))
            if (granted) Body("GRANTED") else {
                Action("OPEN NOTIFICATION ACCESS", Modifier.fillMaxWidth()) {
                    com.dumbbo.ui.openNotificationAccessSettings(context)
                }
            }
        }
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

@Composable
private fun Question(title: String, content: @Composable () -> Unit) {
    val ink = LocalPalette.current.ink
    Text(title, style = MaterialTheme.typography.titleMedium, color = ink)
    Box(Modifier.fillMaxWidth().padding(top = 6.dp, bottom = 16.dp).height(1.dp).background(ink))
    content()
}

@Composable
private fun Body(text: String) {
    Text(text, style = MaterialTheme.typography.bodyMedium, color = LocalPalette.current.ink)
}

@Composable
private fun Action(
    label: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    filled: Boolean = false,
    onClick: () -> Unit,
) {
    val p = LocalPalette.current
    val inverted = filled && enabled
    Text(
        label,
        style = MaterialTheme.typography.labelLarge,
        color = if (inverted) p.background else p.ink,
        textAlign = TextAlign.Center,
        modifier = modifier
            .border(1.dp, p.ink)
            .background(if (inverted) p.ink else p.background)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 12.dp),
    )
}
