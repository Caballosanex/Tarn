package dev.asanchezbl.tarn

import android.content.Context
import android.util.Log
import dev.asanchezbl.tarn.forecast.Atlas
import dev.asanchezbl.tarn.forecast.FallbackProvider
import dev.asanchezbl.tarn.forecast.Finder
import dev.asanchezbl.tarn.forecast.Found
import dev.asanchezbl.tarn.forecast.Http
import dev.asanchezbl.tarn.forecast.MetNorway
import dev.asanchezbl.tarn.forecast.Nominatim
import dev.asanchezbl.tarn.forecast.OpenMeteo
import dev.asanchezbl.tarn.forecast.Snapshot
import dev.asanchezbl.tarn.place.Places
import java.time.LocalTime
import java.time.ZoneId
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Keeps the forecasts fresh. The phone and the watch each have one, so neither needs the other. */
object Keeper {
    enum class Result { Done, NoPosition, NoForecast }

    private val http = Http.Url("Tarn/1.0 (dev.asanchezbl.tarn)")
    private val weather = FallbackProvider(listOf(OpenMeteo(http), MetNorway(http)))
    private val one = Mutex()

    val finder = Finder(http)

    /**
     * Fetches the forecast for one place and saves it. For [Atlas.LIVE] it finds the device first; the last known
     * position is used if there is no new one. [quietly] is for work in the background.
     */
    suspend fun refresh(context: Context, id: String, quietly: Boolean = false): Result = one.withLock {
        val store = Store.of(context)
        val old = store.shown.value.forecasts[id]
        val saved = store.shown.value.atlas.find(id)
        val places = Places(context, Nominatim(http))
        val here = if (id == Atlas.LIVE) places.current(quietly) else null
        val latitude = saved?.latitude ?: here?.latitude ?: old?.latitude ?: return Result.NoPosition
        val longitude = saved?.longitude ?: here?.longitude ?: old?.longitude ?: return Result.NoPosition
        val zone = saved?.zone?.let { runCatching { ZoneId.of(it) }.getOrNull() } ?: ZoneId.systemDefault()
        val days = try {
            weather.week(latitude, longitude, zone)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w("Tarn", "no forecast", e)
            return Result.NoForecast
        }
        val name = saved?.name ?: places.name(latitude, longitude, old)
        val now = LocalTime.now(days.first().zoneId)
        store.save((old ?: Snapshot(name, latitude, longitude, days, id = id)).updated(name, latitude, longitude, days, now))
        return Result.Done
    }

    /** Adds a place to the list, spelled the way maps spell it. */
    suspend fun add(context: Context, found: Found): String {
        val better = Places(context, Nominatim(http)).spelling(found)
        Store.of(context).change { atlas, now -> atlas.plus(better, now) }
        return better.id
    }

    /** Milliseconds since the last answer for a place. */
    fun age(context: Context, id: String?): Long = System.currentTimeMillis() - (Store.of(context).shown.value.forecasts[id]?.fetchedAt ?: 0)
}
