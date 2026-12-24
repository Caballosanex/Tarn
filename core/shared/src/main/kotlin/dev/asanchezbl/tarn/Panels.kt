package dev.asanchezbl.tarn

import android.content.Context
import dev.asanchezbl.tarn.forecast.DayForecast
import dev.asanchezbl.tarn.forecast.HourForecast
import dev.asanchezbl.tarn.forecast.Moon
import dev.asanchezbl.tarn.scene.Icon
import dev.asanchezbl.tarn.scene.Knob
import dev.asanchezbl.tarn.scene.Panel
import dev.asanchezbl.tarn.scene.SceneDay
import dev.asanchezbl.tarn.scene.Sky
import dev.asanchezbl.tarn.scene.Spot
import dev.asanchezbl.tarn.shared.R
import java.time.LocalDate
import java.time.LocalDateTime
import java.util.Locale
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/** What each place in the painting has to say about an hour. The phone's tiles and the watch's close-ups share it. */
class Panels(private val context: Context, private val words: Words = Words(context)) {
    /** [now] is the current local time when [day] is today, and null for the days after it. */
    fun all(day: DayForecast, scene: SceneDay, hour: Int, now: LocalDateTime?): Map<Spot, Panel> = listOf(
        if (scene.isNight(hour)) moon(day) else sun(day, hour),
        summit(day, hour), woods(day, hour), cottage(day, hour), jetty(day, hour, now), lake(day, hour, now != null),
        Panel(Spot.Reeds, Icon.Week, text(R.string.week), "", "", emptyList()),
    ).associateBy { it.spot }

    private fun sun(day: DayForecast, hour: Int): Panel {
        val uv = day.hours[hour].uv ?: return cloud(day, hour)
        val all = day.hours.map { it.uv ?: 0f }
        val top = all.max()
        val level = when {
            uv < 2.5f -> R.string.uv_low
            uv < 5.5f -> R.string.uv_moderate
            uv < 7.5f -> R.string.uv_high
            uv < 10.5f -> R.string.uv_very_high
            else -> R.string.uv_extreme
        }
        val when_ = if (top < 2.5f) text(R.string.low_all_day) else context.getString(R.string.highest_at, words.at(all.indexOf(top)))
        return Panel(
            Spot.Sky, Icon.Sun, text(R.string.uv), uv.roundToInt().toString(), "",
            if (top < 2.5f) listOf(when_) else listOf(text(level), when_), all.map { it / maxOf(top, 6f) },
        )
    }

    /** Stands in for the UV index when the provider does not send one. */
    private fun cloud(day: DayForecast, hour: Int) = Panel(
        Spot.Sky, Icon.Sun, text(R.string.cloud), (day.hours[hour].cover * 100).roundToInt().toString(), "%",
        listOf(context.getString(R.string.cloud_average, (day.hours.map { it.cover }.average() * 100).roundToInt())), day.hours.map { it.cover },
    )

    private fun moon(day: DayForecast): Panel {
        val phase = Moon.phase(day.localDate)
        val lit = ((1 - cos(phase * 2 * PI)) / 2 * 100).roundToInt()
        val name = when (((phase * 8) + 0.5f).toInt() % 8) {
            0 -> R.string.moon_new
            1 -> R.string.moon_waxing_crescent
            2 -> R.string.moon_first_quarter
            3 -> R.string.moon_waxing_gibbous
            4 -> R.string.moon_full
            5 -> R.string.moon_waning_gibbous
            6 -> R.string.moon_last_quarter
            else -> R.string.moon_waning_crescent
        }
        val wait = (((0.5f - phase + 1f) % 1f) * 29.53f).roundToInt()
        val next = if (name == R.string.moon_full || wait == 0) null else context.resources.getQuantityString(R.plurals.full_in, wait, wait)
        return Panel(Spot.Sky, Icon.Moon, text(R.string.moon), lit.toString(), "%", listOfNotNull(text(name), next))
    }

    private fun summit(day: DayForecast, hour: Int): Panel {
        val h = day.hours[hour]
        val gap = h.feelsLike.roundToInt() - h.temperature.roundToInt()
        val why = when {
            gap <= -2 && (h.wind ?: 0f) > 8f -> text(R.string.feels_colder)
            gap >= 2 -> text(R.string.feels_warmer)
            else -> context.getString(R.string.feels_same, h.temperature.roundToInt())
        }
        return Panel(
            Spot.Summit, Icon.Peak, text(R.string.feels), "${h.feelsLike.roundToInt()}\u00b0", "",
            listOf(context.getString(R.string.high_low, day.high.roundToInt(), day.low.roundToInt()), why),
        )
    }

    private fun woods(day: DayForecast, hour: Int): Panel {
        val h = day.hours[hour]
        val v = h.humidity ?: return Panel(Spot.Woods, Icon.Leaf, text(R.string.humidity), "-", "", emptyList())
        val word = when { v < 35 -> R.string.humidity_dry; v < 65 -> R.string.humidity_fair; v < 85 -> R.string.humidity_humid; else -> R.string.humidity_damp }
        return Panel(
            Spot.Woods, Icon.Leaf, text(R.string.humidity), v.toString(), "%",
            listOfNotNull(text(word), h.dewPoint?.let { context.getString(R.string.dew_point, it.roundToInt()) }),
            day.hours.map { (it.humidity ?: 0) / 100f },
        )
    }

    private fun cottage(day: DayForecast, hour: Int): Panel {
        val h = day.hours[hour]
        val v = h.wind ?: return Panel(Spot.Cottage, Icon.Wind, text(R.string.wind), "-", "", emptyList())
        val names = context.resources.getStringArray(R.array.wind_from)
        val from = h.from?.let { names[((it / 45f).roundToInt() % 8 + 8) % 8] }
        val gust = h.gust?.takeIf { it > v * 1.2f && it >= 15f }?.let { context.getString(R.string.gusts, it.roundToInt()) }
        val top = maxOf(40f, day.hours.maxOf { it.wind ?: 0f })
        return Panel(Spot.Cottage, Icon.Wind, text(R.string.wind), v.roundToInt().toString(), "km/h", listOfNotNull(from, gust), day.hours.map { (it.wind ?: 0f) / top })
    }

    private fun jetty(day: DayForecast, hour: Int, now: LocalDateTime?): Panel {
        val at = now?.takeIf { it.hour == hour }?.let { it.hour + it.minute / 60f } ?: hour.toFloat()
        // The next of the two, or the sunset that has just been.
        val rising = at < day.sunrise
        val event = if (rising) day.sunrise else day.sunset
        val (digits, half) = words.time(event)
        val light = span(day.sunset - day.sunrise)
        val length = context.getString(R.string.daylight, light.first, light.second)
        val wait = if (now != null && now.hour == hour && event > at) span(event - at).let { if (it.first == 0) context.getString(R.string.in_minutes, it.second) else context.getString(R.string.in_time, it.first, it.second) } else null
        val other = if (rising) "${text(R.string.sunset)} ${words.clock(day.sunset)}" else "${text(R.string.sunrise)} ${words.clock(day.sunrise)}"
        return Panel(
            Spot.Jetty, Icon.Horizon, text(if (rising) R.string.sunrise else R.string.sunset), digits, half,
            if (wait != null) listOf(wait, other) else listOf(length, other),
            List(24) { h ->
                val t = (h + 0.5f - day.sunrise) / (day.sunset - day.sunrise)
                if (t in 0f..1f) sin(t * PI).toFloat() else 0f
            },
        )
    }

    private fun lake(day: DayForecast, hour: Int, today: Boolean): Panel {
        val h = day.hours[hour]
        val snow = h.snowy || (!h.wet && day.hours.drop(hour).firstOrNull { it.wet }?.snowy == true)
        val title = text(if (snow) R.string.snow else R.string.rain)
        val rest = day.hours.withIndex().drop(hour)
        val total = when {
            day.rain < 0.1f && day.hours.none { it.wet } -> text(R.string.dry_day)
            else -> context.getString(if (today) R.string.amount_today else R.string.amount_day, millimetres(day.rain))
        }
        val turn = when {
            h.wet -> rest.firstOrNull { !it.value.wet }?.let { context.getString(R.string.stops_at, words.at(it.index)) }
            day.hours.none { it.wet } -> null
            else -> rest.firstOrNull { it.value.wet }?.let { context.getString(R.string.next_at, words.at(it.index)) } ?: text(R.string.dry_rest)
        }
        val known = day.hours.any { it.chance != null }
        val (value, unit) = if (known) (h.chance ?: 0).toString() to "%" else millimetres(h.rain) to "mm"
        return Panel(Spot.Lake, if (snow) Icon.Flake else Icon.Drop, title, value, unit, listOfNotNull(total, turn), day.hours.map { share(it, known) })
    }

    private fun share(h: HourForecast, known: Boolean): Float =
        if (known) maxOf((h.chance ?: 0) / 100f * 0.8f, (h.rain / 5f).coerceAtMost(1f)) else (h.rain / 4f).coerceAtMost(1f).let { if (h.wet) maxOf(it, 0.15f) else it }

    private fun millimetres(v: Float): String = String.format(words.locale, if (v >= 10f) "%.0f" else "%.1f", v)

    private fun span(hours: Float): Pair<Int, Int> = (hours * 60).roundToInt().coerceAtLeast(0).let { it / 60 to it % 60 }

    private fun text(id: Int) = context.getString(id)

    companion object {
        /** The small icon that stands for a day's weather. */
        fun badge(sky: Sky): Knob = when (sky) {
            Sky.Clear, Sky.PartlyCloudy -> Knob.Sun
            Sky.Overcast, Sky.Fog -> Knob.Cloud
            Sky.Snow -> Knob.Flake
            else -> Knob.Drop
        }

        /** Where the crown goes first: the lake when rain is likely soon, otherwise the peak. */
        fun opening(day: DayForecast, hour: Int): Spot =
            if (day.hours.drop(hour).take(6).any { it.wet || (it.chance ?: 0) >= 50 }) Spot.Lake else Spot.Summit
    }
}

/** A sentence or two about the day, put together from the numbers. Gemini Nano may write a better one on the phone. */
class Brief(private val context: Context, private val words: Words = Words(context)) {
    /** [hour] is where to start, the current hour for today and 0 for a later day. [next] is the day after. */
    fun of(day: DayForecast, hour: Int, next: DayForecast?): String {
        val rest = day.hours.drop(hour)
        val parts = ArrayList<String>()
        val first = rest.indexOfFirst { it.wet && (it.rain >= 0.2f || it.sky in HourForecast.WET) }
        if (first >= 0) {
            var end = first
            // A dry hour in the middle does not end the rain.
            while (end + 1 < rest.size && (rest[end + 1].wet || rest.getOrNull(end + 2)?.wet == true)) end++
            val run = rest.subList(first, end + 1)
            val name = words.sky(run.map { it.sky }.filter { it in HourForecast.WET }.groupingBy { it }.eachCount().maxByOrNull { it.value }?.key ?: Sky.Rain)
            val from = words.at(hour + first)
            val until = words.at((hour + end + 1) % 24)
            val last = end == rest.lastIndex
            parts += when {
                first == 0 && last -> context.getString(R.string.brief_rest, name)
                first == 0 -> context.getString(R.string.brief_until, name, until)
                last -> context.getString(R.string.brief_from, name, from)
                else -> context.getString(R.string.brief_from_to, name, from, until)
            }
        } else {
            val most = rest.groupingBy { it.sky }.eachCount().maxByOrNull { it.value }!!.key
            parts += text(
                when (most) { Sky.Clear -> R.string.brief_clear; Sky.PartlyCloudy -> R.string.brief_mixed; Sky.Fog -> R.string.brief_fog; else -> R.string.brief_cloudy },
            )
        }
        parts += if (hour < 14) context.getString(R.string.brief_high, day.high.roundToInt())
        else context.getString(R.string.brief_night, (rest + next?.hours?.take(8).orEmpty()).minOf { it.temperature }.roundToInt())
        val gust = rest.maxOf { it.gust ?: 0f }
        if (gust >= 50f) parts += context.getString(R.string.brief_gusts, gust.roundToInt())
        return parts.joinToString(" ")
    }

    private fun text(id: Int) = context.getString(id)

    companion object {
        /** Plain facts for a language model to write from, always in English and with every number it may use. */
        fun facts(place: String, day: DayForecast, hour: Int, next: DayForecast?, words: Words): String = buildString {
            appendLine("Place: $place. Time now: ${words.at(hour)}.")
            for (h in hour until 24 step 2) day.hours[h].let {
                appendLine("${words.hour(h)}: ${it.temperature.roundToInt()} degrees, ${it.sky.name.replace(Regex("(?<=[a-z])(?=[A-Z])"), " ").lowercase(Locale.ROOT)}" +
                    (it.chance?.let { c -> ", rain chance $c%" } ?: "") + (it.wind?.let { w -> ", wind ${w.roundToInt()} km/h" } ?: ""))
            }
            next?.let { appendLine("Tomorrow: ${it.low.roundToInt()} to ${it.high.roundToInt()} degrees, ${it.sky.name.lowercase(Locale.ROOT)}.") }
        }

        /** Keeps a written sentence only when it is short, plain and uses no number that is not in the facts. */
        fun trusted(text: String?, facts: String): String? {
            val t = text?.trim()?.trim('"', '\u201c', '\u201d')?.replace(Regex("\\s+"), " ")?.replace(" \u2014 ", ", ") ?: return null
            if (t.length !in 12..130 || t.any { it in "*#_{}<>|" }) return null
            val known = Regex("\\d+").findAll(facts).map { it.value.trimStart('0').ifEmpty { "0" } }.toSet()
            val used = Regex("\\d+").findAll(t).map { it.value.trimStart('0').ifEmpty { "0" } }
            return t.takeIf { used.all { n -> n in known } }
        }

        /** The day after today, for lines that look into the night. */
        fun next(days: List<DayForecast>, date: LocalDate): DayForecast? = days.firstOrNull { it.localDate == date.plusDays(1) }
    }
}
