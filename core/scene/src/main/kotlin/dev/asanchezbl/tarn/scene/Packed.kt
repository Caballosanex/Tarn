package dev.asanchezbl.tarn.scene

/** Unpacks the six-bits-per-character strings in [SceneArt]. */
internal object Packed {
    private val lut = IntArray(128).also { t ->
        "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_".forEachIndexed { i, c -> t[c.code] = i }
    }

    fun six(s: String, i: Int): Int = lut[s[i].code]

    fun heights(s: String, offset: Int): IntArray = IntArray(s.length) { lut[s[it].code] + offset }

    fun threeBit(s: String, count: Int): ByteArray = ByteArray(count) {
        val v = lut[s[it shr 1].code]
        (if (it and 1 == 0) v shr 3 else v and 7).toByte()
    }

    fun oneBit(s: String, count: Int): BooleanArray =
        BooleanArray(count) { (lut[s[it / 6].code] shr (5 - it % 6)) and 1 == 1 }
}
