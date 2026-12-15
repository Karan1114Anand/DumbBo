package com.dumbbo.data

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ResolveInfo
import android.provider.AlarmClock
import android.provider.MediaStore
import android.provider.Telephony
import android.telecom.TelecomManager
import com.dumbbo.domain.AppEntry
import com.dumbbo.domain.LauncherEntry
import com.dumbbo.domain.SleepEssentials

/** Package-manager queries behind [AppSource]. Slow (binder calls, label loading): call off the main thread. */
class InstalledApps(private val context: Context) : AppSource {
    private val pm: PackageManager get() = context.packageManager

    /** Last PackageManager.getChangedPackages sequence number seen, for [roleSignature]. */
    @Volatile private var changeSequence = 0

    private fun resolve(intent: Intent): List<ResolveInfo> =
        pm.queryIntentActivities(intent, 0)

    private fun packages(intent: Intent): Set<String> =
        resolve(intent).mapNotNull { it.activityInfo?.packageName }.toSet()

    private fun ResolveInfo.label(fallback: String): String =
        loadLabel(pm).toString().ifBlank { fallback }

    override fun launchable(): List<AppEntry> {
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val seen = HashSet<String>()
        val out = ArrayList<AppEntry>()
        for (ri in resolve(intent)) {
            val ai = ri.activityInfo ?: continue
            if (ai.packageName == context.packageName) continue
            if (!seen.add(ai.packageName)) continue
            out += AppEntry(ai.packageName, ri.label(ai.packageName), ai.name)
        }
        return out
    }

    override fun launchers(): List<LauncherEntry> =
        resolve(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)).mapNotNull { ri ->
            val ai = ri.activityInfo ?: return@mapNotNull null
            if (ai.packageName == context.packageName) null
            else LauncherEntry(ai.packageName, ri.label(ai.packageName), ai.name)
        }

    override fun essentials(): SleepEssentials {
        val phone = HashSet(packages(Intent(Intent.ACTION_DIAL)))
        defaultDialer()?.let { phone += it }
        val alarm = packages(Intent(AlarmClock.ACTION_SHOW_ALARMS))
        return SleepEssentials(alarm = alarm, phone = phone)
    }

    override fun defaultSmsPackage(): String? =
        runCatching { Telephony.Sms.getDefaultSmsPackage(context) }.getOrNull()

    override fun cameraPackages(): Set<String> {
        val capture = Intent(MediaStore.ACTION_IMAGE_CAPTURE)
        val default = pm.resolveActivity(capture, PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo?.packageName
        // With several cameras and no default, resolveActivity returns the system chooser ("android").
        if (default != null && default != "android") return setOf(default)
        return packages(capture)
    }

    override fun roleSignature(): String {
        pm.getChangedPackages(changeSequence)?.let { changeSequence = it.sequenceNumber }
        return "${defaultSmsPackage()}|${defaultDialer()}|$changeSequence"
    }

    private fun defaultDialer(): String? =
        context.getSystemService(TelecomManager::class.java)?.defaultDialerPackage
}
