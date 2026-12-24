package dev.asanchezbl.tarn.scene

import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** Small pictures for the places in the scene. */
enum class Icon { Sun, Moon, Peak, Leaf, Wind, Horizon, Drop, Flake, Week, Star, Pin, Here, Back, Cross, Plus, Search }

/**
 * A grid of tones that numerals and sprites are stamped on, 0 (ink) to 3 (light). [CLEAR] lets whatever lies
 * underneath show through.
 */
class Sheet(val width: Int, val height: Int, val ink: ByteArray = ByteArray(width * height)) {
    fun clear() = ink.fill(CLEAR)

    fun put(x: Int, y: Int, tone: Int) {
        if (x in 0 until width && y in 0 until height) ink[y * width + x] = tone.toByte()
    }

    /** Fills with ink where [amount], 0 to 1, beats the dither. */
    inline fun shade(top: Int, bottom: Int, amount: (x: Int, y: Int) -> Float) {
        for (y in maxOf(top, 0) until minOf(bottom, height)) for (x in 0 until width) {
            val a = amount(x, y)
            if (a > 0f && veil(x, y, a)) put(x, y, 0)
        }
    }

    fun veil(x: Int, y: Int, a: Float) = a > Dither.at(x, y)

    // ---------------------------------------------------------------- numerals

    /** Digits roll like an odometer when [value] is between two whole degrees. [right] is the edge of the ring. */
    fun temperature(value: Float, right: Int, top: Int) {
        ring(right - 22, top + 1)
        val n = floor(value).toInt()
        val f = value - n
        val a = n.toString()
        val b = (n + 1).toString()
        val len = if (f == 0f) a.length else maxOf(a.length, b.length)
        for (k in 0 until len) {
            val x = right - 60 - k * 40
            val ca = a.getOrNull(a.length - 1 - k)
            val cb = b.getOrNull(b.length - 1 - k)
            if (f == 0f || ca == cb) { if (ca != null) glyph(ca, x, top, null) } else {
                val roll = f * f * (3 - 2 * f)
                if (ca != null) glyph(ca, x, top - (roll * 78f).roundToInt(), top)
                if (cb != null) glyph(cb, x, top + ((1f - roll) * 78f).roundToInt(), top)
            }
        }
    }

    /** While a digit rolls it only shows inside [window], the row its slot starts on. */
    private fun glyph(c: Char, x: Int, y: Int, window: Int?) {
        for (pass in 0..2) for (r in 0 until 62) for (q in 0 until 36) {
            val on = if (c == '-') r in 27..34 && q in 6..27 && !((r == 27 || r == 34) && (q == 6 || q == 27)) else DIGITS[((c - '0') * 62 + r) * 36 + q]
            if (!on) continue
            val shift = 2 - pass
            val px = x + q + shift
            val py = y + r + shift
            if (window != null) {
                val edge = minOf(py - (window - 8), window + 70 - py)
                if (edge < 9 && edge / 9f <= Dither.at(px, py)) continue
            }
            put(px, py, if (pass == 2) 3 else 0)
        }
    }

    private fun ring(x: Int, y: Int) {
        for (pass in 0..2) for (r in 0 until 22) for (q in 0 until 22) {
            val dx = q - 10.5f
            val dy = r - 10.5f
            val d = dx * dx + dy * dy
            if (d > 122f || d < 27f) continue
            val shift = 2 - pass
            put(x + q + shift, y + r + shift, if (pass == 2) 3 else 0)
        }
    }

    /** The same numerals at half size, [NUMERAL] rows tall, for anything that is not the temperature. */
    fun numerals(text: String, x: Int, y: Int, tone: Int = 3) {
        for (pass in 0..1) {
            var at = x
            for (c in text) {
                val shift = 1 - pass
                val t = if (pass == 1) tone else 0
                when (c) {
                    in '0'..'9' -> for (r in 0 until NUMERAL) for (q in 0 until 18) if (HALF[((c - '0') * NUMERAL + r) * 18 + q]) put(at + q + shift, y + r + shift, t)
                    '-' -> for (r in 13..16) for (q in 1..11) put(at + q + shift, y + r + shift, t)
                    ',' -> for (r in 26..34) for (q in 0..4) {
                        val on = if (r <= 30) !((r == 26) && (q == 0 || q == 4)) else q in (if (r < 33) 2 else 1)..(if (r < 33) 4 else 3)
                        if (on) put(at + q + shift, y + r + shift, t)
                    }
                    '.' -> for (r in 26..30) for (q in 0..4) if (!((r == 26 || r == 30) && (q == 0 || q == 4))) put(at + q + shift, y + r + shift, t)
                    ':' -> for (r in 0..4) for (q in 0..4) if (!((r == 0 || r == 4) && (q == 0 || q == 4))) {
                        put(at + q + shift, y + 8 + r + shift, t)
                        put(at + q + shift, y + 19 + r + shift, t)
                    }
                    '\u00b0' -> for (r in 0..10) for (q in 0..10) {
                        val d = (q - 5) * (q - 5) + (r - 5) * (r - 5)
                        if (d in 7..29) put(at + q + shift, y + r + shift, t)
                    }
                }
                at += advance(c)
            }
        }
    }

    fun numeralsWidth(text: String): Int = text.sumOf(::advance) - 3

    private fun advance(c: Char) = when (c) { in '0'..'9' -> 19; '-' -> 15; '.', ',', ':' -> 8; '\u00b0' -> 14; else -> 7 }

    // ---------------------------------------------------------------- sprites

    fun knob(k: Knob, cx: Int, cy: Int, tone: Int = 3) {
        when (k) {
            Knob.Sun -> for (y in -10..10) for (x in -10..10) if (x * x + y * y <= 108) put(cx + x, cy + y, tone)
            Knob.Moon -> stamp(MOON, 21, cx - 8, cy - 10, tone)
            Knob.Drop -> stamp(DROP, 27, cx - 10, cy - 16, tone)
            Knob.Cloud -> for (y in -10..7) for (x in -13..13) {
                val on = (x + 6) * (x + 6) + (y - 2) * (y - 2) <= 34 || x * x + (y + 2) * (y + 2) <= 56 ||
                    (x - 7) * (x - 7) + (y - 2) * (y - 2) <= 30 || (y in 2..7 && x in -8..8)
                if (on && y <= 7) put(cx + x, cy + y, tone)
            }
            Knob.Flake -> for (y in -10..10) for (x in -10..10) {
                val ax = abs(x)
                val ay = abs(y)
                val arm = (ax <= 1 && ay <= 10) || (ay <= 1 && ax <= 10) || (abs(ax - ay) <= 1 && ax <= 7 && ay <= 7)
                val barb = (ay in 6..8 && ax == 10 - ay + (ay - 6) * 2 - 1) || (ax in 6..8 && ay == 10 - ax + (ax - 6) * 2 - 1)
                if (arm || barb) put(cx + x, cy + y, tone)
            }
        }
    }

    private fun stamp(bits: BooleanArray, rows: Int, x: Int, y: Int, tone: Int) {
        for (r in 0 until rows) for (q in 0 until 24) if (bits[r * 24 + q]) put(x + q, y + r, tone)
    }

    /** A small icon with its top left corner at [x], [y]. Icons are [ICON] pixels square. */
    fun icon(i: Icon, x: Int, y: Int, tone: Int = 3, shadow: Boolean = true) = picture(ICONS.getValue(i), x, y, tone, shadow)

    /** The weather of a day or an hour as a small icon. */
    fun badge(k: Knob, x: Int, y: Int, tone: Int = 3, shadow: Boolean = false) = picture(BADGES.getValue(k), x, y, tone, shadow)

    private fun picture(rows: Array<String>, x: Int, y: Int, tone: Int, shadow: Boolean) {
        for (pass in (if (shadow) 0 else 1)..1) for ((r, row) in rows.withIndex()) for ((q, c) in row.withIndex()) {
            if (c == '#') put(x + q + 1 - pass, y + r + 1 - pass, if (pass == 1) tone else 0)
        }
    }

    /**
     * The turning arrow, 17 pixels across, around [cx], [cy]. [turn] goes from 0 to 1 and moves in twelve steps, so
     * every position is a clean drawing.
     */
    fun arrow(cx: Int, cy: Int, turn: Float, tone: Int = 3) {
        val at = floor(turn * 12f) / 12f * 6.2832f
        for (y in -8..8) for (x in -8..8) {
            val r = sqrt((x * x + y * y).toFloat())
            // How far along the circle, clockwise from the head of the arrow.
            var a = (kotlin.math.atan2(y.toFloat(), x.toFloat()) - at) % 6.2832f
            if (a < 0) a += 6.2832f
            val ring = r in 4.7f..6.9f && a in 1.15f..6.1f
            val head = (a > 5.75f || a < 0.35f) && abs(r - 5.8f) < 3.3f * (1f - ((a - 5.75f + 6.2832f) % 6.2832f) / 0.9f)
            if (ring || head) put(cx + x, cy + y, tone)
        }
    }

    /** A round plate of ink with a rim, for something that has to read on any sky. */
    fun plate(cx: Int, cy: Int, r: Float, rim: Int) {
        val edge = (r + 1.5f) * (r + 1.5f)
        for (y in -r.toInt() - 2..r.toInt() + 2) for (x in -r.toInt() - 2..r.toInt() + 2) {
            val d = (x * x + y * y).toFloat()
            if (d <= edge) put(cx + x, cy + y, if (d > r * r) rim else 0)
        }
    }

    companion object {
        const val CLEAR: Byte = -1
        const val NUMERAL = 31
        const val ICON = 13

        private val DIGITS = Packed.oneBit(SceneArt.DIGITS, 10 * 62 * 36)
        private val DROP = Packed.oneBit(SceneArt.KNOB_DROP, 27 * 24)
        private val MOON = Packed.oneBit(SceneArt.KNOB_MOON, 21 * 24)

        /** Two by two art pixels of the big numerals become one. */
        private val HALF = BooleanArray(10 * NUMERAL * 18) { i ->
            val r = i / 18 * 2
            val q = i % 18 * 2
            var n = 0
            for (a in 0..1) for (b in 0..1) if (DIGITS[(r + a) * 36 + q + b]) n++
            n >= 2
        }

        private val sun = arrayOf(
            "......#......", "..#...#...#..", "...#.....#...", ".....###.....", "....#####....", "...#######...", "##.#######.##",
            "...#######...", "....#####....", ".....###.....", "...#.....#...", "..#...#...#..", "......#......",
        )
        private val moon = arrayOf(
            ".....###.....", "...####......", "..####.......", ".####........", ".####........", "#####........", "#####........",
            "######.......", ".######....#.", ".###########.", "..#########..", "...#######...", ".....###.....",
        )
        private val drop = arrayOf(
            "......#......", "......#......", ".....###.....", ".....###.....", "....#####....", "...#######...", "...#######...",
            "..#########..", "..#########..", "..#########..", "..#########..", "...#######...", "....#####....",
        )

        private val flake = arrayOf(
            "......#......", "....#.#.#....", ".#...###...#.", "..#...#...#..", "...#..#..#...", ".#..#.#.#..#.", "#############",
            ".#..#.#.#..#.", "...#..#..#...", "..#...#...#..", ".#...###...#.", "....#.#.#....", "......#......",
        )

        private val ICONS = mapOf(
            Icon.Flake to flake,
            Icon.Star to arrayOf(
                "......#......", ".....###.....", ".....###.....", "....#####....", "#############", ".###########.", "..#########..",
                "...#######...", "...#######...", "..#########..", "..####.####..", ".###.....###.", ".#.........#.",
            ),
            Icon.Pin to arrayOf(
                "....#####....", "...#######...", "..#########..", "..###...###..", "..##.....##..", "..##.....##..", "..###...###..",
                "..#########..", "...#######...", "....#####....", ".....###.....", ".....###.....", "......#......",
            ),
            Icon.Here to arrayOf(
                ".............", "...........##", ".........####", ".......#####.", ".....#######.", "...########..", ".##########..",
                "......#####..", "......####...", "......####...", ".......##....", ".......##....", ".............",
            ),
            Icon.Back to arrayOf(
                ".............", ".....##......", "....###......", "...###.......", "..###........", ".############", "#############",
                ".############", "..###........", "...###.......", "....###......", ".....##......", ".............",
            ),
            Icon.Cross to arrayOf(
                ".............", ".##.......##.", ".###.....###.", "..###...###..", "...###.###...", "....#####....", ".....###.....",
                "....#####....", "...###.###...", "..###...###..", ".###.....###.", ".##.......##.", ".............",
            ),
            Icon.Plus to arrayOf(
                ".............", ".....###.....", ".....###.....", ".....###.....", ".....###.....", ".###########.", ".###########.",
                ".###########.", ".....###.....", ".....###.....", ".....###.....", ".....###.....", ".............",
            ),
            Icon.Search to arrayOf(
                "...#####.....", "..#######....", ".##.....##...", "##.......##..", "##.......##..", "##.......##..", "##.......##..",
                ".##.....##...", "..#######....", "...########..", "..........##.", "...........##", "............#",
            ),
            Icon.Sun to sun,
            Icon.Moon to moon,
            Icon.Drop to drop,
            Icon.Peak to arrayOf(
                ".............", "......#......", ".....###.....", ".....#.#.....", "....#...#....", "....##.##....", "...#######...",
                "...#######...", "..#########..", "..#########..", ".###########.", "#############", ".............",
            ),
            Icon.Leaf to arrayOf(
                "......#......", ".....###.....", ".....###.....", "....#####....", "...#######...", ".....###.....", "....#####....",
                "...#######...", "..#########..", "....#####....", "..#########..", ".###########.", "......#......",
            ),
            Icon.Wind to arrayOf(
                ".............", ".....###.....", "....#...#....", "........#....", "#########..#.", "..........#.#", "............#",
                "############.", ".............", "########.....", "........#....", ".....#..#....", "......##.....",
            ),
            Icon.Horizon to arrayOf(
                "......#......", "......#......", ".#....#....#.", "..#.......#..", ".....###.....", "...#######...", "..#########..",
                "..#########..", ".............", "#############", ".............", "..#########..", ".............",
            ),
            Icon.Week to arrayOf(
                "..#.......#..", "..#.......#..", "#############", "#############", "#...........#", "#.##.##.##..#", "#.##.##.##..#",
                "#...........#", "#.##.##.....#", "#.##.##.....#", "#...........#", "#############", ".............",
            ),
        )
        private val BADGES = mapOf(
            Knob.Sun to sun,
            Knob.Moon to moon,
            Knob.Drop to drop,
            Knob.Cloud to arrayOf(
                ".............", ".............", ".....####....", "....######...", "...########..", ".##########..", "############.",
                "#############", "#############", "#############", ".###########.", ".............", ".............",
            ),
            Knob.Flake to flake,
        )
    }
}
