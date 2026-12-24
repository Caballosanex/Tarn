package dev.asanchezbl.tarn.scene

import kotlin.math.floor

/** Small deterministic value noise. Same input, same picture, on phone, watch and desktop. */
internal object Noise {
    fun hash(x: Int, y: Int): Float {
        var h = x * 374761393 + y * 668265263
        h = (h xor (h ushr 13)) * 1274126177
        return ((h xor (h ushr 16)) and 0xFFFF) / 65535f
    }

    fun at(x: Float, y: Float): Float {
        val xi = floor(x).toInt()
        val yi = floor(y).toInt()
        val fx = x - xi
        val fy = y - yi
        val u = fx * fx * (3 - 2 * fx)
        val v = fy * fy * (3 - 2 * fy)
        val a = hash(xi, yi)
        val b = hash(xi + 1, yi)
        val c = hash(xi, yi + 1)
        val d = hash(xi + 1, yi + 1)
        return a + (b - a) * u + (c - a) * v + (a - b - c + d) * u * v
    }

    fun fbm(x: Float, y: Float): Float =
        at(x, y) * 0.55f + at(x * 2.03f + 17f, y * 2.03f + 5f) * 0.28f + at(x * 4.1f + 3f, y * 4.1f + 41f) * 0.17f
}

/** [Noise.at] along one row, where only the column changes. Hashes once per cell instead of four times per pixel. */
internal class Strand {
    private var step = 0f
    private var shift = 0f
    private var row = 0
    private var v = 0f
    private var cell = Int.MIN_VALUE
    private var a = 0f
    private var b = 0f

    fun start(step: Float, shift: Float, y: Float): Strand {
        this.step = step
        this.shift = shift
        row = floor(y).toInt()
        val fy = y - row
        v = fy * fy * (3 - 2 * fy)
        cell = Int.MIN_VALUE
        return this
    }

    private fun column(x: Int): Float = Noise.hash(x, row).let { it + (Noise.hash(x, row + 1) - it) * v }

    fun at(x: Int): Float {
        val at = x * step + shift
        val c = floor(at).toInt()
        if (c != cell) {
            a = if (c == cell + 1) b else column(c)
            b = column(c + 1)
            cell = c
        }
        val f = at - c
        return a + (b - a) * (f * f * (3 - 2 * f))
    }
}

internal fun mix(a: Float, b: Float, t: Float) = a + (b - a) * t
internal fun clamp01(v: Float) = if (v < 0f) 0f else if (v > 1f) 1f else v
internal fun ramp(a: Float, b: Float, v: Float): Float {
    val t = clamp01((v - a) / (b - a))
    return t * t * (3 - 2 * t)
}
