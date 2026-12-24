package dev.asanchezbl.tarn.scene

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.roundToInt

/** Twenty four hours the card can show. */
class SceneDay(
    val temperatures: FloatArray,
    val skies: List<Sky>,
    val airs: List<Air>,
    val clock: SunClock,
    val moonPhase: Float = 0.5f,
    /** Only the light of a clear day, while there is no forecast to show. */
    val blank: Boolean = false,
) {
    init { require(temperatures.size == 24 && skies.size == 24 && airs.size == 24) { "a day has 24 hours" } }

    val bars: List<HourBar> = if (blank) emptyList() else List(24) { HourBar(temperatures[it], airs[it].rain > 0.1f || airs[it].snow > 0.1f) }

    fun degrees(hour: Int): Int = temperatures[hour].roundToInt()

    fun isNight(hour: Int): Boolean = clock.reference(hour.toFloat()).let { it < 5.5f || it > 20.4f }

    fun knob(hour: Int): Knob = when {
        airs[hour].snow > 0.1f -> Knob.Flake
        airs[hour].rain > 0.2f -> Knob.Drop
        isNight(hour) -> Knob.Moon
        airs[hour].cover > 0.93f || airs[hour].fog > 0.5f -> Knob.Cloud
        else -> Knob.Sun
    }

    /** The card at rest on one hour. This is what the home screen widget draws. */
    fun still(hour: Int, labelWidth: Int = 64, drop: Int = 0, labelFloor: Int = 46): CardState {
        val ref = clock.reference(hour.toFloat())
        return CardState(
            hour.toFloat(), ref, airs[hour], Painter.palette(ref, airs[hour]), if (blank) Float.NaN else degrees(hour).toFloat(),
            bars, knob(hour), moonPhase, labelWidth = labelWidth, drop = drop, labelFloor = labelFloor,
        )
    }

    companion object {
        fun blank(clock: SunClock, moonPhase: Float = 0.5f) =
            SceneDay(FloatArray(24), List(24) { Sky.Clear }, List(24) { Air.of(Sky.Clear, 0.3f) }, clock, moonPhase, blank = true)

        /** The day the scene was painted for, light and weather only. Every real day is stretched onto its clock. */
        val Reference: SceneDay = run {
            val clear = Air(0.1f)
            SceneDay(
                floatArrayOf(7f, 7f, 6f, 6f, 6f, 5f, 6f, 7f, 8f, 10f, 12f, 15f, 17f, 18f, 18f, 14f, 13f, 12f, 12f, 11f, 10f, 9f, 8f, 8f),
                List(24) { h ->
                    when (h) {
                        7 -> Sky.Fog
                        in 8..12 -> Sky.Clear
                        13, 14 -> Sky.Overcast
                        15, 16 -> Sky.HeavyRain
                        17, 18 -> Sky.PartlyCloudy
                        else -> Sky.Clear
                    }
                },
                List(24) { h ->
                    when (h) {
                        7, 8 -> Air(0.3f)
                        in 9..12 -> Air(0.4f)
                        13 -> Air(0.62f)
                        14 -> Air(0.9f)
                        15 -> Air(1f, rain = 1f)
                        16 -> Air(1f, rain = 0.9f)
                        17 -> Air(0.95f, rain = 0.17f)
                        18, 19, 20 -> Air(0.35f)
                        else -> clear
                    }
                },
                SunClock.Reference,
            )
        }
    }
}

/** Eases the card between hours: the handle glides, weather blends, digits roll, inks dissolve. */
class Director(day: SceneDay, startHour: Int) {
    var day = day
        private set
    private var target = startHour.toFloat()
    private var cursor = target
    private var air = day.airs[startHour]
    private var degrees = day.degrees(startHour).toFloat()
    private var palette = Painter.palette(day.clock.reference(cursor), air)
    private var previous: Palette? = null
    private var wipe = 1f
    private var time = 0.01f

    /** The hour whose numbers and words should be on screen. */
    val hour: Int get() = target.roundToInt().coerceIn(0, 23)
    val inks: Palette get() = palette
    val atRest: Boolean get() = abs(cursor - target) < 0.002f && wipe >= 1f && degrees == day.degrees(hour).toFloat()

    /** A finger is on the handle, so it stays right under it. */
    private var held = false

    /** Follows a finger. [at] may sit between two hours. */
    fun scrub(at: Float) { target = at.coerceIn(0f, 23f); held = true }

    fun select(hour: Int) { target = hour.coerceIn(0, 23).toFloat(); held = false }

    fun settle() { target = hour.toFloat(); held = false }

    fun show(next: SceneDay, hour: Int = this.hour) {
        val first = day.blank && !next.blank
        day = next
        select(hour)
        // The first number rolls in from close by instead of from zero.
        if (first) degrees = next.degrees(this.hour) - 2f
    }

    fun step(dt: Float, labelWidth: Int = 64): CardState {
        val d = dt.coerceIn(0f, 0.1f)
        time += d
        cursor += (target - cursor) * (1f - exp(-d * if (held) 90f else 15f))
        if (abs(target - cursor) < 0.002f) cursor = target
        air = air.to(day.airs[cursor.roundToInt().coerceIn(0, 23)], 1f - exp(-d * 10f))

        val goal = day.degrees(hour).toFloat()
        val gap = goal - degrees
        val pace = (5f + abs(gap) * 11f) * d
        degrees = if (abs(gap) <= pace) goal else degrees + if (gap > 0) pace else -pace

        val reference = day.clock.reference(cursor)
        val wanted = Painter.palette(day.clock.reference(floor(cursor + 0.5f)), day.airs[cursor.roundToInt().coerceIn(0, 23)])
        if (wanted !== palette && wipe >= 0.45f) { previous = palette; palette = wanted; wipe = 0f }
        if (wipe < 1f) wipe = minOf(1f, wipe + d / 0.3f)

        return CardState(
            cursor, reference, air, palette, if (day.blank) Float.NaN else degrees, day.bars, day.knob(hour), day.moonPhase, time,
            if (wipe < 1f) previous else null, wipe, labelWidth,
        )
    }
}
