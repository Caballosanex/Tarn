package dev.asanchezbl.tarn

import android.content.Context
import android.text.format.DateFormat
import dev.asanchezbl.tarn.scene.SceneDay
import dev.asanchezbl.tarn.scene.Sky
import dev.asanchezbl.tarn.shared.R
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

/** Turns hours, days and skies into the few words on screen. */
class Words(private val context: Context) {
    val locale: Locale = context.resources.configuration.locales[0]
    private val h24 = DateFormat.is24HourFormat(context)

    fun hour(h: Int): String = when {
        h24 -> "$h:00"
        h == 12 -> context.getString(R.string.noon)
        else -> LocalTime.of(h, 0).format(DateTimeFormatter.ofPattern("h a", locale)).lowercase(locale).replace("\u00a0", " ")
    }

    /** The same hour inside a sentence. */
    fun at(h: Int): String = hour(h).replaceFirstChar { it.lowercase(locale) }

    /** A clock time in hours, such as 17.42, split into its digits and "pm" where that is needed. */
    fun time(hours: Float): Pair<String, String> {
        val m = (hours * 60).toInt().coerceIn(0, 24 * 60 - 1)
        val t = LocalTime.of(m / 60, m % 60)
        return if (h24) t.format(DateTimeFormatter.ofPattern("H:mm", Locale.ROOT)) to ""
        else t.format(DateTimeFormatter.ofPattern("h:mm", Locale.ROOT)) to t.format(DateTimeFormatter.ofPattern("a", locale)).lowercase(locale)
    }

    fun clock(hours: Float): String = time(hours).let { (t, a) -> if (a.isEmpty()) t else "$t $a" }

    fun day(date: LocalDate, today: LocalDate): String = when (date) {
        today -> text(R.string.today)
        today.plusDays(1) -> text(R.string.tomorrow)
        else -> date.dayOfWeek.getDisplayName(TextStyle.FULL_STANDALONE, locale).replaceFirstChar { it.titlecase(locale) }
    }

    fun shortDay(date: LocalDate): String =
        date.dayOfWeek.getDisplayName(TextStyle.SHORT_STANDALONE, locale).trimEnd('.').replaceFirstChar { it.titlecase(locale) }

    fun sky(day: SceneDay, h: Int): String {
        val sky = day.skies[h]
        val before = day.skies.getOrNull(h - 1)
        val night = day.isNight(h)
        val fair = sky == Sky.Clear || sky == Sky.PartlyCloudy
        return when {
            sky == Sky.Fog -> text(if (h < 11 && !night) R.string.sky_mist else R.string.sky_fog)
            sky == Sky.Drizzle || sky == Sky.Rain || sky == Sky.HeavyRain || sky == Sky.Snow || sky == Sky.Thunder -> wet(sky)
            fair && h + 1.2f >= day.clock.sunset && h < day.clock.sunset + 0.5f -> context.getString(R.string.sky_sunset, clock(day.clock.sunset))
            fair && h + 1f > day.clock.sunrise && h <= day.clock.sunrise -> context.getString(R.string.sky_sunrise, clock(day.clock.sunrise))
            before.isWet() && !sky.isWet() -> text(R.string.sky_clearing)
            sky == Sky.Overcast -> text(if (day.skies.subList(maxOf(0, h - 2), h).any { it == Sky.Clear }) R.string.sky_clouding else R.string.sky_overcast)
            sky == Sky.PartlyCloudy -> text(if (night) R.string.sky_night_clouds else R.string.sky_bright_spells)
            else -> text(if (night) R.string.sky_clear_night else R.string.sky_sunny)
        }
    }

    /** The name of a day's weather, without any time in it. */
    fun sky(sky: Sky): String = when (sky) {
        Sky.Clear -> text(R.string.sky_sunny)
        Sky.PartlyCloudy -> text(R.string.sky_bright_spells)
        Sky.Overcast -> text(R.string.sky_overcast)
        Sky.Fog -> text(R.string.sky_fog)
        else -> wet(sky)
    }

    private fun wet(sky: Sky) = text(
        when (sky) {
            Sky.Drizzle -> R.string.sky_drizzle
            Sky.HeavyRain -> R.string.sky_heavy_rain
            Sky.Snow -> R.string.sky_snow
            Sky.Thunder -> R.string.sky_thunder
            else -> R.string.sky_rain
        },
    )

    private fun Sky?.isWet() = this == Sky.Rain || this == Sky.HeavyRain || this == Sky.Drizzle || this == Sky.Thunder
    private fun text(id: Int) = context.getString(id)
}
