package dev.asanchezbl.tarn.forecast

import dev.asanchezbl.tarn.scene.Air
import dev.asanchezbl.tarn.scene.SceneDay
import dev.asanchezbl.tarn.scene.Sky
import java.time.LocalDate
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sin

/** A made-up week for the tests. It starts with the day the scene was painted for and then brings every other kind of weather. */
object Sample {
    fun week(today: LocalDate): List<DayForecast> = List(7) { day(it, today.plusDays(it.toLong())) }

    fun snapshot(today: LocalDate) = Snapshot("Barcelona", 41.39, 2.17, week(today))

    private val later = listOf(Sky.PartlyCloudy, Sky.Clear, Sky.Fog, Sky.Snow, Sky.Thunder, Sky.Overcast)

    private fun day(n: Int, date: LocalDate): DayForecast {
        val painted = SceneDay.Reference
        val hours = List(24) { h ->
            val sun = max(0f, sin(((h - 6.2f) / 13.8f).coerceIn(0f, 1f) * PI.toFloat()))
            val sky = if (n == 0) painted.skies[h] else later[n - 1].let { if (it in HourForecast.WET && h !in 11..17) Sky.Overcast else it }
            val air = if (n == 0) painted.airs[h] else Air.of(sky)
            val t = if (n == 0) painted.temperatures[h] else 6f + 9f * sun - n * 0.6f - if (later[n - 1] == Sky.Snow) 10f else 0f
            val rain = if (n == 0) (air.rain * 3.2f) else if (sky in HourForecast.WET) 1.8f else 0f
            val wind = 9f + 7f * (0.5f + 0.5f * sin(h * 0.45f + n)) + air.rain * 14f
            val humidity = (88 - 34 * sun + air.rain * 22).roundToInt().coerceIn(30, 97)
            HourForecast(
                t, sky, air.cover, rain, Comfort.feels(t, humidity, wind), (maxOf(air.rain, air.snow * 0.9f) * 88 + air.cover * 8).roundToInt(), humidity,
                wind, wind * 1.6f, (250 + 20 * cos(h * 0.3f)).roundToInt(), 6.2f * sun * sun * (1f - 0.7f * air.cover * air.cover),
            )
        }
        return DayForecast(date.toString(), "Europe/Madrid", painted.clock.sunrise, painted.clock.sunset, hours, "", 0)
    }
}
