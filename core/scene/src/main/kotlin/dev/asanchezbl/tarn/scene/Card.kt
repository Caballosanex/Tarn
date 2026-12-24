package dev.asanchezbl.tarn.scene

import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlin.math.sqrt

enum class Knob { Sun, Moon, Drop, Cloud, Flake }

/** One hour on the timeline. */
data class HourBar(val temperature: Float, val wet: Boolean)

/** A line of lettering in the top left corner, up to column [right] and between two rows. The sun and the moon step out from behind it. */
data class Keep(val right: Float, val top: Float, val bottom: Float)

/** Everything on the card except the smooth text. */
data class CardState(
    /** Position on the timeline, 0 to 24. Whole numbers sit on a bar. */
    val cursor: Float,
    /** The same moment on the painted day, see [SunClock]. */
    val reference: Float,
    val air: Air,
    val palette: Palette,
    /** Not a number while there is none to show. */
    val temperature: Float,
    val bars: List<HourBar>,
    val knob: Knob,
    val moonPhase: Float = 0.5f,
    /** Seconds. Leave at 0 for a still, such as the home screen widget. */
    val time: Float = 0f,
    /** Palette being replaced, dissolving out from the cursor as [wipe] goes from 0 to 1. */
    val previous: Palette? = null,
    val wipe: Float = 1f,
    val labelWidth: Int = 64,
    /** Extra sky above the painted card, in art pixels. The temperature and the lettering move down with the scene. */
    val drop: Int = 0,
    /** Bottom of the lettering in the top left corner. Stars and glow stay off it. */
    val labelFloor: Int = 46,
    /** Rows the near bank and the timeline on it have risen in front of the lake, as the page scrolls. */
    val lift: Int = 0,
    val keep: List<Keep> = emptyList(),
)

/**
 * Native pixel positions for the text a platform draws on top, and for touch targets.
 *
 * [low] is the card for a surface much wider than it is high. Lettering and numerals keep the size they have on the
 * full card. The timeline is flatter and the bank rises in front of the lake, so there is still a view between them.
 */
class CardLayout(val width: Int, val height: Int, val low: Boolean = false) {
    val margin = if (low) 17 else 20
    val pitch = (width - 2 * margin + 4) / 24f
    val baseline = height - if (low) 16 else 18

    /** How high the tallest bar stands above the shortest, and the middle of the handle above their foot. */
    val rise = if (low) 18f else 24f
    val handle = if (low) 15 else 18
    val cityBaseline = 27f
    val skyBaseline = 41.4f
    val hourBaseline = height - if (low) 45.5f else 54.2f
    val tickBaseline = height - if (low) 5.4f else 7.4f

    /** Right and upper edge of the temperature. */
    val numeralsRight = width - if (low) 15 else 18
    val numeralsTop = if (low) 12 else 16

    /** Rows of the lake in view behind the bank, and how many rows of the painting are cut off at the top. */
    private val lake = if (low) (22 + (height - 180) / 5).coerceAtLeast(height - BANK - LAKE_TOP).coerceIn(12, WATER) else WATER
    val lift = WATER - lake
    val cut = if (low) LAKE_TOP + lake - (height - BANK) else height.let { SceneRenderer.ART_H - it }
    fun barLeft(hour: Int): Int = margin + floor(hour * pitch + 0.5f).toInt()

    /** Width of a bar, and the middle of it. */
    val bar = (pitch * 0.6f).roundToInt().coerceAtLeast(3)
    val half = if (low) bar / 2f else 3f
    fun cursorX(cursor: Float): Float = margin + half + cursor * pitch
    fun hourAt(x: Float): Float = ((x - margin - half) / pitch).coerceIn(0f, 23f)

    companion object {
        const val CITY_SIZE = 14.6f
        const val SKY_SIZE = 9.8f
        const val HOUR_SIZE = 9.8f
        const val TICK_SIZE = 8f

        /** The far shore on the painted card, the depth of the lake there, and the solid bank of a [low] card. */
        private const val LAKE_TOP = 146
        private const val WATER = SceneRenderer.WATER_END - LAKE_TOP
        private const val BANK = 49

        /** The least a [low] card needs, in art pixels. */
        private const val LOW_W = 225
        private const val LOW_H = 124

        /** With this many rows the sun clears the mountain all day. */
        private const val LOW_SKY = 205

        /**
         * Screen pixels per art pixel for a [low] card, or 0 when the surface is not wide enough to need one.
         * [fair] is about the size the art has on the full card, and on anything but the flattest surface the view
         * decides whether it can be a step larger.
         */
        fun lowScaleFor(w: Int, h: Int, fair: Int): Int {
            if (w <= h) return 0
            if (w / (fair + 1) >= LOW_W && h / (fair + 1) >= LOW_SKY) return fair + 1
            return (fair downTo 1).firstOrNull { w / it >= LOW_W && h / it >= LOW_H } ?: 0
        }

        /**
         * Screen pixels per art pixel for a surface of [w] by [h] pixels. Always a whole number, so every art
         * pixel is a perfect square. Picks the scale closest to the 276 pixel wide original, then steps down
         * until [rows] art pixels fit in the height: 256 for the landscape, more when something sits above it.
         */
        fun scaleFor(w: Int, h: Int, rows: Int = 256): Int {
            val under = maxOf(1, w / SceneRenderer.ART_W)
            var s = if (w / (under + 1f) >= 252f) under + 1 else under
            while (s > 1 && h / s < rows && (s > 2 || h / s < 256)) s--
            return s
        }
    }
}

/** Draws a whole card into ARGB pixels: scene, temperature, timeline. */
class CardRenderer(val width: Int, val height: Int, private val crew: Crew = Crew.Solo, low: Boolean = false) {
    val layout = CardLayout(width, height, low)
    private val aside = width - SceneRenderer.ART_W
    // A card narrower than the painting loses more on the right, where there are only trees.
    private val scene = SceneRenderer(width, height, if (low && aside < 0) aside / 5 else aside / 2, -layout.cut, crew)
    private val sheet = Sheet(width, height, scene.index)

    /** How many seconds of [CardState.time] make a round, for a film that repeats. 0 lets time run on. */
    var loop by scene::loop

    fun render(s: CardState, out: IntArray) {
        scene.labelWidth = s.labelWidth
        scene.labelFloor = s.labelFloor
        scene.lift = s.lift + layout.lift
        scene.keep = s.keep
        scene.numeralsLeft = if (s.temperature.isNaN()) width.toFloat() else layout.numeralsRight - 20f - floor(s.temperature).toInt().toString().length * 40f
        scene.draw(s.reference, s.air, s.moonPhase, s.time)
        if (!s.temperature.isNaN()) sheet.temperature(s.temperature, layout.numeralsRight, layout.numeralsTop + s.drop)
        Timeline.draw(sheet, layout, s, layout.baseline - s.lift)
        Inks.paint(s, scene.index, width, height, layout.cursorX(s.cursor), height * 0.45f, out, crew)
    }
}

/**
 * The same card taken apart for a page that scrolls: the far scene with the temperature, and the near bank with the
 * timeline, so the bank can rise faster than the lake behind it.
 */
class Stage(val width: Int, val above: Int, private val crew: Crew = Crew.Solo) {
    val height = above + SceneRenderer.WATER_END
    val layout = CardLayout(width, above + SceneRenderer.ART_H)
    private val scene = SceneRenderer(width, height, oy = above, crew = crew).apply { foreground = false }
    private val shore = Reeds(width, (width - SceneRenderer.ART_W) / 2)
    private val far = Sheet(width, height, scene.index)
    private val near = Sheet(width, BANK)

    /** The lake and the sky, [width] x [height] pixels. */
    fun lake(s: CardState, out: IntArray) {
        scene.labelWidth = s.labelWidth
        scene.labelFloor = s.labelFloor
        scene.draw(s.reference, s.air, s.moonPhase, s.time)
        if (!s.temperature.isNaN()) far.temperature(s.temperature, width - 18, 16 + s.drop)
        Inks.paint(s, far.ink, width, height, layout.cursorX(s.cursor), height * 0.45f, out, crew)
    }

    /**
     * The near bank with the timeline, [width] x [BANK] pixels, clear where the lake shows through. It costs next to
     * nothing, so it can be drawn in the very frame a finger moves the handle, while the lake follows on other threads.
     */
    fun bank(s: CardState, out: IntArray) {
        shore.bank(near, s.air.wind, s.time)
        Timeline.draw(near, layout, s, BANK - 18)
        Inks.paint(s, near.ink, width, BANK, layout.cursorX(s.cursor), 0f, out)
    }

    companion object {
        const val BANK = SceneRenderer.ART_H - SceneRenderer.BANK_TOP
    }
}

private object Timeline {
    fun draw(sheet: Sheet, layout: CardLayout, s: CardState, baseline: Int) {
        val cx = layout.cursorX(s.cursor)
        if (s.bars.isNotEmpty()) {
            val lo = s.bars.minOf { it.temperature }
            val span = maxOf(s.bars.maxOf { it.temperature } - lo, 6f)
            // the bars beside the handle bow down to it
            val near = if (layout.low) layout.pitch * 0.8f else 8f
            val away = if (layout.low) layout.pitch * 2f else 20f
            for (h in s.bars.indices.take(24)) {
                val left = layout.barLeft(h)
                val d = abs(left + layout.half - cx)
                val room = ramp(near, away, d)
                val full = 5f + layout.rise * (s.bars[h].temperature - lo) / span
                val tall = (full * room).roundToInt()
                if (tall < 1) continue
                val tone = if (left + layout.half < cx) 2 else 1
                for (r in 1..tall) for (q in 0 until layout.bar) {
                    val x = left + q
                    val y = baseline - r
                    if (s.bars[h].wet && (x + y) and 1 == 1) continue
                    sheet.put(x, y, tone)
                }
            }
        }
        else for (h in 0 until 24) {
            // Nothing known yet: a row of stubs shows where the hours will stand.
            val left = layout.barLeft(h)
            if (abs(left + 3f - cx) < maxOf(15f, layout.pitch)) continue
            for (r in 1..3) for (q in 0 until if (layout.low) layout.bar else 5) sheet.put(left + q, baseline - r, if (left + 3f < cx) 2 else 1)
        }
        sheet.knob(s.knob, floor(cx + 0.5f).toInt(), baseline - layout.handle)
    }
}

/** Turns tones into colours, dissolving from one set of inks to the next. Clear pixels become transparent. */
object Inks {
    /** The change spreads out from [cx], [cy]. */
    fun paint(s: CardState, index: ByteArray, width: Int, height: Int, cx: Float, cy: Float, out: IntArray, crew: Crew = Crew.Solo) {
        val now = s.palette.tones
        val old = s.previous?.tones
        crew.rows(height) { from, until ->
            if (old == null || s.wipe >= 1f) {
                for (p in from * width until until * width) { val t = index[p].toInt(); out[p] = if (t < 0) 0 else now[t] }
            } else {
                val reach = 0.9f / sqrt(width.toFloat() * width + height * 0.6f * height * 0.6f)
                for (y in from until until) {
                    val dy = (y - cy) * (y - cy)
                    val row = (y and 7) * 8
                    for (x in 0 until width) {
                        val p = y * width + x
                        val t = index[p].toInt()
                        if (t < 0) { out[p] = 0; continue }
                        val k = s.wipe * 1.9f - sqrt((x - cx) * (x - cx) + dy) * reach
                        out[p] = if (k > Dither.m[row + (x and 7)]) now[t] else old[t]
                    }
                }
            }
        }
    }
}
