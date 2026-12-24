package dev.asanchezbl.tarn.forecast

import java.time.LocalDate
import java.time.LocalTime
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** The last answer we have, kept on disk so everything can draw without a network. */
@Serializable
data class Snapshot(
    val place: String, val latitude: Double, val longitude: Double, val days: List<DayForecast>,
    /** One or two sentences about today, when the phone wrote some. */
    val brief: String? = null,
    /** Which entry of the [Atlas] this is for. */
    val id: String = Atlas.LIVE,
) {
    init { require(days.isNotEmpty()) { "a snapshot needs at least one day" } }

    val fetchedAt: Long get() = days.first().fetchedAt
    val source: String get() = days.first().source

    /** The days from [today] on. Falls back to the last one known when everything has passed. */
    fun from(today: LocalDate): List<DayForecast> = days.filter { it.localDate >= today }.ifEmpty { listOf(days.last()) }

    /** Fresh days, with the hours of today that a new forecast no longer has. */
    fun updated(place: String, latitude: Double, longitude: Double, fresh: List<DayForecast>, now: LocalTime): Snapshot {
        val older = if (place == this.place) days.firstOrNull { it.date == fresh.first().date } else null
        return Snapshot(place, latitude, longitude, listOf(fresh.first().keepingPast(older, now.hour)) + fresh.drop(1), id = id)
    }

    fun encode(): String = json.encodeToString(serializer(), this)

    /** What version 0.2 wrote: a single day. */
    @Serializable private data class Old(val place: String, val latitude: Double, val longitude: Double, val day: DayForecast)

    companion object {
        private val json = Json { ignoreUnknownKeys = true; encodeDefaults = false }

        fun decode(text: String): Snapshot? = runCatching { json.decodeFromString(serializer(), text) }.getOrNull()
            ?: runCatching { json.decodeFromString(Old.serializer(), text) }.getOrNull()?.run { Snapshot(place, latitude, longitude, listOf(day)) }
    }
}
