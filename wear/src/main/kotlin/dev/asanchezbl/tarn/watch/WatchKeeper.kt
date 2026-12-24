package dev.asanchezbl.tarn.watch

import android.content.Context
import android.util.Log
import androidx.wear.tiles.TileService
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.google.android.gms.wearable.DataEvent
import com.google.android.gms.wearable.DataEventBuffer
import com.google.android.gms.wearable.WearableListenerService
import dev.asanchezbl.tarn.Keeper
import dev.asanchezbl.tarn.Link
import dev.asanchezbl.tarn.Store
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull

/** Gets a forecast the cheap way first: what the phone has already sent, then the phone, then the network. */
object WatchKeeper {
    private const val FRESH = 45 * 60_000L

    /** Brings one place up to date. With [now], because somebody asked for it, only a forecast from this very moment will do. */
    suspend fun freshen(context: Context, id: String, now: Boolean = false): Boolean {
        val store = Store.of(context)
        if (!now) {
            Link.collect(context)
            if (Keeper.age(context, id) < FRESH) return true
        }
        val had = store.shown.value.forecasts[id]?.fetchedAt ?: 0
        // Asking the phone also keeps the position the same on both.
        if (Link.ask(context, id)) {
            withTimeoutOrNull(9_000) { store.shown.first { (it.forecasts[id]?.fetchedAt ?: 0) > had } }
            if (Keeper.age(context, id) < if (now) 20 * 60_000L else FRESH) return true
        }
        return Keeper.refresh(context, id) == Keeper.Result.Done
    }

    /** The tile and the watch face show the default place. */
    fun redraw(context: Context) {
        FacePicture.renew(context)
        runCatching { TileService.getUpdater(context).requestUpdate(LakeTile::class.java) }.onFailure { Log.i("Tarn", "no tile: ${it.message}") }
    }

    /** Tells the phone about a change made here, and shows it outside the app. */
    suspend fun placesChanged(context: Context) {
        Link.publish(context)
        redraw(context)
    }

    /** What was chosen on the phone also counts here. A watch on its own fetches for its tile. */
    fun mayFetch(context: Context): Boolean = Store.of(context).shown.value.atlas.run { background || allowedAt == 0L }

    /** For the tile, which has only a moment to answer and must not wait for a network. */
    fun freshenLater(context: Context) {
        if (!mayFetch(context)) return
        WorkManager.getInstance(context).enqueueUniqueWork(
            "freshen", ExistingWorkPolicy.KEEP,
            OneTimeWorkRequestBuilder<FreshenWorker>().setConstraints(
                Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).setRequiresBatteryNotLow(true).build(),
            ).build(),
        )
    }
}

class FreshenWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val home = Store.of(applicationContext).shown.value.home ?: return Result.success()
        if (WatchKeeper.freshen(applicationContext, home)) WatchKeeper.redraw(applicationContext)
        return Result.success()
    }
}

/** The phone has left something: a forecast, or a changed list of places. The system starts this even while the app is closed. */
class WatchLink : WearableListenerService() {
    override fun onDataChanged(events: DataEventBuffer) {
        val store = Store.of(this)
        val home = store.shown.value.home
        val changed = events.filter { it.type == DataEvent.TYPE_CHANGED }.sortedBy { if (it.dataItem.uri.path == Link.ATLAS) 0 else 1 }
            .map { Link.take(this, it.dataItem) to it.dataItem.uri.path }.filter { it.first }.map { it.second }
        if (changed.isEmpty()) return
        runBlocking {
            withTimeoutOrNull(8_000) {
                if (Link.ATLAS in changed) Link.publish(applicationContext)
                WatchKeeper.redraw(applicationContext)
            }
        }
        val now = store.shown.value.home
        if (now != home && now != null && store.shown.value.forecasts[now] == null) WatchKeeper.freshenLater(this)
    }
}
