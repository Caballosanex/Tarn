package dev.asanchezbl.tarn.scene

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/** Splits rows of work. A platform with threads can hand in its own; without one the work just runs in place. */
fun interface Crew {
    fun rows(count: Int, work: (from: Int, until: Int) -> Unit)

    companion object { val Solo = Crew { n, work -> work(0, n) } }
}

/**
 * Paints the lake in tones, then dithers to four inks.
 *
 * The scene is authored on a 276x284 card and anchored to the bottom edge. A wider card mirrors the outermost
 * trees and reeds, a taller one gets more sky, so the composition never stretches. [ox] and [oy] say where the
 * painted card's corner sits; the defaults centre it and rest it on the bottom.
 *
 * On a low, wide card the top of the painting is cut off. The sky above the horizon is then squeezed into what is left
 * of it, so the sun still climbs and falls in full view, while everything on the ground keeps its shape.
 *
 * Whatever does not move (gradient, glow, land) is kept between frames until the light or the weather changes.
 */
class SceneRenderer(
    val width: Int, val height: Int,
    val ox: Int = (width - ART_W) / 2, val oy: Int = height - ART_H,
    private val crew: Crew = Crew.Solo,
) {
    private val rows = minOf(SHORE + oy + 1, height)

    /** How much of its height the sky keeps. 1 unless the top is cut off. */
    private val squeeze = ((HORIZON - LOWEST + oy) / (HORIZON - NOON)).coerceIn(0.4f, 1f)

    /** The row of the whole sky that shows at row [y] of the card, and the other way round. */
    private fun whole(y: Float) = if (squeeze == 1f || y >= HORIZON) y else HORIZON - (HORIZON - y) / squeeze
    private fun squeezed(y: Float) = if (squeeze == 1f || y >= HORIZON) y else HORIZON - (HORIZON - y) * squeeze
    private val tone = FloatArray(width * height)

    /** With a lot of sky above the card, the gradient keeps deepening and thin high cloud appears. */
    private val tall = oy > 60

    private val calmSky = FloatArray(width * rows)
    private val land = FloatArray(width * rows)

    /** 0 is open sky, up to 1 is far land and how solid it is, 2 is the near shore. */
    private val solid = FloatArray(width * rows)
    private var keyRef = Float.NaN
    private var keyAir: Air? = null
    private var keyPhase = 0f
    private var keyLabel = 0

    /** Palette index per pixel, 0 to 3. The HUD draws on top of this. */
    val index = ByteArray(width * height)

    /** Width of the text block in the top left corner. The sun's glow backs off around it. */
    var labelWidth = 64

    /** Lowest row the text block reaches. */
    var labelFloor = 46

    /** Rows the near bank and its reeds have risen in front of the lake. */
    var lift = 0

    /** Lettering the sun and the moon should not stand behind, and the column where the numerals begin. */
    var keep: List<Keep> = emptyList()
    var numeralsLeft = width.toFloat()
    private var keyKeep: List<Keep> = emptyList()

    /** Moves a light at [x], [y] to the right until the lettering is clear, or halfway to the numerals when they are close. */
    private fun beside(x: Float, y: Float, r: Float): Float {
        if (keep.isEmpty()) return x
        var at = x + ox
        // a line may cut into the edge of it, as long as the letters stay clear
        for (k in keep) if (y + oy + r - 9f > k.top && y + oy - r + 9f < k.bottom) at = maxOf(at, minOf(k.right + r + 4f, (k.right + numeralsLeft) / 2f))
        return at - ox
    }

    /**
     * Keeps the sun and the moon in the valley between the mountain and the cottage, where they still rise and fall with
     * the hour. For a watch face, whose time takes up the sky above.
     */
    var valley = false
    private fun sunk(y: Float) = 100f + (y - NOON) / (HORIZON - NOON) * 28f
    private fun between(x: Float, y: Float, r: Float) = 146f + (x - 12f) / 172f * 26f

    /**
     * How many seconds of [draw]'s time make a round, after which every wave, drop and flake is back where it was. For a
     * film that repeats. 0 lets time run on. What moves slower than one round stands still.
     */
    var loop = 0f

    /** An angle that grows by [speed] a second, or by whatever comes closest to it and fits the round. */
    private fun turn(speed: Float, t: Float) = turn(speed, t, loop)

    /** How often something that happens [rate] times a second fits into the round. */
    private fun rounds(rate: Float) = maxOf((rate * loop).roundToInt(), 1)

    /** Noise that moves has no round of its own, so each one fades into the next. The spread is kept while they mix. */
    private fun fade(now: Float, before: Float, t: Float): Float {
        val k = clamp01(t / loop)
        return 0.5f + (mix(now, before, k) - 0.5f) / sqrt(k * k + (1f - k) * (1f - k))
    }

    /** Turn off to leave the near bank out, for a page that moves it on its own with [Reeds]. */
    var foreground = true
    private val near = Reeds(width, ox)

    fun draw(ref: Float, air: Air, moonPhase: Float, time: Float) {
        val look = Mood.look(ref, air)
        val light = if (valley) Lights.at(ref, moonPhase, ::sunk, ::between) else Lights.at(ref, moonPhase, ::squeezed, ::beside)
        val shut = look.deck
        val label = labelWidth * 1000 + labelFloor
        val fresh = ref != keyRef || air != keyAir || moonPhase != keyPhase || label != keyLabel || keep != keyKeep
        if (fresh) {
            keyRef = ref; keyAir = air; keyPhase = moonPhase; keyLabel = label; keyKeep = keep
            glow(look)
            crew.rows(rows) { a, b -> gradient(look, light, a, b) }
            solid.fill(0f)
            mountain(look, shut)
            hill(look)
            shore(look)
        }
        sky(look, air, time, fresh)
        if (look.stars > 0f) stars(look.stars * (1f - shut), time)
        if (light.moonUp > 0f) moon(light, light.moonUp * clamp01(1.15f - shut * 1.5f - air.fog))
        if (light.sunUp) disc(light.sunX, light.sunY, light.sunR, clamp01(1.3f - shut * 1.45f - air.fog * 0.8f - air.snow))
        clouds(look, air, ref, time)
        if (look.birds > 0.35f && air.rain < 0.1f && shut < 0.5f) birds(ref, time)
        crew.rows(rows, ::settle)
        if (air.thunder) bolt(time)
        if (look.smoke > 0.05f) smoke(look.smoke, air.wind, time)
        val wet = minOf(WATER_END - SHORE - 1, height - oy - SHORE - 1)
        if (wet > 0) crew.rows(wet) { a, b -> water(look, light, air, time, a, b) }
        dock(look)
        crew.rows(height, ::quantise)
        if (air.rain > 0.02f) rain(air.rain, air.wind, time)
        if (air.snow > 0.02f) snow(air.snow, time)
        if (foreground) near.draw(air.wind, time, index, height, oy - lift, loop)
    }

    // ---------------------------------------------------------------- sky

    /** The storm ceiling is soft, so it is sampled every fourth column and second row and interpolated. */
    private val dw = width / 4 + 2
    private val dh = rows / 2 + 2
    private val ceiling = FloatArray(dw * dh)

    /** The same without the brighter gaps, which are added when the light is known. */
    private val billows = FloatArray(dw * dh)
    private val gaps = FloatArray(dw * dh)
    private var ceilingAge = Float.NaN
    private var ceilingRow = 0

    /** Noise that belongs to a spot on the canvas and never changes: the pale band of the night sky, and high cloud. */
    private val band: FloatArray by lazy { FloatArray(width * rows) { Noise.fbm((it % width - ox) * 0.021f + 9f, (it / width - oy) * 0.034f + 3f) - 0.42f } }
    private val tails: FloatArray by lazy {
        val low = minOf(rows, oy + 27)
        FloatArray(width * low) {
            val x = it % width - ox
            val y = it / width - oy
            val n = Noise.fbm(x * 0.0135f + y * 0.012f + 4f, y * 0.075f - x * 0.006f + 11f)
            ramp(0.5f, 0.78f, n) * (0.55f + 0.6f * Noise.at(x * 0.21f - y * 0.1f, y * 0.9f))
        }
    }

    // The glow only depends on the distance to the light, so its curves are drawn once per moment and looked up per pixel.
    private val glowPull = FloatArray(GLOW)
    private val glowKeep = FloatArray(GLOW)
    private val glowRim = FloatArray(GLOW)
    private var glowFar = 0f

    private fun glow(l: Look) {
        glowFar = 0f
        if (l.halo <= 0f) return
        for (q in 0 until GLOW) {
            val dd = q / GLOW_STEP
            val wide = dd / (l.haloReach * 1.5f)
            val k = l.halo * mix(exp(-dd / l.haloReach), exp(-wide * wide), l.haloWide)
            glowPull[q] = k
            glowKeep[q] = exp(-k)
            glowRim[q] = 0.42f * exp(-dd / 2.6f) * l.haloWide
            if (k > 0.00004f) glowFar = dd
        }
    }

    private fun gradient(l: Look, s: Lights, from: Int, until: Int) {
        val far = glowFar + s.glowR
        for (j in from until until) {
            val y = j - oy
            var base = mix(l.top, l.low, ramp(l.from, l.to, whole(y.toFloat())))
            val up = if (tall && y < 0) clamp01(-y / 130f) else 0f
            if (up > 0f) base = mix(base, base * 0.46f, up * (1f - 0.35f * up))
            val wisp = if (tall) 0.95f * ramp(26f, -14f, y.toFloat()) * (1f - l.stars) * (1f - l.deck) * ramp(0.7f, 1f, l.top) else 0f
            val pale = if (l.stars > 0.5f) 0.95f * ramp(30f, 66f, y.toFloat()) * (1f - ramp(84f, 104f, y.toFloat())) * l.stars else 0f
            // lettering that carries its own shadow can stand in the glow
            val beside = j < labelFloor && keep.isEmpty()
            val above = if (beside) 1f - ramp(labelFloor - 18f, labelFloor.toFloat(), j.toFloat()) else 0f
            val dy = y - s.glowY
            val row = j * width
            for (i in 0 until width) {
                var v = base
                val dx = i - ox - s.glowX
                val square = dx * dx + dy * dy
                if (square < far * far && glowFar > 0f) {
                    val dd = maxOf(sqrt(square) - s.glowR, 0f) * GLOW_STEP
                    val q = dd.toInt()
                    if (q < GLOW - 1) {
                        val f = dd - q
                        // the glow backs off around the lettering
                        val keep = if (beside && i < labelWidth + 38) exp(-mix(glowPull[q], glowPull[q + 1], f) * (1f - (1f - ramp(0f, 12f, i - labelWidth - 26f)) * above))
                        else mix(glowKeep[q], glowKeep[q + 1], f)
                        v = l.haloCap - (l.haloCap - v) * keep + mix(glowRim[q], glowRim[q + 1], f)
                    }
                }
                if (pale > 0f) v += band[row + i] * pale
                if (wisp > 0f) v += tails[row + i] * wisp
                calmSky[row + i] = v
            }
        }
    }

    private fun sky(l: Look, air: Air, t: Float, fresh: Boolean) {
        val flash = if (air.thunder) flash(t) else 0f
        if (l.deck <= 0f && flash <= 0f) { calmSky.copyInto(tone); return }
        if (l.deck > 0f) lid(l, t, fresh)
        crew.rows(rows) { from, until ->
            for (j in from until until) {
                val y = (j - oy).toFloat()
                val lid = l.deckTone * (1f - 0.45f * ramp(80f, 110f, y))
                val lit = if (flash > 0f) flash * (0.45f + 0.5f * ramp(10f, 90f, y)) else 0f
                for (i in 0 until width) {
                    val p = j * width + i
                    var v = calmSky[p]
                    if (l.deck > 0f) v = mix(v, ceilingAt(i, j) + lid, l.deck)
                    tone[p] = v + lit
                }
            }
        }
    }

    /** The ceiling drifts less than a pixel a second. A few of its rows are looked at anew in each frame, all of them four times a second. */
    private fun lid(l: Look, t: Float, fresh: Boolean) {
        val since = abs(t - ceilingAge)
        val all = !(since < 0.5f) || (t == 0f && ceilingAge != 0f)
        val count = if (all) dh else minOf(dh, (dh * since * 4f + 0.999f).toInt())
        if (count > 0) {
            val first = if (all) 0 else ceilingRow
            crew.rows(count) { a, b ->
                for (q in a until b) { val r = (first + q) % dh; for (c in 0 until dw) deck(c, r, t) }
            }
            ceilingRow = (first + count) % dh
            ceilingAge = t
        }
        if (count > 0 || fresh) {
            val gap = clamp01(1f - l.deckTone * 1.5f)
            for (p in ceiling.indices) ceiling[p] = maxOf(billows[p] + gap * gaps[p], 0.05f)
        }
    }

    private fun ceilingAt(i: Int, j: Int): Float {
        val p = (j shr 1) * dw + (i shr 2)
        val u = (i and 3) * 0.25f
        val v = (j and 1) * 0.5f
        return mix(mix(ceiling[p], ceiling[p + 1], u), mix(ceiling[p + dw], ceiling[p + dw + 1], u), v)
    }

    /** The storm ceiling: rolling billows on top, a torn lighter edge, then rain haze with brighter gaps. */
    private fun deck(c: Int, r: Int, t: Float) {
        val x = c * 4 - ox
        val fy = whole((r * 2 - oy).toFloat())
        val y = fy.toInt()
        val drift = if (loop > 0f) 0f else t * 0.012f
        val warp = Noise.at(x * 0.018f + 3f + drift, y * 0.03f) * 1.3f
        val n = Noise.fbm(x * 0.017f + warp * 0.8f + drift, y * 0.052f + warp)
        val mass = Noise.at(x * 0.0125f + 7.3f + drift, y * 0.036f + 2.1f) - 0.5f
        val rim = 1f - abs(2f * Noise.fbm(x * 0.013f + 40f + drift * 1.4f, y * 0.045f + warp * 0.9f) - 0.98f) * 3.6f
        val base = when {
            fy < 20f -> mix(0.24f, 0.5f, clamp01(fy / 20f))
            fy < 60f -> mix(0.5f, 0.86f, (fy - 20f) / 40f)
            fy < 76f -> mix(0.86f, 1.12f, (fy - 60f) / 16f)
            fy < 92f -> mix(1.12f, 1.56f, (fy - 76f) / 16f)
            else -> 1.56f
        }
        val upper = 1f - ramp(72f, 92f, fy)
        var banks = 0f
        for (k in 0..2) {
            val edge = BANKS[k] + (Noise.fbm(x * 0.021f + k * 13.7f + drift * (1f + k * 0.35f), k * 5f) - 0.5f) * 46f
            val s = fy - edge
            if (s > -5f) banks += exp(-(s * s) / 5f) * 0.2f
            if (s > 0f) banks -= exp(-s / 15f) * 0.42f * (1f - exp(-s / 2f))
        }
        billows[r * dw + c] = base + mass * 0.62f * upper + (n - 0.5f) * mix(0.3f, 1.45f, upper) + maxOf(rim, 0f) * 0.14f * upper * ramp(12f, 40f, fy) + banks * upper
        gaps[r * dw + c] = 0.42f * blob(x, y, 14f + sin(turn(0.05f, t)) * 6f, 104f, 40f, 20f) +
            0.40f * blob(x, y, 137f + sin(turn(0.04f, t)) * 8f, 97f, 22f, 14f) + 0.16f * blob(x, y, 250f, 90f, 34f, 8f)
    }

    private fun blob(x: Int, y: Int, cx: Float, cy: Float, rx: Float, ry: Float): Float {
        val dx = (x - cx) / rx
        val dy = (y - cy) / ry
        return exp(-(dx * dx + dy * dy))
    }

    private fun stars(amount: Float, t: Float) {
        val s = SceneArt.STARS
        for (k in 0 until s.length / 5) {
            val x = Packed.six(s, k * 5) * 64 + Packed.six(s, k * 5 + 1)
            val y = Packed.six(s, k * 5 + 2) * 64 + Packed.six(s, k * 5 + 3)
            val kind = Packed.six(s, k * 5 + 4)
            val h = Noise.hash(k, 77)
            if (h > amount * 1.4f) continue
            val dim = sin(turn(0.8f + h * 1.7f, t) + h * 40f) > 0.93f
            star(x, y, kind, dim)
            // the outer columns of a wide card, and the taller sky, reuse the same field
            if (ox > 0 && x < ox) star(-x - 1, y, minOf(kind, 1), dim)
            if (ox > 0 && x >= ART_W - ox) star(2 * ART_W - 1 - x, y, minOf(kind, 1), dim)
            if (oy > 0 && y < oy) star(ART_W - x, -y - 1, minOf(kind, 1), dim)
        }
        if (tall) for (k in 0 until width * oy / 260) {
            // the painted field leaves room for lettering, so the sky above it needs stars of its own
            val h = Noise.hash(k, 79)
            if (h > amount * 1.4f) continue
            val y = 24f - Noise.hash(k, 80) * (oy + 24f)
            star((Noise.hash(k, 81) * width).toInt() - ox, y.toInt(), if (h < 0.14f) 1 else 0, sin(turn(0.8f + h * 1.7f, t) + h * 40f) > 0.93f)
        }
        for ((x, y) in SPARKLES) if (amount > 0.4f) star(x, y, 2, false)
    }

    private fun star(x: Int, y: Int, kind: Int, dim: Boolean) {
        // keep the sky behind the lettering empty
        if (x + ox < labelWidth + 26 && y + oy in 12..labelFloor) return
        if (kind == 0) { set(x, y, if (dim) 1f else 2f); return }
        set(x, y, if (dim) 2f else 3f)
        if (kind == 2) { set(x - 1, y, 2.2f); set(x + 1, y, 2.2f); set(x, y - 1, 2.2f); set(x, y + 1, 2.2f) }
    }

    private fun disc(cx: Float, cy: Float, r: Float, a: Float) {
        if (a <= 0f) return
        val r2 = (r + 0.15f) * (r + 0.15f)
        for (y in floor(cy - r).toInt() - 1..floor(cy + r).toInt() + 1) for (x in floor(cx - r).toInt() - 1..floor(cx + r).toInt() + 1) {
            val dx = x - cx
            val dy = y - cy
            if (dx * dx + dy * dy <= r2 && a > Dither.at(x, y)) set(x, y, 3f)
        }
    }

    private fun moon(s: Lights, a: Float) {
        if (a <= 0f) return
        val r = MOON_R
        val r2 = (r + 0.15f) * (r + 0.15f)
        // terminator: +1 is full, -1 is new
        val k = -kotlin.math.cos(s.phase * 2f * kotlin.math.PI.toFloat())
        val waxing = s.phase < 0.5f
        for (dy in -16..16) for (dx in -16..16) {
            if (dx * dx + dy * dy > r2) continue
            val x = floor(s.moonX + dx + 0.5f).toInt()
            val y = floor(s.moonY + dy + 0.5f).toInt()
            if (a <= Dither.at(x, y)) continue
            val half = sqrt(maxOf(r * r - dy * dy, 0f))
            val lit = if (waxing) dx >= -half * k - 0.5f else dx <= half * k + 0.5f
            if (!lit) { add(x, y, 0.22f); continue }
            val sea = ell(dx, dy, -5.4f, -4f, 4.3f, 4.9f) || ell(dx, dy, 0.6f, -6.8f, 5f, 2.3f) || ell(dx, dy, 5.4f, 3.4f, 3.7f, 3.6f) ||
                ell(dx, dy, 9.4f, -2.6f, 1.7f, 1.7f) || ell(dx, dy, -3.2f, 7.4f, 2.1f, 2.1f)
            set(x, y, if (sea) 2f else 3f)
        }
    }

    private fun ell(x: Int, y: Int, cx: Float, cy: Float, rx: Float, ry: Float): Boolean {
        val a = (x - cx) / rx
        val b = (y - cy) / ry
        return a * a + b * b <= 1f
    }

    private fun clouds(l: Look, air: Air, ref: Float, t: Float) {
        val sway = sin(turn(0.09f, t)) * 1.6f
        if (l.day > 0.02f) {
            // more cloud cover brings in more of the set; the long bank on the right always stays
            val some = ramp(0.05f, 0.22f, air.cover)
            val d = (ref - 12f) * 5.6f + sway
            cloud(CLOUD_A, -20f + d * 1.8f, 86, l.day * some, l.dayLit, l.dayShade, 1, l.day < 0.7f)
            cloud(CLOUD_B, 109f + d * 0.72f, 81, l.day * ramp(0f, 0.12f, air.cover), l.dayLit, l.dayShade, 2, l.day < 0.7f)
            cloud(CLOUD_C, 156f + d, 97, l.day, l.dayLit, l.dayShade, 3, l.day < 0.7f)
        }
        if (l.eve > 0.02f) {
            val d = (ref - 19f) * 5f + sway
            cloud(CLOUD_E0, -10f + d, 81, l.eve, l.eveLit, l.eveShade, 4, false)
            cloud(CLOUD_E3, 203f + d * 0.4f, 97, l.eve, l.eveLit, l.eveShade, 5, false)
            cloud(CLOUD_E2, 117f + d * 0.5f, 79, l.eve, l.eveLit, l.eveShade, 6, false)
            cloud(CLOUD_E1, 49f + d, 85, l.eve, l.eveLit, l.eveShade, 7, false)
            streak(120 + (d * 0.5f).toInt(), 82, 60, l.eve, 11)
            streak(44 + d.toInt(), 89, 26, l.eve, 12)
            streak(-6 + d.toInt(), 86, 22, l.eve, 13)
            streak(203 + (d * 0.4f).toInt(), 101, 22, l.eve * 0.7f, 14)
        }
    }

    /** A cloud's own shading, kept until the light on it changes. It drifts as a whole. */
    private class Puff(crown: IntArray, val base: Int) {
        val top = crown.min()
        val wide = crown.size
        val tones = FloatArray(wide * (base + 6 - top))
        val cover = FloatArray(tones.size)

        /** The billows inside it, and the ragged foot, which do not depend on the light. */
        val puffs = FloatArray(tones.size)
        val wisps = FloatArray(tones.size)
        val foot = FloatArray(wide)
        var amount = -1f
        var lit = 0f
        var shade = 0f
        var thin = false
    }

    private val puffs = arrayOfNulls<Puff>(8)

    private fun grow(p: Puff, crown: IntArray, seed: Int) {
        for (k in crown.indices) {
            val edge = minOf(k, crown.size - 1 - k)
            p.foot[k] = p.base + (Noise.at(k * 0.23f, seed * 9f) * 3f - 1.5f) - if (edge < 5) (5 - edge) * 0.6f else 0f
            for (y in crown[k]..p.base + 5) {
                val at = (y - p.top) * p.wide + k
                val crest = 1f - ramp(0f, 5f, (y - crown[k]).toFloat())
                val depth = (y - crown[k]) / maxOf(p.foot[k] - crown[k], 4f)
                p.puffs[at] = clamp01(depth * 0.95f + (Noise.fbm(k * 0.16f + seed * 7f, y * 0.24f) - 0.46f) * 1.5f - crest * 0.3f)
                p.wisps[at] = 0.55f + 0.9f * Noise.at(k * 0.11f + seed, y * 0.2f)
            }
        }
    }

    private fun shape(p: Puff, crown: IntArray) {
        for (k in crown.indices) {
            val b = p.foot[k]
            for (y in crown[k]..p.base + 5) {
                val at = (y - p.top) * p.wide + k
                val a = p.amount * (1f - ramp(b - 3f, b + 5f, y.toFloat()))
                if (p.thin) { p.cover[at] = a * p.wisps[at]; p.tones[at] = p.lit; continue }
                p.tones[at] = p.lit - p.shade * p.puffs[at]
                p.cover[at] = if (y < b - 3f && p.amount > 0.98f) 2f else a
            }
        }
    }

    private fun cloud(crown: IntArray, x0: Float, base: Int, amount: Float, lit: Float, shade: Float, seed: Int, thin: Boolean) {
        if (amount <= 0.02f) return
        val puff = puffs[seed] ?: Puff(crown, base).also { puffs[seed] = it; grow(it, crown, seed) }
        if (puff.amount != amount || puff.lit != lit || puff.shade != shade || puff.thin != thin) {
            puff.amount = amount; puff.lit = lit; puff.shade = shade; puff.thin = thin
            shape(puff, crown)
        }
        val left = floor(x0 + 0.5f).toInt()
        for (k in crown.indices) {
            val x = left + k
            if (x < -ox || x >= width - ox) continue
            for (y in crown[k]..base + 5) {
                val at = (y - puff.top) * puff.wide + k
                val a = puff.cover[at]
                val v = puff.tones[at]
                if (thin) { if (a > Dither.at(x, y)) set(x, y, v); continue }
                set(x, y, if (a >= 2f) v else mix(maxOf(get(x, y), minOf(1.95f, v)), v, a))
            }
        }
    }

    /** Thin dark strata under the evening clouds. */
    private fun streak(x0: Int, y0: Int, len: Int, amount: Float, seed: Int) {
        for (k in 0 until len) for (r in 0..2) {
            val a = amount * 0.75f * clamp01(minOf(k, len - k) / 8f) * (if (r == 1) 1f else 0.62f)
            if (Noise.at(k * 0.21f + seed * 5f, r * 1.7f) * 0.55f + 0.36f > 1f - a * 0.78f) add(x0 + k, y0 + r, -0.62f)
        }
    }

    private fun birds(ref: Float, t: Float) {
        val morning = ref < 12f
        val bx = if (morning) 118f else 238f
        val by = if (morning) 68f else 66f
        for (k in 0 until 4) {
            val along = if (loop > 0f) 3f * sin(turn(1f, t)) else t * 1.3f % 40f
            val x = floor(bx + BIRDS[k * 2] + along).toInt()
            val y = floor(by + BIRDS[k * 2 + 1] + sin(turn(0.7f, t) + k) * 1.2f).toInt()
            val flap = if (t == 0f) k % 2 == 0 else sin(turn(6f, t) + k * 1.9f) > -0.2f
            if (flap) {
                for (d in 2..5) set(x + d, y, 0f)
                set(x + 1, y + 1, 0f); set(x + 6, y + 1, 0f); set(x + 7, y + 1, 0f); set(x, y + 2, 0f); set(x + 8, y + 2, 0f)
            } else {
                set(x + 3, y + 2, 0f); set(x + 4, y + 2, 0f); set(x + 2, y + 1, 0f); set(x + 5, y + 1, 0f); set(x + 1, y, 0f); set(x + 6, y, 0f)
                set(x, y - 1, 0f); set(x + 7, y - 1, 0f)
            }
        }
    }

    /** Lightning brightness. A still frame (time 0) keeps the bolt visible. */
    private fun flash(t: Float): Float {
        if (t == 0f) return 0.42f
        val p = t % if (loop > 0f) loop else 6.5f
        return if (p < 0.12f) 1f else if (p < 0.2f) 0.35f else if (p < 0.75f) 0.9f * (1f - (p - 0.2f) / 0.55f) else 0f
    }

    private fun bolt(t: Float) {
        if (flash(t) < 0.3f) return
        var k = 0
        while (k < BOLT.size) {
            line(BOLT[k], BOLT[k + 1], BOLT[k + 2], BOLT[k + 3], BOLT[k + 4])
            k += 5
        }
    }

    private fun line(x0: Int, y0: Int, x1: Int, y1: Int, w: Int) {
        val n = maxOf(abs(x1 - x0), abs(y1 - y0))
        for (s in 0..n) {
            val x = x0 + (x1 - x0) * s / n
            val y = y0 + (y1 - y0) * s / n
            val ww = if (w > 2) w - (w - 2) * s / n else w
            for (d in 0 until ww) if (open(x + d, y)) set(x + d, y, 3f)
        }
    }

    // ---------------------------------------------------------------- land

    private fun mountain(l: Look, shut: Float) {
        // a small snowfield far off on the left
        for (x in 11..37) {
            val c = (x - 25f) / 12f
            for (y in (115.8f + c * c * 5f + Noise.hash(x, 5) * 0.9f).toInt()..124) place(x, y, mix(l.rock, maxOf(l.left, l.rock), 0.9f) - 0.1f, 1f)
        }
        for (x in 37..177) for (y in PEAK[x]..135) {
            val c = (y - RELIEF_Y) * RELIEF_W + x - RELIEF_X
            var v = mix(l.rock, l.haze, ramp(82f, 130f, y.toFloat()))
            if (x > 118) v -= (l.haze - l.rock) * 0.5f * ramp(108f, 124f, y.toFloat()) * ramp(114f, 134f, x.toFloat())
            if (c in LEFT.indices && x < RELIEF_X + RELIEF_W) {
                v += LEFT[c] / 7f * maxOf(l.left - v, 0f) * (if (x > 106) l.flank else 1f) + RIGHT[c] / 7f * maxOf(l.right - v, 0f) - SHADE[c] / 7f * l.shade
            }
            if (l.mist > 0f) v = mix(v, 1.98f, clamp01(l.mist) * 0.8f * blob(x, y, 92f, 124f, 30f, 6f))
            if (l.mist > 1f) v = mix(v, 2f, (l.mist - 1f) * 1.6f)
            // in bad weather the summit dissolves into the ceiling
            place(x, y, v, 1f - shut * 0.6f * (1f - ramp(60f, 80f, y.toFloat())))
        }
    }

    /** The texture of the far hill and of the woods along the shore. */
    private val grain: FloatArray by lazy { FloatArray(width * rows) { Noise.at((it % width - ox) * 0.11f, (it / width - oy) * 0.16f) - 0.5f } }
    private val leaves: FloatArray by lazy { FloatArray(width * rows) { Noise.at((it % width - ox) * 0.46f, (it / width - oy) * 0.52f) - 0.5f } }

    private fun hill(l: Look) {
        for (i in 0 until width) {
            val x = i - ox
            if (x < 160) continue
            val top = HILL[fold(x)]
            for (y in maxOf(top, -oy)..minOf(136, rows - 1 - oy)) {
                var v = l.hill * (1.06f - 0.12f * ramp(94f, 124f, y.toFloat()))
                v += grain[(y + oy) * width + i] * 0.14f
                if (l.mist > 1f) v = mix(v, 2f, (l.mist - 1f) * 1.2f)
                place(x, y, v, 1f)
            }
        }
    }

    /** Lays the land over the sky. */
    private fun settle(from: Int, until: Int) {
        for (p in from * width until until * width) {
            val a = solid[p]
            if (a >= 1f) tone[p] = land[p] else if (a > 0f) tone[p] = mix(tone[p], land[p], a)
        }
    }

    private fun smoke(amount: Float, wind: Float, t: Float) {
        // It leans the way it did in the film in a light breeze, and lies down in a gale.
        val blow = (wind / Air.BREEZE).coerceIn(-3.4f, 3.4f)
        for (y in 86..110) {
            val up = (110 - y) / 24f
            val cx = 209f + up * 12f * blow + sin(y * 0.42f - turn(1.1f, t)) * (0.8f + up * 2f)
            val w = 1.3f + up * 4.6f
            for (x in floor(cx - w).toInt()..floor(cx + w).toInt()) {
                val d = abs(x - cx) / w
                var n = Noise.at(x * 0.34f - t * 0.2f, y * 0.3f + t * 0.9f)
                if (loop > 0f) n = fade(n, Noise.at(x * 0.34f - (t - loop) * 0.2f, y * 0.3f + (t - loop) * 0.9f), t)
                if (open(x, y)) add(x, y, amount * (1f - d * d) * (0.35f + n * 0.85f) * (1f - up * 0.45f))
            }
        }
    }

    private fun shore(l: Look) {
        val fogTone = if (l.mist > 1f) 1.9f else 1.52f
        for (i in 0 until width) {
            val x = i - ox
            val fx = fold(x)
            for (y in maxOf(minOf(TREELINE[fx], 82), -oy)..minOf(SHORE, rows - 1 - oy)) {
                val fog = clamp01(l.mist) * 0.78f * ramp(121f, 135f, y.toFloat()) * (1f - 0.3f * ramp(136f, 141f, y.toFloat()))
                val needle = if (y in 82..139) TREES[(y - 82) * ART_W + fx] else 0
                var v: Float
                if (needle > 0) {
                    v = maxOf(needle * 0.02f + (l.trees - 1f) * 0.3f, 0.02f)
                } else if (y >= TREELINE[fx] && y < 140) {
                    val lean = 1f - 0.12f * ramp(60f, 150f, x.toFloat())
                    v = l.woods * lean * (1.12f - 0.12f * ramp(118f, 128f, y.toFloat()) - 0.24f * ramp(132f, 140f, y.toFloat()))
                    v += leaves[(y + oy) * width + i] * 0.36f
                } else if (y == 140) {
                    v = 0.4f + l.woods * 0.55f
                } else if (y == SHORE) {
                    v = if (l.mist > 0.5f) 0.46f else 0.1f + l.woods * 0.1f
                } else continue
                if (fog > 0f && y < 141) v = mix(v, fogTone, fog)
                if (l.mist > 1f) v = mix(v, 1.95f, (l.mist - 1f) * 0.9f)
                place(x, y, v, 2f)
            }
        }
        cottage(l)
    }

    private fun cottage(l: Look) {
        for (r in Cottage.rows.indices) {
            val y = Cottage.Y + r
            val row = Cottage.rows[r]
            for (k in row.indices) {
                val lit = l.lamp > 0.5f
                val v = when (val c = row[k]) {
                    '.' -> continue
                    '#' -> 0f
                    'G' -> l.wall
                    'g' -> l.wall - 0.25f
                    'S' -> l.side
                    's' -> l.side - 0.42f
                    'P' -> if (lit) 3f else 0.42f
                    'C' -> if (lit) minOf(l.side, 1.6f) * 0.8f else 1.85f
                    'D' -> 0.5f * minOf(1f, l.roof)
                    'K' -> if (l.wall > 2f || lit) 3f else 1f
                    'c' -> 1f * minOf(l.roof, 1.2f)
                    't' -> 0.42f
                    else -> {
                        val board = (c - '0') / 10f + if (c == '9') 0.06f else 0f
                        if (l.roof > 1.3f) minOf(2.75f, board * 0.4f + l.roof * 0.86f) else board * l.roof
                    }
                }
                place(Cottage.X + k, y, v, 2f)
            }
        }
    }

    private fun dock(l: Look) {
        for (x in 148..180) {
            val plank = if ((x - 150) % 7 < 2) 2.05f else 1.35f
            set(x, 142, plank * mix(0.5f, 1f, clamp01(l.wall / 2.6f)))
            set(x, 143, 0f)
        }
        var x = 149
        while (x <= 177) { for (y in 144..147) set(x, y, 0.1f); x += 7 }
        val rim = if (l.deck > 0.5f && l.wall > 2f) 2.2f else if (l.wall > 2f) 3f else if (l.glitter > 0.5f && l.stars < 0.7f) 2.75f else 1.3f
        for (r in Cottage.boat.indices) {
            val row = Cottage.boat[r]
            for (k in row.indices) {
                val v = when (row[k]) { 'L' -> rim; 'M' -> rim * 0.5f; '#' -> 0.05f; else -> continue }
                set(Cottage.BOAT_X + k, Cottage.BOAT_Y + r, v)
            }
        }
    }

    // ---------------------------------------------------------------- water

    private val long = Array(WATER_END - SHORE) { Strand() }
    private val short = Array(WATER_END - SHORE) { Strand() }
    private val longBefore = Array(WATER_END - SHORE) { Strand() }
    private val shortBefore = Array(WATER_END - SHORE) { Strand() }

    private fun water(l: Look, s: Lights, air: Air, t: Float, from: Int, until: Int) {
        val calm = 1f - 0.45f * air.rain
        val before = t - loop
        val rolling = turn(1f, t)
        val shiver = turn(0.9f, t)
        val glide = turn(1.6f, t)
        for (row in from until until) {
            val y = SHORE + 1 + row
            val j = y + oy
            if (j < 0) continue
            val d = y - 141.5f
            val src = minOf(141f - d * 1.5f, 138.6f)
            val sway = (0.35f + d * 0.055f) * calm
            val streak = Noise.hash(y, 9) * 90f
            var push = Noise.at(y * 1.7f, t * 0.55f)
            var tilt = Noise.at(y * 0.55f, 3f + t * 0.8f)
            if (loop > 0f) {
                push = fade(push, Noise.at(y * 1.7f, before * 0.55f), t)
                tilt = fade(tilt, Noise.at(y * 0.55f, 3f + before * 0.8f), t)
            }
            val rowShift = (push - 0.5f) * 3.6f * sway + sin(d * 1.17f + turn(1.3f, t)) * sway * 0.9f
            val dim = l.water * (1f - 0.44f * ramp(44f, 72f, d))
            val span = 3.6f + d * 0.34f
            val phase = 125.7f * ln(1f + 0.0227f * d)
            val lean = (tilt - 0.5f) * 5f
            val sj = (src + oy)
            val s0 = floor(sj).toInt().coerceIn(0, rows - 2)
            val sf = clamp01(sj - s0)
            val swell = long[row].start(0.045f, t * 0.06f, y * 0.62f + t * 0.22f)
            val chop = short[row].start(0.062f, streak + t * 0.09f, y * 1.0f)
            if (loop > 0f) {
                longBefore[row].start(0.045f, before * 0.06f, y * 0.62f + before * 0.22f)
                shortBefore[row].start(0.062f, streak + before * 0.09f, y * 1.0f)
            }
            val lap = ramp(2f, 26f, d) * calm
            // sin(x * 0.19 + a) by rotation, one multiply-add per pixel instead of a call
            var ws = sin((-ox * 0.19f + d * 0.6f + rolling).toDouble())
            var wc = kotlin.math.cos((-ox * 0.19f + d * 0.6f + rolling).toDouble())
            for (i in 0 until width) {
                val x = i - ox
                val sx = (i + rowShift + ws.toFloat() * sway * 0.6f)
                val turned = ws * WAVE_COS + wc * WAVE_SIN
                wc = wc * WAVE_COS - ws * WAVE_SIN
                ws = turned
                val si = floor(sx + 0.5f).toInt().coerceIn(0, width - 1)
                var v = mix(tone[s0 * width + si], tone[(s0 + 1) * width + si], sf)
                // brush strokes: long, low waves
                val n = (if (loop > 0f) fade(swell.at(x), longBefore[row].at(x), t) else swell.at(x)) - 0.5f
                val m = (if (loop > 0f) fade(chop.at(x), shortBefore[row].at(x), t) else chop.at(x)) - 0.5f
                v = v * dim + (n * 0.34f + m * 0.44f) * lap
                if (l.glitter > 0f && s.pathX > -90f) {
                    val dx = x - s.pathX
                    val e = 1f - abs(dx + lean) / span
                    if (e > -0.25f) {
                        val wave = sin(phase + 1.5f * sin(dx * 6.283f / (9f + d * 0.17f) + d * 0.55f + shiver) - glide)
                        val go = wave + 1.15f * e + (Noise.hash(x, y * 7 + 1) - 0.5f) * 0.07f
                        if (go > 0.52f + (1f - s.pathK * l.glitter) * 2.4f) v = 3f
                    }
                }
                tone[j * width + i] = v
            }
        }
    }

    // ---------------------------------------------------------------- finish

    private fun quantise(from: Int, until: Int) {
        for (j in from until until) {
            val y = j - oy
            val start = j * width
            if (y >= WATER_END - (if (foreground) lift else 0)) { index.fill(0, start, start + width); continue }
            val row = (y and 7) * 8
            for (i in 0 until width) {
                val v = tone[start + i]
                index[start + i] = if (v <= 0f) 0 else if (v >= 3f) 3 else {
                    val b = v.toInt()
                    (if (v - b > Dither.m[row + ((i - ox) and 7)]) b + 1 else b).toByte()
                }
            }
        }
    }

    private fun rain(amount: Float, wind: Float, t: Float) {
        val slant = (0.26f + (wind - Air.BREEZE) * 0.8f).coerceIn(-0.6f, 0.9f)
        val run = 40f * slant / 0.26f * (if (tall) 1f + oy / 150f else 1f)
        val time = t + 2.3f
        // rings first, streaks over them
        val rings = (amount * 44f).toInt()
        for (k in 0 until rings) {
            val p = (if (loop > 0f) t * rounds(0.62f) / loop else time * 0.62f) + Noise.hash(k, 301)
            var cycle = floor(p).toInt()
            val a = p - cycle
            if (loop > 0f) cycle %= rounds(0.62f)
            val rx = Noise.hash(k + cycle * 53, 302) * width - ox
            val ry = 147f + Noise.hash(k + cycle * 53, 303) * maxOf(56f - lift, 4f)
            ring(rx, ry, a, k)
        }
        val roof = if (tall) 48f - oy * 0.9f else 48f
        val drops = (amount * 215f * width / ART_W * (160f - roof) / 112f).toInt()
        for (k in 0 until drops) {
            val far = Noise.hash(k, 311) < 0.42f
            val floorY = 118f + Noise.hash(k, 312) * maxOf(84f - lift, 20f)
            val speed = if (far) 1.35f else 1.9f
            val p = (if (loop > 0f) t * rounds(speed) / loop else time * speed) + Noise.hash(k, 313) * 9f
            var cycle = floor(p).toInt()
            val f = p - cycle
            if (loop > 0f) cycle %= rounds(speed)
            val len = if (far) 5 + (Noise.hash(k, 314) * 3f).toInt() else 7 + (Noise.hash(k, 314) * 5f).toInt()
            val head = roof - 2f + f * (floorY - roof + 2f + len)
            val x0 = Noise.hash(k + cycle * 31, 315) * (width + abs(run)) - ox + minOf(run, 0f)
            for (n in 0 until len) {
                val y = floor(head - n).toInt()
                if (y < roof || y > floorY) continue
                val x = floor(x0 - (y - roof) * slant).toInt()
                ink(x, y, if (far) 2 else 3)
            }
        }
    }

    private fun ring(cx: Float, cy: Float, a: Float, seed: Int) {
        val near = (cy - 141f) / 62f
        if (a < 0.1f) {
            val w = 1 + (near * 3f).toInt()
            val x = cx.toInt()
            val y = cy.toInt()
            for (d in -w..w) ink(x + d, y, 3)
            if (a > 0.04f) { ink(x - 1, y - 1, 3); ink(x, y - 2, 3) }
            return
        }
        val rx = 2.5f + a * (6f + near * 15f)
        val ry = rx * 0.32f
        val steps = (rx * 5f).toInt() + 8
        val tone = if (a < 0.3f) 3 else 2
        for (n in 0 until steps) {
            if (a > 0.62f && Noise.hash(n + seed * 17, 331) < (a - 0.62f) * 2.2f) continue
            val q = n * 6.2832f / steps
            ink(floor(cx + kotlin.math.cos(q) * rx + 0.5f).toInt(), floor(cy + sin(q) * ry + 0.5f).toInt(), tone)
        }
    }

    private fun snow(amount: Float, t: Float) {
        val n = (amount * 190f * width / ART_W).toInt()
        var k = -1
        var flake = 0
        var mates = 1
        for (each in 0 until n) {
            // In a round a flake falls to where the next of its mates was, as few of them get all the way down in it.
            if (++flake >= mates) {
                k++; flake = 0
                if (loop > 0f) mates = maxOf((1f / ((0.07f + Noise.hash(k, 401) * 0.12f) * loop)).roundToInt(), 1)
            }
            val near = Noise.hash(k, 401)
            val p = if (loop > 0f) (t / loop + flake) / mates + Noise.hash(k, 402) * 5f else (t + 3f) * (0.07f + near * 0.12f) + Noise.hash(k, 402) * 5f
            val f = p - floor(p)
            val y = floor(-oy + f * (206f + oy)).toInt()
            val x = floor(Noise.hash(k, 403) * (width + 20) - ox - 10 + sin(turn(0.9f, t) + k) * (2f + near * 4f) - f * 14f).toInt()
            if (y > 196 - lift) continue
            ink(x, y, if (near < 0.3f) 2 else 3)
            if (near > 0.84f) { ink(x + 1, y, 3); ink(x, y + 1, 3); ink(x + 1, y + 1, 3) }
        }
    }

    // ---------------------------------------------------------------- pixels

    private fun fold(x: Int): Int = if (x < 0) minOf(-x, ART_W - 1) else if (x >= ART_W) maxOf(2 * ART_W - 2 - x, 0) else x

    private fun set(x: Int, y: Int, v: Float) {
        val i = x + ox
        val j = y + oy
        if (i in 0 until width && j in 0 until height) tone[j * width + i] = v
    }

    private fun place(x: Int, y: Int, v: Float, how: Float) {
        val i = x + ox
        val j = y + oy
        if (i in 0 until width && j in 0 until rows) { land[j * width + i] = v; solid[j * width + i] = how }
    }

    /** Nothing on the near shore covers this pixel. */
    private fun open(x: Int, y: Int): Boolean {
        val i = x + ox
        val j = y + oy
        return i in 0 until width && j in 0 until rows && solid[j * width + i] < 2f
    }

    private fun get(x: Int, y: Int): Float {
        val i = x + ox
        val j = y + oy
        return if (i in 0 until width && j in 0 until height) tone[j * width + i] else 0f
    }

    private fun add(x: Int, y: Int, v: Float) {
        val i = x + ox
        val j = y + oy
        if (i in 0 until width && j in 0 until height) tone[j * width + i] = maxOf(tone[j * width + i] + v, 0f)
    }

    private fun ink(x: Int, y: Int, v: Int) {
        val i = x + ox
        val j = y + oy
        if (i in 0 until width && j in 0 until height) index[j * width + i] = v.toByte()
    }

    companion object {
        const val ART_W = 276
        const val ART_H = 284
        const val SHORE = 141
        const val WATER_END = 214

        /** Nothing of the near bank reaches above this row. */
        const val BANK_TOP = 140

        /** Where the sky ends, how high the sun gets, and how close to the upper edge it may come. */
        private const val HORIZON = 128f
        private const val NOON = 39.5f
        private const val LOWEST = 23f
        private val WAVE_SIN = kotlin.math.sin(0.19)
        private val WAVE_COS = kotlin.math.cos(0.19)

        /** Length of the glow's curves, and how many entries make a pixel. */
        private const val GLOW = 2400
        private const val GLOW_STEP = 6f
        private const val MOON_R = 15f
        private const val RELIEF_X = 36
        private const val RELIEF_Y = 60
        private const val RELIEF_W = 142

        private val PEAK = Packed.heights(SceneArt.PEAK, 60)
        private val HILL = Packed.heights(SceneArt.HILL, 90)
        private val TREELINE = Packed.heights(SceneArt.TREELINE, 90)
        private val LEFT = Packed.threeBit(SceneArt.RELIEF_LEFT, RELIEF_W * 76)
        private val RIGHT = Packed.threeBit(SceneArt.RELIEF_RIGHT, RELIEF_W * 76)
        private val SHADE = Packed.threeBit(SceneArt.RELIEF_SHADE, RELIEF_W * 76)
        private val TREES = Packed.heights(SceneArt.TREES, 0)
        private val CLOUD_A = Packed.heights(SceneArt.CLOUD_A, 50)
        private val CLOUD_B = Packed.heights(SceneArt.CLOUD_B, 50)
        private val CLOUD_C = Packed.heights(SceneArt.CLOUD_C, 50)
        private val CLOUD_E0 = Packed.heights(SceneArt.CLOUD_E0, 50)
        private val CLOUD_E1 = Packed.heights(SceneArt.CLOUD_E1, 50)
        private val CLOUD_E2 = Packed.heights(SceneArt.CLOUD_E2, 50)
        private val CLOUD_E3 = Packed.heights(SceneArt.CLOUD_E3, 50)

        private val SPARKLES = arrayOf(150 to 50, 167 to 87, 4 to 60, 104 to 53, 125 to 28)
        private val BANKS = floatArrayOf(20f, 42f, 66f)
        private val BIRDS = floatArrayOf(-4f, -4f, 10f, 2f, -14f, 5f, 23f, 0f)

        /** x0, y0, x1, y1, thickness */
        private val BOLT = intArrayOf(
            133, 24, 118, 49, 6, 116, 49, 133, 51, 2, 129, 52, 110, 78, 5, 109, 78, 123, 80, 2,
            115, 80, 131, 105, 3, 118, 86, 106, 106, 2, 116, 47, 104, 58, 2, 115, 52, 114, 58, 1,
        )
    }
}

/** [speed] times [t], or the nearest that is a whole number of turns after [loop] seconds. */
internal fun turn(speed: Float, t: Float, loop: Float): Float =
    if (loop <= 0f) t * speed else (speed * loop / 6.2831855f).roundToInt() * 6.2831855f / loop * t

/** The bank in the foreground, with its reeds. A silhouette, so it is only ever ink. */
internal class Reeds(private val width: Int, private val ox: Int) {
    /** Draws the bank alone on [sheet], whose first row is row [SceneRenderer.BANK_TOP] of the painted card. The rest stays clear. */
    fun bank(sheet: Sheet, wind: Float, t: Float) {
        sheet.clear()
        draw(wind, t, sheet.ink, sheet.height, -SceneRenderer.BANK_TOP)
        sheet.ink.fill(0, (SceneRenderer.WATER_END - SceneRenderer.BANK_TOP) * width, sheet.height * width)
    }

    /** Draws over a picture [tall] rows high, in which row 0 of the card is row [down]. */
    fun draw(wind: Float, t: Float, into: ByteArray, tall: Int, down: Int, loop: Float = 0f) {
        val swing = turn(2.1f, t, loop)
        val gust = if (t == 0f) 0f else ((abs(wind) - 0.1f) * 4.2f).coerceIn(0f, 2.6f)
        for (y in REED_Y until WATER_END) {
            val j = y + down
            if (j !in 0 until tall) continue
            // The tips move, the bank does not.
            val bend = gust * ramp(196f, 150f, y.toFloat())
            for (i in 0 until width) {
                var x = i - ox
                if (bend > 0.3f) x -= floor(bend * (0.5f + 0.5f * sin(swing - (x shr 4) * 0.7f)) * (if (wind < 0f) -1f else 1f) + 0.5f).toInt()
                // Past the painted edge the bank carries on as solid tufts, a few columns off, so the seam does not mirror.
                val col = if (x < 0) minOf(4 - x, ART_W - 1) else if (x >= ART_W) maxOf(2 * ART_W - 6 - x, 0) else x
                val on = REEDS[(y - REED_Y) * ART_W + col] || (col != x && y >= REED_TOP[col])
                if (on) into[j * width + i] = 0
            }
        }
    }

    private companion object {
        const val ART_W = SceneRenderer.ART_W
        const val WATER_END = SceneRenderer.WATER_END
        const val REED_Y = 144
        val REEDS = Packed.oneBit(SceneArt.REEDS, ART_W * 72).let { r ->
            BooleanArray(ART_W * (WATER_END - REED_Y)) { r[it] }
        }
        /** Row of each column where the bank turns solid, ignoring gaps of a pixel or two. */
        val REED_TOP = IntArray(ART_W) { x ->
            fun on(y: Int) = y >= REED_Y && REEDS[(y - REED_Y) * ART_W + x]
            var y = WATER_END - 1
            while (y > REED_Y && (on(y - 1) || on(y - 2) || on(y - 3))) y--
            y
        }
    }
}

/** Where the sun and moon stand, as measured from the film and continued around the clock. */
internal class Lights(
    val sunX: Float, val sunY: Float, val sunR: Float, val sunUp: Boolean,
    val moonX: Float, val moonY: Float, val moonUp: Float, val phase: Float,
    val glowX: Float, val glowY: Float, val glowR: Float, val pathX: Float, val pathK: Float,
) {
    companion object {
        private val sunPath = floatArrayOf(
            5.5f, 12f, 6.25f, 22f, 7f, 32.5f, 7.8f, 46.5f, 8.4f, 55.5f, 9f, 65.5f, 9.7f, 75.5f, 11f, 94f, 12f, 107f,
            13.2f, 122f, 15f, 141f, 17.7f, 163.5f, 18.5f, 169.5f, 19f, 173.5f, 19.7f, 178.5f, 20.6f, 184f,
        )
        private val moonX = floatArrayOf(19.6f, 38f, 20.2f, 47f, 21f, 64f, 22f, 73f, 24f, 96f, 26f, 121f, 28f, 146f, 30f, 170f, 31f, 182f)
        private val moonY = floatArrayOf(19.6f, 112f, 20.2f, 97f, 21f, 73f, 22f, 65f, 24f, 52f, 26f, 50f, 28f, 62f, 30f, 96f, 31f, 124f)

        private fun table(a: FloatArray, x: Float): Float {
            if (x <= a[0]) return a[1]
            var i = 0
            while (i < a.size - 2) {
                if (x < a[i + 2]) return mix(a[i + 1], a[i + 3], (x - a[i]) / (a[i + 2] - a[i]))
                i += 2
            }
            return a[a.size - 1]
        }

        fun at(ref: Float, phase: Float, height: (Float) -> Float = { it }, aside: (Float, Float, Float) -> Float = { x, _, _ -> x }): Lights {
            val high = 39.5f + 1.86f * (ref - 13f) * (ref - 13f)
            val sr = 16f + 4f * clamp01((high - 41f) / 65f)
            val sy = height(high)
            val sx = aside(table(sunPath, ref), sy, sr)
            val day = ref in 5.5f..20.6f
            val m = if (ref < 12f) ref + 24f else ref
            val my = height(table(moonY, m))
            val mx = aside(table(moonX, m), my, 15f)
            val up = ramp(19.8f, 20.9f, m) * (1f - ramp(29f, 30.6f, m))
            val full = 1f - abs(phase - 0.5f) * 2f
            val sunLeads = ref in 5.0f..20.75f
            return Lights(
                sx, sy, sr, day, mx, my, if (m >= 19.8f && m <= 30.8f) up else 0f, phase,
                if (sunLeads) sx else mx, if (sunLeads) minOf(sy, 128f) else my, if (sunLeads) sr else 15f,
                if (sunLeads) sx else mx, if (sunLeads) 1f - ramp(20.1f, 20.7f, ref) else up * (0.45f + 0.55f * ramp(0.1f, 0.7f, full)),
            )
        }
    }
}
