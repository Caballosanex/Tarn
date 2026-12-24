package dev.asanchezbl.tarn.link

import androidx.glance.appwidget.updateAll
import com.google.android.gms.wearable.DataEvent
import com.google.android.gms.wearable.DataEventBuffer
import com.google.android.gms.wearable.MessageEvent
import com.google.android.gms.wearable.WearableListenerService
import dev.asanchezbl.tarn.Keeper
import dev.asanchezbl.tarn.Link
import dev.asanchezbl.tarn.Refresh
import dev.asanchezbl.tarn.Store
import dev.asanchezbl.tarn.forecast.Atlas
import dev.asanchezbl.tarn.widget.TarnWidget
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull

/** Listens to the watch: a changed list of places, or a question. Runs on the service's own background thread. */
class PhoneLink : WearableListenerService() {
    override fun onDataChanged(events: DataEventBuffer) {
        val store = Store.of(this)
        val home = store.shown.value.home
        val changed = events.filter { it.type == DataEvent.TYPE_CHANGED && it.dataItem.uri.path == Link.ATLAS }.map { Link.take(this, it.dataItem) }.any { it }
        if (!changed) return
        runBlocking {
            withTimeoutOrNull(25_000) {
                Link.publish(applicationContext)
                val now = store.shown.value.home
                if (now != null && now != home && Keeper.age(applicationContext, now) > 50 * 60_000) Refresh.now(applicationContext, now)
                else TarnWidget().updateAll(applicationContext)
            }
        }
    }

    override fun onMessageReceived(event: MessageEvent) {
        if (event.path != Link.ASK) return
        val id = event.data.decodeToString()
        runBlocking {
            withTimeoutOrNull(25_000) {
                // The question can arrive before the place it is about.
                val store = Store.of(applicationContext)
                var news = Link.collect(applicationContext)
                var tries = 0
                while (id.isNotEmpty() && id != Atlas.LIVE && store.shown.value.atlas.find(id) == null && tries++ < 4) { delay(700); news = Link.collect(applicationContext) || news }
                if (news) TarnWidget().updateAll(applicationContext)
                Link.publish(applicationContext)
                if (id.isEmpty()) return@withTimeoutOrNull
                // What we have goes out first, then something newer if it is worth fetching.
                store.shown.value.forecasts[id]?.let { Link.share(applicationContext, it, soon = true) }
                if (Keeper.age(applicationContext, id) > 20 * 60_000 && Keeper.refresh(applicationContext, id, quietly = true) == Keeper.Result.Done) {
                    store.shown.value.forecasts[id]?.let { Link.share(applicationContext, it, soon = true) }
                    TarnWidget().updateAll(applicationContext)
                }
            }
        }
    }
}
