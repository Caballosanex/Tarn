package dev.asanchezbl.tarn

import android.app.ActivityManager
import android.app.usage.UsageStatsManager
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.Uri
import android.os.PowerManager
import android.provider.Settings
import androidx.glance.appwidget.updateAll
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import dev.asanchezbl.tarn.widget.TarnWidget
import dev.asanchezbl.tarn.widget.TarnWidgetReceiver
import java.time.Duration
import java.time.LocalDateTime
import java.time.temporal.ChronoUnit

/** Fetches, then tells the widget and the watch. */
object Refresh {
    suspend fun now(context: Context, id: String, quietly: Boolean = false): Keeper.Result {
        val result = Keeper.refresh(context, id, quietly)
        val shown = Store.of(context).shown.value
        if (id == shown.home) TarnWidget().updateAll(context)
        if (result == Keeper.Result.Done && id == shown.home) shown.forecasts[id]?.let { Link.share(context, it, soon = !quietly) }
        return result
    }

    /** The list of places has changed on this phone. */
    suspend fun placesChanged(context: Context) {
        Link.publish(context)
        val shown = Store.of(context).shown.value
        TarnWidget().updateAll(context)
        shown.forecasts[shown.home]?.let { Link.share(context, it, soon = true) }
    }
}

/**
 * Work while the app is closed, as little as the job needs. WorkManager decides the moment, together with whatever
 * else the phone has to do, and holds back while it sleeps.
 */
object Background {
    fun hasWidget(context: Context): Boolean =
        AppWidgetManager.getInstance(context).getAppWidgetIds(ComponentName(context, TarnWidgetReceiver::class.java)).isNotEmpty()

    /** Call whenever the widget comes or goes, or the choice changes. Asking twice does no harm. */
    fun schedule(context: Context) {
        val manager = WorkManager.getInstance(context)
        val widget = hasWidget(context)
        if (!widget && !Store.of(context).background) { manager.cancelUniqueWork(NAME); return }
        val now = LocalDateTime.now()
        val request = if (widget) {
            // Just after the full hour, so the widget moves along the timeline. No conditions: moving needs no network.
            val next = now.truncatedTo(ChronoUnit.HOURS).plusHours(1).plusSeconds(20)
            PeriodicWorkRequestBuilder<HourlyWorker>(Duration.ofHours(1)).setInitialDelay(Duration.between(now, next))
        } else {
            PeriodicWorkRequestBuilder<HourlyWorker>(Duration.ofHours(3), Duration.ofHours(1)).setConstraints(
                Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).setRequiresBatteryNotLow(true).build(),
            )
        }
        manager.enqueueUniquePeriodicWork(NAME, ExistingPeriodicWorkPolicy.UPDATE, request.build())
    }

    /** Whether this is a good moment to use the network: there is one, and the owner is not saving data or battery. */
    fun mayFetch(context: Context, age: Long): Boolean {
        val net = context.getSystemService(ConnectivityManager::class.java)
        if (net.activeNetwork == null) return false
        if (net.isActiveNetworkMetered && net.restrictBackgroundStatus == ConnectivityManager.RESTRICT_BACKGROUND_STATUS_ENABLED) return false
        val saving = context.getSystemService(PowerManager::class.java).isPowerSaveMode
        return age > (if (saving) 180 else 50) * 60_000L
    }

    /** True when the system stops this app from working in the background, which only its owner can change. */
    fun restricted(context: Context): Boolean =
        context.getSystemService(ActivityManager::class.java).isBackgroundRestricted ||
            context.getSystemService(UsageStatsManager::class.java).appStandbyBucket >= UsageStatsManager.STANDBY_BUCKET_RESTRICTED

    fun settings(context: Context): Intent =
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    private const val NAME = "hourly"
}

class HourlyWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val context = applicationContext
        val store = Store.of(context)
        val home = store.shown.value.home
        if (home != null && store.background && Background.mayFetch(context, Keeper.age(context, home))) {
            if (Refresh.now(context, home, quietly = true) == Keeper.Result.Done) store.quietAt = System.currentTimeMillis()
        } else {
            // Redraw even without fresh data: the hour has changed.
            TarnWidget().updateAll(context)
        }
        return Result.success()
    }
}
