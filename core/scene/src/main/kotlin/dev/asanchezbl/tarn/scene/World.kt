package dev.asanchezbl.tarn.scene

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.hypot

/** Places in the painting. Each one is where a kind of weather shows itself, so that is where its numbers live. */
enum class Spot {
    /** The sun by day and the moon at night. */
    Sky,

    /** The peak: how cold it feels. */
    Summit,

    /** The firs on the right: humidity. */
    Woods,

    /** The cottage and its smoke: wind. */
    Cottage,

    /** The jetty, on the horizon line: sunrise and sunset. */
    Jetty,

    /** The boat and the rings around it: rain. */
    Lake,

    /** The reeds in front: the days ahead. */
    Reeds,
}

/** A point on the painted card, in art pixels. */
data class Point(val x: Float, val y: Float) {
    fun distance(o: Point) = hypot(x - o.x, y - o.y)
}

/** The scene without lettering and with room to spare on every side, for a camera to move around in. */
class World(private val crew: Crew = Crew.Solo, valley: Boolean = false, loop: Float = 0f) {
    private val scene = SceneRenderer(WIDTH, HEIGHT, LEFT, ABOVE, crew).apply { labelWidth = 0; labelFloor = -100; this.valley = valley; this.loop = loop }

    /** [s] supplies the light and weather; its temperature and timeline are ignored. */
    fun paint(s: CardState, out: IntArray, lift: Int = 0) {
        scene.lift = lift
        scene.draw(s.reference, s.air, s.moonPhase, s.time)
        Inks.paint(s, scene.index, WIDTH, HEIGHT, WIDTH / 2f, HEIGHT * 0.6f, out, crew)
    }

    companion object {
        /** Art pixels beside and above the painted card. Below it there is only ink. */
        const val LEFT = 50
        const val ABOVE = 34
        const val WIDTH = SceneRenderer.ART_W + 2 * LEFT
        const val HEIGHT = ABOVE + SceneRenderer.WATER_END

        /** What to look at for each place, at this hour of the painted day. */
        fun at(spot: Spot, reference: Float, moonPhase: Float): Point = when (spot) {
            Spot.Sky -> Lights.at(reference, moonPhase).run { if (sunUp) Point(sunX, minOf(sunY, 118f)) else Point(moonX, minOf(moonY, 116f)) }
            Spot.Summit -> Point(109f, 79f)
            Spot.Woods -> Point(248f, 103f)
            Spot.Cottage -> Point(202f, 119f)
            Spot.Jetty -> Point(164f, 136f)
            Spot.Lake -> Point(115f, 159f)
            Spot.Reeds -> Point(34f, 162f)
        }

        /** Where its marker goes. The sun and moon come close to other places when they are low, so theirs waits above them. */
        fun mark(spot: Spot, reference: Float, moonPhase: Float): Point = at(spot, reference, moonPhase).let { p ->
            when (spot) {
                Spot.Sky -> if (p.x > 60f && p.x < 150f) Point(if (p.x > 107f) maxOf(p.x, 146f) else minOf(p.x, 64f), minOf(p.y, 60f)) else Point(p.x, minOf(p.y, 82f))
                Spot.Summit -> Point(p.x, 92f)
                Spot.Cottage -> Point(204f, 108f)
                Spot.Jetty -> Point(158f, 134f)
                Spot.Lake -> Point(104f, 160f)
                Spot.Woods -> Point(250f, 116f)
                Spot.Reeds -> Point(36f, 172f)
            }
        }
    }
}

/**
 * The camera for a small round screen. The crown moves it through three stops: the whole scene, the scene closer
 * with a marker on every place, and one place filling the view. It works in screen pixels outside and art pixels
 * inside, and at each stop an art pixel is a whole number of screen pixels, so it is always sharp at rest.
 */
class Lens(val size: Int) {
    /** Screen pixels per art pixel with the whole scene in view. Lettering and numerals keep this grid at every depth. */
    val unit = maxOf(1, (size / 228f + 0.5f).toInt())

    /** Width of the screen on that grid. */
    val view = size / unit.toFloat()

    private val stops = floatArrayOf(unit.toFloat(), (unit * 1.5f + 0.4f).toInt().toFloat().coerceAtLeast(unit + 1f), (unit * 2.5f + 0.4f).toInt().toFloat())

    /** 0 is the whole scene, 1 the places, 2 inside one. */
    var depth = 0f
        private set
    private var goal = 0f
    private var trend = 0f
    private var idle = 9f

    var focus = Spot.Summit
        private set

    private var x = 138f
    private var y = 90f
    private var held = false
    private var opening = Spot.Summit

    /** Screen pixels per art pixel right now. */
    var scale = stops[0]
        private set
    var centre = Point(HOME, SKYLINE)
        private set

    val atRest: Boolean get() = !held && depth == goal && goal % 1f == 0f && settled
    private var settled = true

    /** Where the crown has turned to, from 0 to 2. [depth] follows it. */
    val turned: Float get() = goal

    val open: Boolean get() = goal > 1.5f
    val home: Boolean get() = goal < 0.5f

    /** Turning by [amount] of 1 goes from one stop to the next. Positive goes in. */
    fun crown(amount: Float) {
        if (goal == 0f && depth < 0.05f && amount > 0f) focus = opening
        goal = (goal + amount).coerceIn(0f, 2f)
        if (amount != 0f) trend = amount
        idle = 0f
        settled = false
    }

    /** Which place the crown goes to first, while the whole scene is in view. */
    fun suggest(spot: Spot) { opening = spot }

    fun go(spot: Spot, inside: Boolean = true) {
        focus = spot
        goal = if (inside) 2f else 1f
        idle = 9f
        settled = false
    }

    /** One stop back out. False when there is nowhere left to go. */
    fun back(): Boolean {
        if (goal <= 0f) return false
        goal = if (goal > 1f) 1f else 0f
        idle = 9f
        settled = false
        return true
    }

    /** Follows a finger, in screen pixels. */
    fun drag(dx: Float, dy: Float) {
        if (goal < 0.5f) return
        held = true
        settled = false
        x = (x - dx / scale).coerceIn(-10f, 286f)
        y = (y - dy / scale).coerceIn(10f, 200f)
    }

    /** Lets go. [dx], [dy] is how far the finger went in all, so a flick inside one place leads to the next. */
    fun release(dx: Float, dy: Float, reference: Float, moonPhase: Float) {
        if (!held) return
        held = false
        val far = hypot(dx, dy)
        if (goal > 1.5f) {
            if (far < size * 0.12f) return
            val from = World.at(focus, reference, moonPhase)
            focus = Spot.entries.filter { it != focus }.maxByOrNull {
                val p = World.at(it, reference, moonPhase)
                val d = from.distance(p)
                val along = ((p.x - from.x) * -dx + (p.y - from.y) * -dy) / (d * far)
                if (along < 0.35f) -1f else along * along / (d + 24f)
            } ?: focus
        } else {
            // carry on a little in the direction of the drag, then rest on the nearest place
            val to = Point(x - dx / scale * 0.25f, y - dy / scale * 0.25f)
            focus = Spot.entries.minBy { World.mark(it, reference, moonPhase).distance(to) }
        }
    }

    /** The place closest to a tap at screen position [px], [py]. */
    fun nearest(px: Float, py: Float, reference: Float, moonPhase: Float): Spot {
        val p = Point(centre.x + (px - size / 2f) / scale, centre.y + (py - size / 2f) / scale)
        return Spot.entries.minBy { minOf(World.mark(it, reference, moonPhase).distance(p), World.at(it, reference, moonPhase).distance(p)) }
    }

    fun step(dt: Float, reference: Float, moonPhase: Float) {
        val d = dt.coerceIn(0f, 0.1f)
        idle += d
        // A slow hand leaves pauses between clicks of the crown, so wait a little before settling on a stop.
        if (idle > 0.45f && goal % 1f != 0f) {
            val low = goal.toInt()
            val part = goal - low
            goal = low + if (trend > 0f) (if (part > 0.18f) 1f else 0f) else (if (part < 0.82f) 0f else 1f)
        }
        depth += (goal - depth) * (1f - exp(-d * if (idle < 0.2f) 22f else 11f))
        if (abs(goal - depth) < 0.004f) depth = goal

        val inside = goal > 1.5f || depth > 1.5f
        val target = if (inside) World.at(focus, reference, moonPhase) else World.mark(focus, reference, moonPhase)
        if (!held) {
            val pull = 1f - exp(-d * 9f)
            x += (target.x - x) * pull
            y += (target.y - y) * pull
            settled = abs(target.x - x) + abs(target.y - y) < 0.3f
            if (settled) { x = target.x; y = target.y }
        } else settled = false

        // between two places far apart the camera pulls back and comes in again
        val away = if (held) 0f else clamp01((hypot(target.x - x, target.y - y) - 8f) / 70f)
        val near = (depth - if (depth > 1f) away * 0.8f * (depth - 1f) else 0f).coerceIn(0f, 2f)
        scale = if (near <= 1f) stops[0] * pow(stops[1] / stops[0], near) else stops[1] * pow(stops[2] / stops[1], near - 1f)

        val home = Point(homeX(reference, moonPhase), SKYLINE)
        // Moving the centre this way keeps the point being zoomed into still on the screen.
        val k = clamp01((1f / stops[0] - 1f / scale) / (1f / stops[0] - 1f / stops[1]))
        val drop = clamp01((1f / stops[1] - 1f / scale) / (1f / stops[1] - 1f / stops[2])) * view * 0.23f * unit / stops[2]
        centre = fit(Point(mix(home.x, x, k), mix(home.y, y, k) + drop))
        if (depth == 0f && goal == 0f) { x = home.x; y = home.y; settled = true }
    }

    /** Never shows past the painted sides or above the sky. Below the bank there is only more ink. */
    private fun fit(p: Point): Point {
        val half = size / scale / 2f
        val left = -World.LEFT + half
        val right = SceneRenderer.ART_W + World.LEFT - half
        return Point(p.x.coerceIn(left, right), maxOf(p.y, -World.ABOVE + half))
    }

    /** The whole scene does not fit a round screen, so the view follows the light and keeps it clear of the numerals. */
    private fun homeX(reference: Float, moonPhase: Float): Float =
        (World.at(Spot.Sky, reference, moonPhase).x + 45f).coerceIn(104f, 172f)

    private fun pow(a: Float, b: Float) = exp(b * kotlin.math.ln(a))

    companion object {
        const val HOME = 138f
        private const val SKYLINE = 94f

        /** How far the reeds stand up in front of the lake at [depth]. They sink out of the way as the camera moves in. */
        fun lift(depth: Float): Int = (24f * (1f - clamp01(depth * 0.9f)) + 0.5f).toInt()
    }
}
