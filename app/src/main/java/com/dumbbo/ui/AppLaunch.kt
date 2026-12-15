package com.dumbbo.ui

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import com.dumbbo.domain.AppEntry

/** Starts [app]'s launcher activity in its own task. Returns false if it could not be started. */
fun Context.launchApp(app: AppEntry): Boolean = runCatching {
    startActivity(
        Intent(Intent.ACTION_MAIN)
            .addCategory(Intent.CATEGORY_LAUNCHER)
            .setComponent(ComponentName(app.packageName, app.activityName))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED),
    )
}.isSuccess

/** Intent for another launcher's home activity, or its plain launch intent; null if neither exists. */
fun Context.originalLauncherIntent(pkg: String): Intent? {
    val home = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).setPackage(pkg)
    val component = home.resolveActivity(packageManager)
    val intent = if (component != null) home.setComponent(component) else packageManager.getLaunchIntentForPackage(pkg)
    return intent?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
}

/** Opens DumbBo's own notification-access toggle, else the general list. Never throws. */
fun openNotificationAccessSettings(context: android.content.Context) {
    val detail = android.content.Intent(android.provider.Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS)
        .putExtra(
            android.provider.Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME,
            android.content.ComponentName(context, com.dumbbo.app.DumbBoNotificationListener::class.java).flattenToString(),
        )
        .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
    val general = android.content.Intent(android.provider.Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
        .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
    if (runCatching { context.startActivity(detail) }.isSuccess) return
    val ignored = runCatching { context.startActivity(general) }
}
