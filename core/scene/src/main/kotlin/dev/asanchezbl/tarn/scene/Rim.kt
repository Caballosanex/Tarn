package dev.asanchezbl.tarn.scene

import kotlin.math.sqrt

/** How a card ends against whatever lies behind it. */
enum class Edge {
    /** A black line around it, on the grid of the picture. */
    Line,

    /** The picture dissolves into what lies behind, pixel by pixel, the way its own shades do. */
    Fade,

    /** Nothing. The surface rounds the corners. */
    Plain,
}

/**
 * Cuts a card out along the pixels of the picture. [corner] is the radius in art pixels. The rows and columns from
 * [left], [top] up to [right], [bottom] are the ones that are fully in view.
 */
class Rim(private val edge: Edge, private val corner: Float, private val left: Int, private val top: Int, private val right: Int, private val bottom: Int) {
    /** How far the middle of a pixel is from the outline. Negative outside. */
    private fun depth(x: Int, y: Int): Float {
        val dx = minOf(x - left, right - 1 - x) + 0.5f
        val dy = minOf(y - top, bottom - 1 - y) + 0.5f
        if (dx >= corner || dy >= corner) return minOf(dx, dy)
        return corner - sqrt((corner - dx) * (corner - dx) + (corner - dy) * (corner - dy))
    }

    fun cut(px: IntArray, width: Int, height: Int) {
        if (edge == Edge.Plain) return
        val deep = maxOf(corner, MELT).toInt() + 1
        for (y in 0 until height) {
            // There is lettering close to the lower edge, so less of it dissolves.
            val melt = mix(MELT, FOOT, ramp(bottom - 40f, bottom - 14f, y.toFloat()))
            val middle = y - top >= deep && bottom - y > deep
            var x = 0
            while (x < width) {
                // Nothing happens far from the edge.
                if (middle && x == left + deep) x = maxOf(right - deep, x)
                val d = depth(x, y)
                val p = y * width + x
                if (d < 0f) px[p] = 0
                else if (edge == Edge.Line) { if (d < LINE) px[p] = BLACK }
                else if (ramp(0f, melt, d) <= Dither.at(x, y)) px[p] = 0
                x++
            }
        }
    }

    private companion object {
        const val LINE = 2f
        const val BLACK = 0xFF shl 24
        const val MELT = 11f
        const val FOOT = 4f
    }
}
