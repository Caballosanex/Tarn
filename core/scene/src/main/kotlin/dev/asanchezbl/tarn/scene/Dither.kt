package dev.asanchezbl.tarn.scene

/**
 * 8x8 Bayer matrix, aligned to the top left corner of the card. A pixel takes the lighter of its two
 * neighbouring tones when the fractional tone beats the threshold.
 */
internal object Dither {
    val m = FloatArray(64)

    init {
        for (y in 0 until 8) for (x in 0 until 8) {
            var v = 0
            for (bit in 0 until 3) {
                val bx = (x shr bit) and 1
                val by = (y shr bit) and 1
                v = v * 4 + (if (by == 0) bx * 2 else 3 - bx * 2)
            }
            m[y * 8 + x] = (v + 0.5f) / 64f
        }
    }

    fun at(x: Int, y: Int): Float = m[(y and 7) * 8 + (x and 7)]
}
