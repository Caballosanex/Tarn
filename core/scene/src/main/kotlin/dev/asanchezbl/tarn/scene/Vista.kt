package dev.asanchezbl.tarn.scene

/**
 * The lake as the background of a watch face, [SIZE] by [SIZE] art pixels. The time stands in the sky above the
 * mountain, four round plates for numbers line the lower rim, and the cottage and the light are framed between them.
 * What stands on it, the time and the numbers, is drawn by the watch from the document in the face module.
 */
class Vista(crew: Crew = Crew.Solo, loop: Float = 0f, private val measure: (String, Float) -> Float) {
    private val world = World(crew, valley = true, loop = loop)
    private val painting = IntArray(World.WIDTH * World.HEIGHT)

    /** Paints all of it into [out], [SIZE] by [SIZE]. Without [plates] only the landscape. */
    fun lake(s: CardState, out: IntArray, plates: Boolean = true) {
        world.paint(s, painting, LIFT)
        for (y in 0 until SIZE) for (x in 0 until SIZE) {
            out[y * SIZE + x] = if (y + TOP < World.HEIGHT) painting[(y + TOP) * World.WIDTH + x + LEFT] else s.palette.ink
        }
        if (plates) for ((cx, cy) in SLOTS) plate(cx, cy, s.palette, out)
    }

    /** Dark glass with a thin rim, so the numbers stay readable over snow and over the sun on the water. */
    private fun plate(cx: Int, cy: Int, inks: Palette, out: IntArray) {
        val r = SLOT / 2f
        for (y in cy - SLOT / 2 until cy + SLOT / 2) for (x in cx - SLOT / 2 until cx + SLOT / 2) {
            val dx = x + 0.5f - cx
            val dy = y + 0.5f - cy
            val d = dx * dx + dy * dy
            if (d > r * r) continue
            val i = y * SIZE + x
            out[i] = if (d > (r - 1) * (r - 1)) blend(out[i], inks.mist, 0.5f) else blend(out[i], inks.ink, 0.84f)
        }
    }

    private fun blend(a: Int, b: Int, k: Float): Int {
        var c = 0xFF shl 24
        for (s in 0..16 step 8) c = c or ((mix((a shr s and 255).toFloat(), (b shr s and 255).toFloat(), k) + 0.5f).toInt() shl s)
        return c
    }

    /** The city along the upper rim. A long name loses its last words before the temperature gives way. */
    fun title(city: String, degrees: Int?): Line {
        val r = SIZE / 2f - 15f
        val end = if (degrees == null) "" else "  $degrees\u00b0"
        fun wide(text: String, size: Float) = measure(text, size) / r * 57.29578f
        var text = city
        val size = if (wide(city + end, LETTER) <= ROOM) LETTER else SMALL
        while (text.length > 2 && wide(text + end, size) > ROOM) text = shorter(text) + "\u2026"
        return Line(text + end, -wide(text + end, size) / 2f, r, size, align = Align.Start, arc = true, shadow = true)
    }

    /** Without its last word, nor the small ones that led up to it. A single word loses letters. */
    private fun shorter(text: String): String {
        val words = text.trimEnd('\u2026').split(' ')
        val kept = words.dropLast(1).dropLastWhile { it.length <= 3 }
        return if (kept.isEmpty()) words.joinToString(" ").dropLast(1).trimEnd() else kept.joinToString(" ")
    }

    companion object {
        const val SIZE = 228

        /** Column and row of the painting in the upper left corner of the screen, counted from the corner of [World]. */
        private const val LEFT = World.LEFT + 60
        private const val TOP = World.ABOVE - 31
        private const val LIFT = 26
        private const val LETTER = 13.4f
        private const val SMALL = 12.2f
        private const val ROOM = 80f

        /** The middle of each plate, from the left, and how wide they are. */
        val SLOTS = listOf(42 to 165, 85 to 198, 143 to 198, 186 to 165)
        const val SLOT = 44
    }
}
