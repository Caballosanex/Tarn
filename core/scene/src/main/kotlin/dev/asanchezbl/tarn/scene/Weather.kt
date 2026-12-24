package dev.asanchezbl.tarn.scene

enum class Sky { Clear, PartlyCloudy, Overcast, Fog, Drizzle, Rain, HeavyRain, Snow, Thunder }

/** What the renderer needs to know about the weather. All amounts are 0 to 1. */
data class Air(
    val cover: Float,
    val rain: Float = 0f,
    val snow: Float = 0f,
    val fog: Float = 0f,
    val thunder: Boolean = false,
    /** Blowing to the right when positive, to the left when negative. 1 is a 60 km/h gale. */
    val wind: Float = BREEZE,
) {
    fun to(o: Air, t: Float) = if (t >= 1f) o else Air(
        mix(cover, o.cover, t), mix(rain, o.rain, t), mix(snow, o.snow, t), mix(fog, o.fog, t),
        if (t < 0.5f) thunder else o.thunder, mix(wind, o.wind, t),
    )

    companion object {
        /** The light air in the reference film. */
        const val BREEZE = 0.15f

        fun of(sky: Sky, cover: Float? = null): Air = when (sky) {
            Sky.Clear -> Air(cover ?: 0.1f)
            Sky.PartlyCloudy -> Air(cover ?: 0.4f)
            Sky.Overcast -> Air((cover ?: 1f).coerceAtLeast(0.86f))
            Sky.Fog -> Air(0.6f, fog = 1f)
            Sky.Drizzle -> Air(1f, rain = 0.3f)
            Sky.Rain -> Air(1f, rain = 0.6f)
            Sky.HeavyRain -> Air(1f, rain = 1f)
            Sky.Snow -> Air(0.95f, snow = 1f)
            Sky.Thunder -> Air(1f, rain = 1f, thunder = true)
        }
    }
}

/**
 * Stretches the real day onto the day the scene was painted for (sunrise 6:15, sunset 20:02), so a December
 * sunset at 17:25 in Barcelona gets the same light as a long one in June.
 */
class SunClock(val sunrise: Float, val sunset: Float) {
    fun reference(hour: Float): Float {
        val h = ((hour % 24f) + 24f) % 24f
        val day = (sunset - sunrise).coerceIn(0.5f, 23.5f)
        if (h in sunrise..sunset) return REF_RISE + (h - sunrise) / day * REF_DAY
        val since = if (h > sunset) h - sunset else h + 24f - sunset
        val r = REF_SET + since / (24f - day) * (24f - REF_DAY)
        return r % 24f
    }

    companion object {
        const val REF_RISE = 6.25f
        const val REF_SET = 20.04f
        const val REF_DAY = REF_SET - REF_RISE
        val Reference = SunClock(REF_RISE, REF_SET)
    }
}

internal object Mood {
    private val keys = arrayOf(
        0f to Look.Night, 4.7f to Look.Night, 5.9f to Look.PreDawn, 7f to Look.Dawn, 8.2f to Look.Gold,
        9.7f to Look.Teal, 12f to Look.Noon, 15.6f to Look.Noon, 17.7f to Look.Bright, 19f to Look.Sunset,
        20.2f to Look.Dusk, 21.3f to Look.Night, 24f to Look.Night,
    )

    /** 0 by day, 1 at night. */
    fun dark(ref: Float): Float = if (ref < 12f) 1f - ramp(5.2f, 6.9f, ref) else ramp(19.3f, 21f, ref)

    fun look(ref: Float, air: Air): Look {
        var i = 0
        while (i < keys.size - 2 && ref >= keys[i + 1].first) i++
        val (a, la) = keys[i]
        val (b, lb) = keys[i + 1]
        var l = la.to(lb, clamp01((ref - a) / (b - a)))
        val dark = dark(ref)
        val low = if (ref < 12f) 1f - ramp(7.6f, 9.2f, ref) else ramp(15.4f, 16.6f, ref)
        val shut = maxOf(ramp(0.52f, 0.9f, air.cover), ramp(0.05f, 0.25f, air.rain))
        if (shut > 0f) {
            val grey = Look.Overcast.to(Look.Rain, ramp(0.1f, 0.6f, air.rain)).to(Look.Clearing, low * 0.9f).to(Look.NightRain, dark)
            l = l.to(grey, shut)
        }
        if (air.snow > 0f) l = l.to(Look.Snow.to(Look.NightRain.copy(deckTone = 0.25f, rock = 0.8f, haze = 1.4f, left = 1.6f, right = 1.3f, roof = 2.2f, woods = 0.8f), dark), air.snow)
        if (air.fog > 0f) l = l.to(Look.Fog.to(Look.NightRain.copy(deckTone = 0.15f, mist = 0.9f, rock = 0.9f, haze = 1.1f), dark), air.fog)
        return l
    }

    fun palette(ref: Float, air: Air): Palette {
        val night = ref < 5.2f || ref >= 20.75f
        val low = ref < 8.6f || ref >= 15.9f
        val edge = ref < 7.6f || ref >= 18.6f
        return when {
            air.snow > 0.5f -> if (night || dark(ref) > 0.6f) Palette.SnowNight else Palette.Snow
            night -> if (air.rain > 0.1f || air.cover > 0.8f || air.fog > 0.5f) Palette.NightRain else Palette.Night
            air.fog > 0.5f -> if (edge) Palette.Murk else Palette.Fog
            air.rain > 0.15f -> if (low) Palette.Clearing else Palette.Rain
            air.cover > 0.58f -> if (edge) Palette.Murk else if (low) Palette.Clearing else Palette.Overcast
            ref < 6.3f -> Palette.Dusk
            ref < 7.6f -> Palette.Dawn
            ref < 9f -> Palette.Gold
            ref < 10.6f -> Palette.Teal
            ref < 16.2f -> Palette.Noon
            ref < 17.0f -> Palette.Teal
            ref < 18.4f -> Palette.Bright
            ref < 19.7f -> Palette.Sunset
            else -> Palette.Dusk
        }
    }
}

/** Public entry points for choosing inks. */
object Painter {
    fun palette(reference: Float, air: Air): Palette = Mood.palette(reference, air)
}
