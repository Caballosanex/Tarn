package dev.asanchezbl.tarn.forecast

import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.temporal.ChronoUnit
import kotlin.math.PI
import kotlin.math.acos
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.tan

object Moon {
    private const val MONTH = 29.530588853
    private val newMoon = LocalDate.of(2000, 1, 6).atTime(LocalTime.of(18, 14)).toInstant(ZoneOffset.UTC)

    /** 0 is new, 0.25 first quarter, 0.5 full. Good to within a few hours. */
    fun phase(date: LocalDate): Float {
        val at = date.atTime(21, 0).toInstant(ZoneOffset.UTC)
        val days = ChronoUnit.MINUTES.between(newMoon, at) / 1440.0
        return (((days / MONTH) % 1.0 + 1.0) % 1.0).toFloat()
    }
}

object Sun {
    /** Sunrise and sunset in local clock hours. In polar day or night it returns a day that always or never has sun. */
    fun times(date: LocalDate, latitude: Double, longitude: Double, zone: ZoneId): Pair<Float, Float> {
        val g = 2 * PI / 365.0 * (date.dayOfYear - 1 + 0.5)
        val equation = 229.18 * (0.000075 + 0.001868 * cos(g) - 0.032077 * sin(g) - 0.014615 * cos(2 * g) - 0.040849 * sin(2 * g))
        val tilt = 0.006918 - 0.399912 * cos(g) + 0.070257 * sin(g) - 0.006758 * cos(2 * g) + 0.000907 * sin(2 * g) -
            0.002697 * cos(3 * g) + 0.00148 * sin(3 * g)
        val lat = latitude * PI / 180
        val x = cos(90.833 * PI / 180) / (cos(lat) * cos(tilt)) - tan(lat) * tan(tilt)
        val offset = zone.rules.getOffset(date.atTime(12, 0)).totalSeconds / 3600.0
        val noon = (720 - 4 * longitude - equation) / 60 + offset
        val half = when {
            x > 1 -> 0.25
            x < -1 -> 11.75
            else -> acos(x) * 180 / PI / 15
        }
        return (noon - half).coerceIn(0.0, 23.9).toFloat() to (noon + half).coerceIn(0.1, 23.99).toFloat()
    }
}
