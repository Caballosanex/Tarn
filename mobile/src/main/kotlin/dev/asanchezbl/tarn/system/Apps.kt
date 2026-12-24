package dev.asanchezbl.tarn.system

import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ResolveInfo
import android.provider.AlarmClock

/** The phone's own clock app. Everything here is explicit, so a tap opens the app directly. */
class Apps(private val context: Context) {
    private val packages: PackageManager = context.packageManager

    /** Opens the default clock app, the one that answers "show alarms". */
    fun clock(): PendingIntent? = clockPackage()?.let(packages::getLaunchIntentForPackage)?.let { pending(1, it) }

    fun alarms(): PendingIntent? = packages.resolveActivity(Intent(AlarmClock.ACTION_SHOW_ALARMS), PackageManager.MATCH_DEFAULT_ONLY)
        ?.component()?.let { pending(2, Intent(AlarmClock.ACTION_SHOW_ALARMS).setComponent(it).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        ?: clock()

    private fun clockPackage(): String? {
        val show = Intent(AlarmClock.ACTION_SHOW_ALARMS)
        val best = packages.resolveActivity(show, PackageManager.MATCH_DEFAULT_ONLY)?.component()?.packageName
        // With two clocks and no default, Android answers with its own chooser. Take the first real one.
        return best ?: packages.queryIntentActivities(show, PackageManager.MATCH_DEFAULT_ONLY).firstOrNull()?.activityInfo?.packageName
    }

    private fun ResolveInfo.component(): ComponentName? =
        activityInfo?.takeIf { it.packageName != "android" }?.let { ComponentName(it.packageName, it.name) }

    private fun pending(code: Int, intent: Intent): PendingIntent =
        PendingIntent.getActivity(context, code, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
}
