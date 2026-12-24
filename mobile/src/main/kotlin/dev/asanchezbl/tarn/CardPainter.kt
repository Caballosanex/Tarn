package dev.asanchezbl.tarn

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.text.TextPaint
import android.text.TextUtils
import androidx.core.content.res.ResourcesCompat
import dev.asanchezbl.tarn.scene.CardLayout
import dev.asanchezbl.tarn.scene.CardRenderer
import dev.asanchezbl.tarn.scene.CardState
import dev.asanchezbl.tarn.scene.Edge
import dev.asanchezbl.tarn.scene.Keep
import dev.asanchezbl.tarn.scene.Knob
import dev.asanchezbl.tarn.scene.Rim
import dev.asanchezbl.tarn.scene.SceneDay
import dev.asanchezbl.tarn.scene.SceneRenderer
import dev.asanchezbl.tarn.shared.R
import kotlin.math.abs
import kotlin.math.roundToInt

/** The words that go on one card. */
data class Caption(val city: String, val sky: String, val hour: String, val ticks: List<String>)

/**
 * Puts the pixel scene and the smooth lettering together on a surface of [width] by [height] real pixels.
 * Art pixels are scaled by a whole number and never filtered. Not thread safe.
 */
class CardPainter(
    context: Context, val width: Int, val height: Int, rows: Int = 256,
    /** How the card ends, and the radius of its corners in real pixels. */
    edge: Edge = Edge.Plain, val corner: Float = 0f,
) {
    private val lowScale = CardLayout.lowScaleFor(width, height, context.resources.displayMetrics.density.roundToInt())
    private val low = lowScale > 0
    val scale = if (low) lowScale else CardLayout.scaleFor(width, height, rows)

    /** Lettering on a low card, compared to the full one. It keeps its real size when the art is a step smaller. */
    private val type = if (low) (context.resources.displayMetrics.density * 1.3f / scale).coerceIn(1f, 1.22f) else 1f
    val artW = (width + scale - 1) / scale
    val artH = (height + scale - 1) / scale
    private val renderer = CardRenderer(artW, artH, Hands, low)
    val layout: CardLayout get() = renderer.layout

    // Anything that does not divide evenly is cropped from the sides and the sky.
    val left = -((artW * scale - width) / 2)
    val top = height - artH * scale

    // A pixel that is only partly in view would spoil the outline.
    private val rim = Rim(edge, corner / scale, if (left < 0) 1 else 0, if (top < 0) 1 else 0, (width - left) / scale, (height - top) / scale)

    private val pixels = IntArray(artW * artH)
    private val art = Bitmap.createBitmap(artW, artH, Bitmap.Config.ARGB_8888)
    private val plain = Paint().apply { isFilterBitmap = false; isAntiAlias = false }
    private val pen = TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
        typeface = ResourcesCompat.getFont(context, R.font.tarn_sans)
    }

    /** How wide the city label is, in art pixels. The renderer keeps the sun's glow off it. */
    fun labelWidth(city: String): Int = measure(city, CardLayout.CITY_SIZE).toInt().coerceIn(24, 140)

    /**
     * Makes room for a clock. With enough height it gets its own strip of sky and the painted card stays as it is
     * below. On a short widget it takes the place of the city, which joins the weather on one line.
     *
     * [ticking] is the widest time the clock can show and [alarm] the text beside it, both in the system font.
     */
    fun clockSpot(degrees: Int, ticking: Paint, alarm: String?): ClockSpot {
        if (low) return lowSpot(degrees, ticking, alarm)
        val spare = artH - SceneRenderer.ART_H
        val strip = spare >= STRIP
        val drop = if (strip) minOf(spare, 44) else 0
        val top = if (strip) 11f + (drop - STRIP) * 0.2f else 15f
        // Capitals of the city start 17 rows into the painted card.
        var cap = if (strip) minOf(17f + drop - 8f - top, 33f) else 19f
        val room = if (strip) artW - 2f * layout.margin else roomBesides(digits(degrees)) + 2f
        fun wide(c: Float): Float {
            ticking.textSize = c / CAP * scale
            val time = ticking.measureText("00:00") / scale
            ticking.textSize = CardLayout.SKY_SIZE * scale
            return time + if (alarm == null) 0f else ticking.measureText(alarm) / scale + ALARM_GAP + Bell.WIDTH + 3f
        }
        while (cap > 13f && wide(cap) > room) cap -= 0.5f
        return ClockSpot(cap / CAP, top + cap, wide(cap), drop, strip, if (strip) 46 + drop else 53)
    }

    /** On a low card the clock stands at the top, with the city and the weather in two lines under it. */
    private fun lowSpot(degrees: Int, ticking: Paint, alarm: String?): ClockSpot {
        val room = roomBesides(digits(degrees)) + 4f
        fun wide(c: Float): Float {
            ticking.textSize = c / CAP * scale
            val time = ticking.measureText("00:00") / scale
            ticking.textSize = alarmSize * scale
            return time + if (alarm == null) 0f else ticking.measureText(alarm) / scale + ALARM_GAP + Bell.WIDTH + 3f
        }
        var cap = 19f * type
        while (cap > 13f && wide(cap) > room) cap -= 0.5f
        val baseline = layout.numeralsTop + 2f + cap
        return ClockSpot(cap / CAP, baseline, wide(cap), 0, false, (baseline + LOW_LINE * 1.8f * type).toInt() + 2)
    }

    /** Size of the time beside the bell. */
    val alarmSize: Float get() = CardLayout.SKY_SIZE * type

    /** Art pixels to real pixels, matching where [draw] puts things. */
    fun x(art: Float) = art * scale + left
    fun y(art: Float) = art * scale + top.coerceAtLeast(-scale)

    fun still(day: SceneDay, hour: Int, c: Caption, spot: ClockSpot?): CardState {
        if (spot == null) return day.still(hour, labelWidth(c.city))
        if (low) {
            val city = spot.baseline + LOW_LINE * type
            val sky = spot.baseline + LOW_LINE * 1.8f * type
            val room = roomBesides(digits(day.degrees(hour)))
            val lines = listOf(spot.width to spot.baseline, measure(c.city, CardLayout.CITY_SIZE * type) to city, measure(c.sky, LOW_SKY * type) to sky)
            var top = 0f
            val keep = lines.map { (w, base) -> Keep(layout.margin + minOf(w, room + 4f), top, base + 2f).also { top = base + 2f } }
            return day.still(hour, lines.maxOf { it.first }.toInt().coerceIn(24, 150), 0, spot.floor).copy(keep = keep)
        }
        val words = if (spot.strip) labelWidth(c.city) else measure(oneLine(c), CardLayout.SKY_SIZE).toInt()
        val widest = if (spot.strip) words else maxOf(words, spot.width.toInt())
        return day.still(hour, widest.coerceIn(24, 150), spot.drop, spot.floor)
    }

    /** The painted part, [artW] by [artH] colours. In a film [loop] is how many seconds it takes until it starts over. */
    fun paint(state: CardState, out: IntArray, loop: Float = 0f) {
        renderer.loop = loop
        renderer.render(state, out)
        rim.cut(out, artW, artH)
    }

    fun draw(state: CardState, caption: Caption, canvas: Canvas, spot: ClockSpot? = null) {
        paint(state, pixels)
        art.setPixels(pixels, 0, artW, 0, 0, artW, artH)
        canvas.save()
        canvas.translate(left.toFloat(), top.toFloat())
        canvas.scale(scale.toFloat(), scale.toFloat())
        canvas.drawBitmap(art, 0f, 0f, plain)
        canvas.restore()
        letters(state, caption, canvas, spot)
    }

    private fun digits(degrees: Int) = abs(degrees).toString().length + if (degrees < 0) 1 else 0

    /** Width left of the temperature. */
    private fun roomBesides(digits: Int) = layout.numeralsRight - 60f - (digits - 1) * 40f - layout.margin - 8f

    private fun oneLine(c: Caption) = "${c.city} \u00b7 ${c.sky}"

    /** The smooth lettering that goes on top. */
    fun letters(s: CardState, c: Caption, canvas: Canvas, spot: ClockSpot?) {
        val room = if (s.temperature.isNaN()) artW - 2f * layout.margin else roomBesides(digits(s.temperature.toInt()))
        val x0 = layout.margin - 0.3f
        pen.color = s.palette.light
        if (spot == null || spot.strip) {
            text(canvas, c.city, x0, layout.cityBaseline + s.drop, CardLayout.CITY_SIZE, room)
            text(canvas, c.sky, x0, layout.skyBaseline + s.drop, CardLayout.SKY_SIZE, room)
        } else if (low) {
            // The mountain and its clouds stand behind these, so they carry the same hard shadow as the numerals.
            for ((colour, d) in listOf(s.palette.ink to 0.8f, s.palette.light to 0f)) {
                pen.color = colour
                text(canvas, c.city, x0 + d, spot.baseline + LOW_LINE * type + d, CardLayout.CITY_SIZE * type, room)
                text(canvas, c.sky, x0 + d, spot.baseline + LOW_LINE * 1.8f * type + d, LOW_SKY * type, room)
            }
        } else {
            // This line runs over the peak, so it carries the same hard shadow as the numerals.
            pen.color = s.palette.ink
            text(canvas, oneLine(c), x0 + 0.7f, spot.baseline + 13.7f, CardLayout.SKY_SIZE, room)
            pen.color = s.palette.light
            text(canvas, oneLine(c), x0, spot.baseline + 13f, CardLayout.SKY_SIZE, room)
        }

        val lift = if (s.knob == Knob.Drop) 3f else 0f
        val half = measure(c.hour, CardLayout.HOUR_SIZE * type) / 2f
        val x = layout.cursorX(s.cursor).coerceIn(layout.margin + half - 4f, artW - 14f - half)
        pen.textAlign = Paint.Align.CENTER
        if (low) {
            pen.color = s.palette.ink
            text(canvas, c.hour, x + 0.7f, layout.hourBaseline - lift + 0.7f, CardLayout.HOUR_SIZE * type)
            pen.color = s.palette.light
        }
        text(canvas, c.hour, x, layout.hourBaseline - lift, CardLayout.HOUR_SIZE * type)

        pen.color = s.palette.mist
        for ((i, t) in c.ticks.withIndex()) {
            pen.textAlign = if (i == 0) Paint.Align.LEFT else Paint.Align.CENTER
            text(canvas, t, if (i == 0) layout.margin.toFloat() else layout.barLeft(i * 6) + layout.half, layout.tickBaseline, CardLayout.TICK_SIZE * type)
        }
        pen.textAlign = Paint.Align.LEFT
    }

    private fun measure(t: String, size: Float): Float {
        pen.textSize = size * scale
        return pen.measureText(t) / scale
    }

    private fun text(canvas: Canvas, t: String, x: Float, y: Float, size: Float, room: Float = Float.MAX_VALUE) {
        // Long names shrink a little before they are cut.
        val wide = measure(t, size)
        if (wide > room) pen.textSize = size * scale * (room / wide).coerceAtLeast(0.74f)
        val fitted = if (wide * 0.74f <= room) t else TextUtils.ellipsize(t, pen, room * scale, TextUtils.TruncateAt.END).toString()
        canvas.drawText(fitted, x(x), y(y), pen)
    }

    fun hourAt(px: Float): Float = layout.hourAt((px - left) / scale)

    /** Left edge of the first touch column and the width of each, in real pixels. */
    val firstColumn: Float get() = left + (layout.margin + layout.half - layout.pitch / 2f) * scale
    val columnWidth: Float get() = layout.pitch * scale

    /** Height of the timeline panel, in real pixels. */
    val panelHeight: Int get() = (if (low) 54 else 72) * scale

    companion object {
        /** Capital height of the system sans, relative to its size. */
        private const val CAP = 0.711f

        /** Size of the weather under the city on a low card, and the step from line to line. */
        private const val LOW_SKY = 11.4f
        private const val LOW_LINE = 16.4f

        /** Space between the clock and the alarm. */
        const val ALARM_GAP = 8f

        /** The least extra sky that holds a clock, and the art rows a widget needs for it. */
        private const val STRIP = 20
        const val WITH_CLOCK = SceneRenderer.ART_H + STRIP
    }
}

/** Where the clock goes, in art pixels. */
data class ClockSpot(
    val size: Float,
    val baseline: Float,
    val width: Float,
    /** How far the painted card moves down. */
    val drop: Int,
    /** True when the clock has sky of its own above the card. */
    val strip: Boolean,
    val floor: Int,
)

/** The alarm bell, drawn on the same pixel grid as the scene. */
object Bell {
    private val rows = arrayOf(
        "....#....",
        "..#####..",
        ".#######.",
        ".#######.",
        ".#######.",
        ".#######.",
        "#########",
        "#########",
        ".........",
        "...###...",
    )
    const val WIDTH = 9
    const val HEIGHT = 10

    fun bitmap(scale: Int, ink: Int, shadow: Int): Bitmap {
        val b = Bitmap.createBitmap((WIDTH + 1) * scale, (HEIGHT + 1) * scale, Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        val p = Paint()
        for ((offset, colour) in listOf(1 to shadow, 0 to ink)) {
            p.color = colour
            for ((r, row) in rows.withIndex()) for ((q, on) in row.withIndex()) if (on == '#') {
                val x = (q + offset) * scale.toFloat()
                val y = (r + offset) * scale.toFloat()
                c.drawRect(x, y, x + scale, y + scale, p)
            }
        }
        return b
    }
}
