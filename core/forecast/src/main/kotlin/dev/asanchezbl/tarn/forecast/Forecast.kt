package dev.asanchezbl.tarn.forecast

import dev.asanchezbl.tarn.scene.Air
import dev.asanchezbl.tarn.scene.SceneDay
import dev.asanchezbl.tarn.scene.Sky
import dev.asanchezbl.tarn.scene.SunClock
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.sin
import kotlinx.serialization.Serializable

@Serializable
data class HourForecast(
    val temperature: Float,
    val sky: Sky,
    /** Cloud cover, 0 to 1. */
    val cover: Float,
    /** Millimetres in the hour. */
    val rain: Float,
    /** What it feels like, in degrees. */
    val feels: Float? = null,
    /** Chance of rain, in percent. Not every provider says. */
    val chance: Int? = null,
    /** Relative humidity, in percent. */
    val humidity: Int? = null,
    /** Wind and gusts in km/h, and the direction the wind comes from in degrees. */
    val wind: Float? = null,
    val gust: Float? = null,
    val from: Int? = null,
    val uv: Float? = null,
) {
    val feelsLike: Float get() = feels ?: Comfort.feels(temperature, humidity, wind)
    val dewPoint: Float? get() = humidity?.let { Comfort.dewPoint(temperature, it) }
    val wet: Boolean get() = rain >= 0.1f || sky in WET
    val snowy: Boolean get() = sky == Sky.Snow

    companion object {
        val WET = setOf(Sky.Drizzle, Sky.Rain, Sky.HeavyRain, Sky.Thunder, Sky.Snow)
    }
}

object Comfort {
    /** Steadman's apparent temperature, the formula Australia's weather bureau uses. Wind in km/h. */
    fun feels(t: Float, humidity: Int?, wind: Float?): Float {
        val e = (humidity ?: 60) / 100f * 6.105f * exp(17.27f * t / (237.7f + t))
        return t + 0.33f * e - 0.70f * (wind ?: 0f) / 3.6f - 4f
    }

    /** Magnus formula. */
    fun dewPoint(t: Float, humidity: Int): Float {
        val g = ln(humidity.coerceIn(1, 100) / 100f) + 17.62f * t / (243.12f + t)
        return 243.12f * g / (17.62f - g)
    }
}

/** One local calendar day, midnight to midnight. */
@Serializable
data class DayForecast(
    val date: String,
    val zone: String,
    /** Local clock hours, such as 17.42 for 17:25. */
    val sunrise: Float,
    val sunset: Float,
    val hours: List<HourForecast>,
    val source: String,
    val fetchedAt: Long,
) {
    init { require(hours.size == 24) { "expected 24 hours, got ${hours.size}" } }

    val localDate: LocalDate get() = LocalDate.parse(date)
    val zoneId: ZoneId get() = ZoneId.of(zone)

    val high: Float get() = hours.maxOf { it.temperature }
    val low: Float get() = hours.minOf { it.temperature }
    val rain: Float get() = hours.sumOf { it.rain.toDouble() }.toFloat()

    /** The weather a person would name if asked about the day: rain if it matters, else what most of the daylight has. */
    val sky: Sky
        get() {
            val waking = hours.subList(7, 22)
            val wet = waking.filter { it.wet }
            if (wet.size >= 2 && (rain >= 1f || wet.size >= 5)) return wet.map { it.sky }.filter { it in HourForecast.WET }.maxByOrNull { SEVERITY.indexOf(it) } ?: Sky.Rain
            return waking.groupingBy { it.sky }.eachCount().filterKeys { it !in HourForecast.WET }.maxByOrNull { it.value }?.key ?: Sky.PartlyCloudy
        }

    fun toScene(): SceneDay = SceneDay(
        FloatArray(24) { hours[it].temperature },
        hours.map { it.sky },
        hours.map { it.air() },
        SunClock(sunrise, sunset),
        Moon.phase(localDate),
    )

    /** MET Norway forgets the morning. Take the hours before [hour] from an [older] forecast for the same day. */
    fun keepingPast(older: DayForecast?, hour: Int): DayForecast =
        if (older == null || older.date != date || older.zone != zone) this
        else copy(hours = List(24) { if (it < hour) older.hours[it] else hours[it] })
}

private val SEVERITY = listOf(Sky.Drizzle, Sky.Rain, Sky.Snow, Sky.HeavyRain, Sky.Thunder)

/** Blends the weather code with the measured amounts, so drizzle and a downpour do not look alike. */
fun HourForecast.air(): Air {
    val base = Air.of(sky, cover)
    val wet = if (base.rain > 0f) base.copy(rain = maxOf(base.rain, (rain / 4f).coerceAtMost(1f))) else base
    val speed = wind ?: return wet
    // The picture looks north, so a west wind blows to the right.
    val side = -sin((from ?: 270) * PI / 180)
    return wet.copy(wind = (speed / 60f).coerceAtMost(1f) * if (side < -0.1) -1f else 1f)
}

interface WeatherProvider {
    val name: String

    /** Today and the days after it at this place, in the place's own time zone. Throws when the provider cannot answer. */
    suspend fun week(latitude: Double, longitude: Double, zone: ZoneId): List<DayForecast>
}

/** Asks each provider in turn and returns the first answer. */
class FallbackProvider(private val providers: List<WeatherProvider>) : WeatherProvider {
    override val name = providers.joinToString(", ") { it.name }

    override suspend fun week(latitude: Double, longitude: Double, zone: ZoneId): List<DayForecast> {
        var failure: Exception? = null
        for (p in providers) {
            try {
                return p.week(latitude, longitude, zone)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                failure?.let(e::addSuppressed)
                failure = e
            }
        }
        throw failure ?: IllegalStateException("no weather providers configured")
    }
}
