package dev.asanchezbl.tarn

import android.content.Context
import android.net.Uri
import android.util.Log
import com.google.android.gms.wearable.DataItem
import com.google.android.gms.wearable.DataMapItem
import com.google.android.gms.wearable.PutDataMapRequest
import com.google.android.gms.wearable.Wearable
import dev.asanchezbl.tarn.forecast.Atlas
import dev.asanchezbl.tarn.forecast.Snapshot
import java.io.ByteArrayOutputStream
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeoutOrNull

/**
 * The line between the phone and the watch, through the Wearable Data Layer. Both leave their list of places there
 * and merge what the other one left; the phone also leaves its forecasts. The system carries the data over when the
 * two can reach each other, together with everything else it has to send, so there is no polling and no connection
 * of our own. Nothing here is required: without a partner every call quietly does nothing.
 */
object Link {
    const val ATLAS = "/atlas"
    const val FORECAST = "/forecast"
    const val ASK = "/ask"
    private const val BODY = "gzip"

    /** Shares the list of places. The same list twice is not sent twice, so the two never answer each other in circles. */
    suspend fun publish(context: Context) = quietly { put(context, ATLAS, Store.of(context).shown.value.atlas.encode(), true) }

    /** Shares a forecast. In the background it may wait up to half an hour for the next time the radio is on anyway. */
    suspend fun share(context: Context, s: Snapshot, soon: Boolean) = quietly { put(context, "$FORECAST/${s.id}", s.encode(), soon) }

    /** Takes back what was shared about a place that is gone. */
    suspend fun forget(context: Context, id: String) = quietly { Wearable.getDataClient(context).deleteDataItems(Uri.parse("wear:$FORECAST/$id")).await() }

    private suspend fun put(context: Context, path: String, text: String, soon: Boolean) {
        val request = PutDataMapRequest.create(path).apply { dataMap.putByteArray(BODY, pack(text)) }.asPutDataRequest()
        Wearable.getDataClient(context).putDataItem(if (soon) request.setUrgent() else request).await()
    }

    /** Reads everything the partner has left. True when it changed something here. */
    suspend fun collect(context: Context): Boolean = quietly {
        val items = Wearable.getDataClient(context).dataItems.await()
        try {
            // Places first, so that forecasts for new ones are welcome.
            items.sortedBy { if (it.uri.path == ATLAS) 0 else 1 }.map { take(context, it) }.any { it }
        } finally {
            items.release()
        }
    } ?: false

    /** Takes in one item. True when it changed something here. */
    fun take(context: Context, item: DataItem): Boolean {
        val path = item.uri.path ?: return false
        val text = DataMapItem.fromDataItem(item).dataMap.getByteArray(BODY)?.let(::unpack) ?: return false
        return when {
            path == ATLAS -> Atlas.decode(text)?.let(Store.of(context)::merge)
            path.startsWith("$FORECAST/") -> Snapshot.decode(text)?.let(Store.of(context)::offer)
            else -> null
        } ?: false
    }

    /** Asks the partner to refresh a place and share it, or with an empty [id] only for its list. True when somebody was there to hear it. */
    suspend fun ask(context: Context, id: String): Boolean = quietly {
        val near = Wearable.getNodeClient(context).connectedNodes.await()
        for (n in near) Wearable.getMessageClient(context).sendMessage(n.id, ASK, id.toByteArray()).await()
        near.isNotEmpty()
    } ?: false

    fun pack(text: String): ByteArray = ByteArrayOutputStream().also { out -> GZIPOutputStream(out).use { it.write(text.toByteArray()) } }.toByteArray()

    fun unpack(bytes: ByteArray): String? = runCatching { GZIPInputStream(bytes.inputStream()).use { it.readBytes() }.decodeToString() }.getOrNull()

    /** Never holds anything up for long. What has not been delivered by then is still on its way in the system. */
    private suspend fun <T> quietly(block: suspend () -> T): T? = try {
        withTimeoutOrNull(6_000) { block() }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.i("Tarn", "no partner device: ${e.message}")
        null
    }
}
