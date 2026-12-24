package dev.asanchezbl.tarn.scene

import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlin.math.sqrt

enum class Align { Start, Centre, End }

/** One line of smooth lettering, in grid pixels. On an arc, [x] is degrees clockwise from the top and [y] the radius. */
data class Line(
    val text: String, val x: Float, val y: Float, val size: Float, val tone: Int = 3,
    val align: Align = Align.Centre, val alpha: Float = 1f, val shadow: Boolean = false, val arc: Boolean = false, val room: Float = 0f,
)

/** The numbers that live at one place. */
data class Panel(
    val spot: Spot,
    val icon: Icon,
    val title: String,
    /** Digits and the few signs [Sheet.numerals] knows. */
    val value: String,
    val unit: String,
    val notes: List<String>,
    /** What the timeline shows while this place is open, one value an hour, 0 to 1. Null keeps the temperature. */
    val bars: List<Float>? = null,
)

/** One day of the week ahead. */
data class DayCell(val name: String, val knob: Knob, val high: Int, val low: Int)

/** Everything there is to say on the round screen. */
data class DialText(
    val city: String, val sky: String, val hour: String,
    val panels: Map<Spot, Panel>, val week: List<DayCell>, val day: Int,
)

/**
 * Composes the round screen's numerals, markers and timeline. The scene itself is drawn underneath by the platform,
 * which also says how wide a text is at a size, both in grid pixels.
 */
class Dial(private val lens: Lens, private val measure: (String, Float) -> Float) {
    private val v = lens.view
    private val c = v / 2f
    private val grid = kotlin.math.ceil(v).toInt()
    val sheet = Sheet(grid, grid)
    val lines = ArrayList<Line>()

    /** How far the view has been pulled down to refresh, from 0 to 1, and how far its arrow has turned. */
    var pull = 0f
    var spin = 0f

    /** True where the name of the place is written, along the upper left of the rim. */
    fun onName(px: Float, py: Float): Boolean {
        val x = px / lens.unit - c
        val y = py / lens.unit - c
        val angle = kotlin.math.atan2(x, -y) * 57.29578f
        return kotlin.math.hypot(x, y) > c * 0.66f && angle > START - 12f && angle < 34f
    }

    private val first = c - 83f
    private val pitch = 166f / 23f

    private fun barX(h: Float) = first + h * pitch

    /** The bars stand on the curve of the bezel. */
    private fun floorAt(x: Float): Float { val r = c - 6f; val d = x - c; return c + sqrt(maxOf(r * r - d * d, 0f)) }

    /** True where a touch at screen pixels belongs to the timeline. */
    fun onTimeline(px: Float, py: Float): Boolean {
        val x = px / lens.unit
        val y = py / lens.unit
        return x > first - 10f && x < v - first + 10f && y > floorAt(x.coerceIn(first, v - first)) - 34f
    }

    fun hourAt(px: Float): Float = ((px / lens.unit - first) / pitch).coerceIn(0f, 23f)

    fun compose(s: CardState, t: DialText) {
        sheet.clear()
        lines.clear()
        val depth = lens.depth
        val whole = 1f - ramp(0.12f, 0.55f, depth)
        val marks = ramp(0.45f, 0.95f, depth) * (1f - ramp(1.05f, 1.5f, depth))
        val inside = ramp(1.45f, 1.95f, depth)
        val panel = t.panels[lens.focus]
        val week = lens.focus == Spot.Reeds

        if (inside > 0f) curtain(inside, if (week) 0.44f else 0.455f)
        // In between, the rim belongs to the markers.
        val rim = maxOf(whole, ramp(1.35f, 1.7f, depth))
        if (rim > 0f) timeline(s, if (depth > 1.2f) panel?.bars else null, rim, whole)
        if (whole > 0f) { corner(s, t.city, t.sky, whole); hour(s, t.hour, whole) }
        if (marks > 0f) markers(s, t, marks)
        if (pull > 0f) {
            // The arrow that comes down when the view is pulled to refresh. It rests under the lettering on the rim,
            // to the left of the numerals.
            val numerals = if (s.temperature.isNaN()) 0f else 21f + s.temperature.roundToInt().toString().length * 40f
            val left = minOf(0f, 77f - numerals - 18f)
            val rest = c - sqrt((c - 30f) * (c - 30f) - left * left)
            val x = (c + left).roundToInt()
            val y = mix(-18f, rest, minOf(pull, 1.1f)).roundToInt()
            sheet.plate(x, y, 14.5f, if (pull >= 1f) 3 else 1)
            sheet.arrow(x, y, spin, if (pull >= 1f) 3 else 2)
        }
        if (inside > 0.35f) {
            val a = ramp(0.35f, 1f, inside)
            if (week) week(t, a) else if (panel != null) panel(panel, a)
        }
    }

    /** Only the ink rising over the shore, for questions to stand on. */
    fun veil() {
        sheet.clear()
        lines.clear()
        curtain(1f, 0.50f)
    }

    /** The scene at a glance with a sentence under it, for a tile. Nothing in it moves, so there is no timeline. */
    fun glance(s: CardState, city: String, sky: String, brief: String) {
        sheet.clear()
        lines.clear()
        curtain(1f, 0.70f)
        corner(s, city, sky, 1f)
        val size = 12.4f
        val rows = wrap(brief) { row, text -> measure(text, size) <= room(row) }
        for ((i, r) in rows.take(3).withIndex()) lines += Line(r, c, c + 65f + i * 14.5f, size, room = room(i))
    }

    /** How wide a line of the sentence may be before it meets the bezel. */
    private fun room(row: Int): Float { val y = 65f + row * 14.5f; val r = c - 9f; return 2f * sqrt(maxOf(r * r - y * y, 900f)) }

    // ---------------------------------------------------------------- the whole scene

    private fun corner(s: CardState, name: String, weather: String, a: Float) {
        if (a > 0.5f && !s.temperature.isNaN()) sheet.temperature(s.temperature, (c + 77f).toInt(), 32)
        // Both on the rim when they fit, like the two lines in the corner of the card. Otherwise the sky goes below.
        val r = c - 14f
        val city = degrees(measure(name, 13.4f), r)
        val sky = degrees(measure(weather, 11.2f), r)
        lines += Line(name, START, r, 13.4f, align = Align.Start, alpha = a, arc = true, room = 92f)
        if (city + sky + 5f <= 96f) lines += Line(weather, START + city + 5f, r, 11.2f, align = Align.Start, alpha = a, arc = true, room = 96f)
        else lines += Line(weather, START, c - 27.5f, 11.2f, align = Align.Start, alpha = a, arc = true, room = 58f, shadow = true)
    }

    private fun hour(s: CardState, text: String, a: Float) {
        val x = barX(s.cursor)
        val up = if (s.knob == Knob.Drop) 34f else 29f
        if (x <= c) {
            lines += Line(text, x + (c - x) * 0.10f, floorAt(x) - up, 11.2f, alpha = a, shadow = true)
            return
        }
        // On the right the cottage is in the way, so the later it gets, the further the hour moves out over the water.
        val y = floorAt(x) - 12f
        val lake = c + 46f
        val far = sqrt((c - x) * (c - x) + (lake - y) * (lake - y))
        val out = up - 7.5f + (x - c) / far * 11f
        lines += Line(text, x + (c - x) / far * out, y + (lake - y) / far * out + 4f, 11.2f, alpha = a, shadow = true)
    }

    private fun degrees(length: Float, radius: Float) = length / radius * 57.29578f

    // ---------------------------------------------------------------- the places

    /** The bubbles where they were last drawn, for taps: x, y and radius for each [Spot]. */
    private val bx = FloatArray(Spot.entries.size)
    private val by = FloatArray(bx.size)
    private val br = FloatArray(bx.size)

    /**
     * Like a honeycomb of apps: bubbles sit on their places near the middle, and shrink and gather along the rim
     * when their place is out of view, so all of them can always be reached.
     */
    private fun markers(s: CardState, t: DialText, a: Float) {
        for (spot in Spot.entries) {
            val i = spot.ordinal
            val p = World.mark(spot, s.reference, s.moonPhase)
            val x = (p.x - lens.centre.x) * lens.scale / lens.unit
            val y = (p.y - lens.centre.y) * lens.scale / lens.unit
            val out = kotlin.math.hypot(x, y)
            val start = c * 0.58f
            val reach = c * 0.26f
            val held = if (out <= start) out else start + reach * (1f - kotlin.math.exp(-(out - start) / (reach * 1.5f)))
            val k = if (out < 0.01f) 1f else held / out
            bx[i] = c + x * k
            by[i] = c + y * k
            br[i] = if (spot == lens.focus) 25f else mix(20f, 13f, ramp(c * 0.62f, c * 0.84f, held))
        }
        repeat(14) {
            for (i in bx.indices) for (j in i + 1 until bx.size) {
                val dx = bx[j] - bx[i]
                val dy = by[j] - by[i]
                val d = maxOf(kotlin.math.hypot(dx, dy), 0.01f)
                val push = br[i] + br[j] + 4f - d
                if (push <= 0f) continue
                val fixed = lens.focus.ordinal
                val share = if (i == fixed) 0f else if (j == fixed) 1f else 0.5f
                bx[i] -= dx / d * push * share
                by[i] -= dy / d * push * share
                bx[j] += dx / d * push * (1f - share)
                by[j] += dy / d * push * (1f - share)
            }
            for (i in bx.indices) {
                val out = kotlin.math.hypot(bx[i] - c, by[i] - c)
                val most = c - br[i] - 5f
                if (out > most) { bx[i] = c + (bx[i] - c) * most / out; by[i] = c + (by[i] - c) * most / out }
            }
        }
        for (spot in Spot.entries) t.panels[spot]?.let { marker(it, spot.ordinal, a) }
    }

    fun spotAt(px: Float, py: Float): Spot? {
        val x = px / lens.unit
        val y = py / lens.unit
        return Spot.entries.minByOrNull { kotlin.math.hypot(bx[it.ordinal] - x, by[it.ordinal] - y) - br[it.ordinal] }
            ?.takeIf { kotlin.math.hypot(bx[it.ordinal] - x, by[it.ordinal] - y) < maxOf(br[it.ordinal], 24f) }
    }

    /** A round plate of ink with a picture and a number, on the art's own grid. */
    private fun marker(p: Panel, i: Int, a: Float) {
        val near = p.spot == lens.focus
        val cx = bx[i].roundToInt()
        val cy = by[i].roundToInt()
        val r = br[i] * (0.55f + 0.45f * a)
        val edge = (r + 1.5f) * (r + 1.5f)
        for (y in -28..28) for (x in -28..28) {
            val d = (x * x + y * y).toFloat()
            if (d > edge || !sheet.veil(cx + x, cy + y, a)) continue
            sheet.put(cx + x, cy + y, if (d > r * r) (if (near) 3 else 1) else 0)
        }
        if (a < 0.6f) return
        val tone = if (near) 3 else 2
        val short = when (p.unit) { "%" -> p.value + "%"; else -> p.value }
        val worded = short.isNotEmpty() && r > 16.5f
        sheet.icon(p.icon, cx - 6, if (worded) cy - (if (near) 18 else 14) else cy - 6, tone, shadow = false)
        if (worded) lines += Line(short, cx + 0.5f, cy + (if (near) 13f else 12f), if (near) 15f else 12f, tone, alpha = ramp(0.6f, 1f, a), room = 2f * r - 5f)
    }

    // ---------------------------------------------------------------- inside one place

    private val uneven = FloatArray(grid) { (Noise.at(it * 0.07f, 3.3f) - 0.5f) * 9f }
    private val ledge = FloatArray(grid)
    private val sides = FloatArray(grid)

    /** Ink rises from the bottom like the reeds, through the same dither as the sky. */
    private fun curtain(a: Float, from: Float) {
        val top = v * (1f - (1f - from) * a)
        sheet.shade((top - 30f).toInt(), grid) { x, y -> clamp01((y - top + 30f + uneven[x]) / 38f) * a }
    }

    private fun panel(p: Panel, a: Float) {
        lines += Line(p.title, c, c + 8f, 12f, 2, alpha = a)
        val w = sheet.numeralsWidth(p.value)
        val unit = if (p.unit.isEmpty()) 0f else 5f + p.unit.length * 6.8f
        val x = (c - (w + unit) / 2f).roundToInt()
        if (a > 0.5f) sheet.numerals(p.value, x, (c + 13.5f).toInt())
        if (p.unit.isNotEmpty()) lines += Line(p.unit, x + w + 5f, c + 44f, 13.4f, align = Align.Start, alpha = a)
        for ((i, n) in p.notes.withIndex()) lines += Line(n, c, c + 58.5f + i * 13.2f, 11.4f, if (i == 0) 3 else 2, alpha = a, room = 148f - i * 22f)
    }

    private fun cellX(i: Int, n: Int) = c + (i - (n - 1) / 2f) * WEEK_PITCH

    private fun week(t: DialText, a: Float) {
        val n = t.week.size
        for ((i, d) in t.week.withIndex()) {
            val x = cellX(i, n)
            val on = i == t.day
            val tone = if (on) 3 else 2
            if (on && a > 0.5f) for (y in (c - 9f).toInt()..(c + 56f).toInt()) for (q in -12..12) {
                val corner = (abs(q) > 10) && (y < c - 7f || y > c + 54f)
                if (!corner) sheet.put(x.roundToInt() + q, y, 1)
            }
            lines += Line(d.name, x, c + 3f, 11f, tone, alpha = a)
            if (a > 0.5f) sheet.badge(d.knob, x.roundToInt() - 6, (c + 10f).toInt(), tone)
            lines += Line("${d.high}\u00b0", x + 1.5f, c + 37f, 12.4f, 3, alpha = a)
            lines += Line("${d.low}\u00b0", x + 1.5f, c + 51f, 12.4f, 2, alpha = a)
        }
    }

    /** The day under a tap, while the week is open. */
    fun dayAt(px: Float, py: Float, n: Int): Int? {
        val y = py / lens.unit - c
        if (y < -16f || y > 58f) return null
        val i = ((px / lens.unit - c) / WEEK_PITCH + (n - 1) / 2f).roundToInt()
        return i.takeIf { it in 0 until n }
    }

    // ---------------------------------------------------------------- timeline

    private fun timeline(s: CardState, own: List<Float>?, a: Float, whole: Float) {
        val cx = barX(s.cursor)
        val lo = s.bars.minOfOrNull { it.temperature } ?: 0f
        val span = maxOf((s.bars.maxOfOrNull { it.temperature } ?: 0f) - lo, 6f)
        // a dark ledge, so the bars read over water and reeds alike
        // and it swells into a little mound that carries the hour along
        for (x in 0 until grid) {
            val near = (x - cx) / 30f
            ledge[x] = floorAt(x.toFloat()) - 21f - 22f * whole * kotlin.math.exp(-near * near) - (Noise.at(x * 0.31f, 7.7f) - 0.5f) * 5f
            sides[x] = a * ramp(first - 16f, first - 2f, x.toFloat()) * ramp(v - first + 16f, v - first + 2f, x.toFloat())
        }
        sheet.shade((v * 0.5f).toInt(), grid) { x, y -> clamp01((y - ledge[x]) / 9f) * sides[x] }
        if (a < 0.5f) return
        for (h in 0 until 24) {
            val mid = barX(h.toFloat())
            val room = ramp(7f, 16f, abs(mid - cx))
            // with nothing known yet there are only stubs
            val share = own?.get(h) ?: s.bars.getOrNull(h)?.let { (it.temperature - lo) / span } ?: -0.1f
            val tall = ((if (own != null) 1.6f else 4f) + 16f * share) * room * ramp(0.5f, 1f, a)
            val left = (mid - 2.5f).roundToInt()
            val base = floorAt(mid).roundToInt()
            val tone = if (mid < cx) 2 else 1
            for (r in 1..tall.roundToInt()) for (q in 0 until 5) {
                if (s.bars.getOrNull(h)?.wet == true && own == null && (left + q + base - r) and 1 == 1) continue
                sheet.put(left + q, base - r, tone)
            }
        }
        // The crescent leans to the right, so it moves in to stay clear of the bezel.
        sheet.knob(s.knob, floor(cx + 0.5f).toInt() - if (s.knob == Knob.Moon) 4 else 0, floorAt(cx).roundToInt() - 12)
    }

    private companion object {
        const val WEEK_PITCH = 26f

        /** Where the name of the place starts on the rim, in degrees from the top. */
        const val START = -66f
    }
}

/** Breaks a text into lines, as long as [fits] says that the row can take it. */
private fun wrap(text: String, fits: (row: Int, text: String) -> Boolean): List<String> {
    val rows = ArrayList<String>()
    var line = ""
    for (word in text.split(' ')) {
        val more = if (line.isEmpty()) word else "$line $word"
        if (line.isEmpty() || fits(rows.size, more)) { line = more; continue }
        rows += line
        line = word
    }
    return rows + line
}
