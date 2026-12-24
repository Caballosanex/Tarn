package dev.asanchezbl.tarn.forecast

import dev.asanchezbl.tarn.scene.Sky
import java.time.LocalDateTime
import java.time.ZoneId
import kotlin.math.roundToInt
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** https://open-meteo.com, no key needed for personal use. */
class OpenMeteo(private val http: Http, private val now: () -> Long = System::currentTimeMillis) : WeatherProvider {
    override val name = "Open-Meteo"

    override suspend fun week(latitude: Double, longitude: Double, zone: ZoneId): List<DayForecast> = parse(
        http.get(
            "https://api.open-meteo.com/v1/forecast?latitude=${coarse(latitude)}&longitude=${coarse(longitude)}" +
                "&hourly=temperature_2m,apparent_temperature,relative_humidity_2m,precipitation_probability,precipitation," +
                "weather_code,cloud_cover,wind_speed_10m,wind_gusts_10m,wind_direction_10m,uv_index" +
                "&daily=sunrise,sunset&timezone=auto&forecast_days=$DAYS",
        ),
        now(),
    )

    @Serializable
    private data class Reply(val timezone: String, val hourly: Hourly, val daily: Daily)

    @Serializable
    private data class Hourly(
        val time: List<String>,
        @SerialName("temperature_2m") val temperature: List<Float?>,
        @SerialName("weather_code") val code: List<Int?>,
        @SerialName("cloud_cover") val cover: List<Float?>,
        val precipitation: List<Float?>,
        @SerialName("apparent_temperature") val feels: List<Float?> = emptyList(),
        @SerialName("relative_humidity_2m") val humidity: List<Float?> = emptyList(),
        @SerialName("precipitation_probability") val chance: List<Float?> = emptyList(),
        @SerialName("wind_speed_10m") val wind: List<Float?> = emptyList(),
        @SerialName("wind_gusts_10m") val gust: List<Float?> = emptyList(),
        @SerialName("wind_direction_10m") val from: List<Float?> = emptyList(),
        @SerialName("uv_index") val uv: List<Float?> = emptyList(),
    )

    @Serializable
    private data class Daily(val time: List<String>, val sunrise: List<String>, val sunset: List<String>)

    companion object {
        /** One more than the week on screen, so there are still seven after midnight without a connection. */
        private const val DAYS = 8
        private val json = Json { ignoreUnknownKeys = true }

        fun parse(body: String, fetchedAt: Long): List<DayForecast> {
            val r = json.decodeFromString<Reply>(body)
            val byDay = r.hourly.time.withIndex().groupBy({ it.value.substringBefore('T') }) { LocalDateTime.parse(it.value).hour to it.index }
            return r.daily.time.withIndex().mapNotNull { (d, date) ->
                val byHour = byDay[date]?.toMap() ?: return@mapNotNull null
                // The far end of the forecast can be empty.
                if (byHour.values.count { r.hourly.temperature[it] != null } < 20) return@mapNotNull null
                // Days that change the clocks have 23 or 25 hours. Borrow the previous hour for a missing one.
                var last = byHour.values.first { r.hourly.temperature[it] != null }
                val hours = List(24) { h ->
                    val i = byHour[h]?.takeIf { r.hourly.temperature[it] != null } ?: last
                    last = i
                    HourForecast(
                        r.hourly.temperature[i]!!,
                        sky(r.hourly.code[i] ?: 0),
                        (r.hourly.cover[i] ?: 0f) / 100f,
                        r.hourly.precipitation[i] ?: 0f,
                        r.hourly.feels.getOrNull(i),
                        r.hourly.chance.getOrNull(i)?.roundToInt(),
                        r.hourly.humidity.getOrNull(i)?.roundToInt(),
                        r.hourly.wind.getOrNull(i),
                        r.hourly.gust.getOrNull(i),
                        r.hourly.from.getOrNull(i)?.roundToInt(),
                        r.hourly.uv.getOrNull(i),
                    )
                }
                DayForecast(date, r.timezone, clock(r.daily.sunrise[d]), clock(r.daily.sunset[d]), hours, "Open-Meteo", fetchedAt)
            }.ifEmpty { error("Open-Meteo sent no usable days") }
        }

        private fun clock(t: String): Float = LocalDateTime.parse(t).let { it.hour + it.minute / 60f }

        /** WMO weather interpretation codes. */
        internal fun sky(code: Int): Sky = when (code) {
            0, 1 -> Sky.Clear
            2 -> Sky.PartlyCloudy
            3 -> Sky.Overcast
            45, 48 -> Sky.Fog
            51, 53, 55, 56, 57 -> Sky.Drizzle
            61, 63, 66, 80, 81 -> Sky.Rain
            65, 67, 82 -> Sky.HeavyRain
            71, 73, 75, 77, 85, 86 -> Sky.Snow
            95, 96, 99 -> Sky.Thunder
            else -> Sky.PartlyCloudy
        }
    }
}
