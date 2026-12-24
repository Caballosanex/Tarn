package dev.asanchezbl.tarn.forecast

import dev.asanchezbl.tarn.scene.Sky
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.roundToInt
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * https://api.met.no, used when Open-Meteo does not answer. It only looks forward, so hours that have already
 * passed repeat the first one it knows, and sunrise comes from [Sun]. After about two days it answers in blocks of
 * six hours, which are spread out over the hours inside them.
 */
class MetNorway(private val http: Http, private val now: () -> Long = System::currentTimeMillis) : WeatherProvider {
    override val name = "MET Norway"

    override suspend fun week(latitude: Double, longitude: Double, zone: ZoneId): List<DayForecast> = parse(
        http.get("https://api.met.no/weatherapi/locationforecast/2.0/complete?lat=${coarse(latitude)}&lon=${coarse(longitude)}"),
        latitude, longitude, zone, now(),
    )

    @Serializable private data class Reply(val properties: Properties)
    @Serializable private data class Properties(val timeseries: List<Step>)
    @Serializable private data class Step(val time: String, val data: Data)
    @Serializable private data class Data(
        val instant: Now,
        @SerialName("next_1_hours") val hour: Next? = null,
        @SerialName("next_6_hours") val block: Next? = null,
    )
    @Serializable private data class Now(val details: Details)
    @Serializable private data class Details(
        @SerialName("air_temperature") val temperature: Float,
        @SerialName("cloud_area_fraction") val cover: Float = 0f,
        @SerialName("apparent_air_temperature") val feels: Float? = null,
        @SerialName("relative_humidity") val humidity: Float? = null,
        /** Metres per second. */
        @SerialName("wind_speed") val wind: Float? = null,
        @SerialName("wind_speed_of_gust") val gust: Float? = null,
        @SerialName("wind_from_direction") val from: Float? = null,
        @SerialName("ultraviolet_index_clear_sky") val uv: Float? = null,
    )
    @Serializable private data class Next(val summary: Summary, val details: Amount = Amount())
    @Serializable private data class Summary(@SerialName("symbol_code") val symbol: String)
    @Serializable private data class Amount(
        @SerialName("precipitation_amount") val rain: Float = 0f,
        @SerialName("probability_of_precipitation") val chance: Float? = null,
    )

    companion object {
        private val json = Json { ignoreUnknownKeys = true }

        fun parse(body: String, latitude: Double, longitude: Double, zone: ZoneId, fetchedAt: Long): List<DayForecast> {
            val today = Instant.ofEpochMilli(fetchedAt).atZone(zone).toLocalDate()
            val byTime = LinkedHashMap<Long, HourForecast>()
            val steps = json.decodeFromString<Reply>(body).properties.timeseries
            for ((i, s) in steps.withIndex()) {
                val start = Instant.parse(s.time).epochSecond / 3600
                val a = s.data.instant.details
                val one = s.data.hour
                if (one != null) {
                    byTime[start] = hour(a, one, 1f)
                    continue
                }
                val six = s.data.block ?: continue
                val b = steps.getOrNull(i + 1)?.takeIf { Instant.parse(it.time).epochSecond / 3600 == start + 6 }?.data?.instant?.details ?: a
                for (k in 0 until 6) byTime.putIfAbsent(start + k, hour(between(a, b, k / 6f), six, 6f))
            }
            val days = (0L..8L).mapNotNull { day(today.plusDays(it), byTime, latitude, longitude, zone, fetchedAt, it == 0L) }
            return days.ifEmpty { error("MET Norway sent no hours for $today") }
        }

        private fun day(
            date: LocalDate, byTime: Map<Long, HourForecast>, latitude: Double, longitude: Double, zone: ZoneId, fetchedAt: Long, today: Boolean,
        ): DayForecast? {
            val known = Array(24) { h -> byTime[date.atTime(h, 0).atZone(zone).toEpochSecond() / 3600] }
            if (known.count { it != null } < if (today) 1 else 20) return null
            var last = known.first { it != null }!!
            val hours = List(24) { h -> (known[h] ?: last).also { last = it } }
            val (rise, set) = Sun.times(date, latitude, longitude, zone)
            return DayForecast(date.toString(), zone.id, rise, set, hours, "MET Norway", fetchedAt)
        }

        private fun hour(d: Details, n: Next, share: Float) = HourForecast(
            d.temperature, sky(n.summary.symbol), d.cover / 100f, n.details.rain / share, d.feels, n.details.chance?.roundToInt(),
            d.humidity?.roundToInt(), d.wind?.times(3.6f), d.gust?.times(3.6f), d.from?.roundToInt(),
            // The index is for a clear sky. Thick cloud lets about a third through.
            d.uv?.let { it * (1f - 0.65f * (d.cover / 100f) * (d.cover / 100f)) },
        )

        private fun between(a: Details, b: Details, t: Float): Details {
            fun mix(x: Float, y: Float) = x + (y - x) * t
            fun mix(x: Float?, y: Float?): Float? = if (x == null || y == null) x else x + (y - x) * t
            return Details(
                mix(a.temperature, b.temperature), mix(a.cover, b.cover), mix(a.feels, b.feels), mix(a.humidity, b.humidity),
                mix(a.wind, b.wind), mix(a.gust, b.gust), a.from, mix(a.uv, b.uv),
            )
        }

        internal fun sky(symbol: String): Sky {
            val s = symbol.substringBefore('_')
            return when {
                "thunder" in s -> Sky.Thunder
                "snow" in s || "sleet" in s -> Sky.Snow
                s.startsWith("heavyrain") -> Sky.HeavyRain
                s.startsWith("lightrain") -> Sky.Drizzle
                s.startsWith("rain") -> Sky.Rain
                s == "fog" -> Sky.Fog
                s == "cloudy" -> Sky.Overcast
                s == "partlycloudy" -> Sky.PartlyCloudy
                else -> Sky.Clear
            }
        }
    }
}
