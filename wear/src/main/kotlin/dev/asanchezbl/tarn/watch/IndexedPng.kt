package dev.asanchezbl.tarn.watch

import android.graphics.Bitmap
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.util.zip.CRC32
import java.util.zip.Deflater

/**
 * Writes a PNG with a palette, strip by strip. The lake has few colours and much of it stands still, so a whole film fits
 * into a tenth of what Android's own encoders make of it. Nothing is lost up to 256 colours. After that the rarest shades
 * at the edges of the lettering become their nearest neighbour.
 */
internal class IndexedPng(private val width: Int, private val height: Int) {
    private val palette = IntArray(256)
    private var used = 0

    /** Colour to entry, open addressing. Colours are opaque, so 0 marks a free place. */
    private val keys = IntArray(1 shl 14)
    private val entries = ByteArray(1 shl 14)
    private var known = 0

    private val deflater = Deflater(Deflater.BEST_COMPRESSION)
    private val body = ByteArrayOutputStream(150_000)
    private val chunk = ByteArray(32_768)

    fun add(strip: Bitmap) {
        val px = IntArray(width * strip.height)
        strip.getPixels(px, 0, width, 0, 0, width, strip.height)
        if (used == 0) learn(px)
        val line = ByteArray(1 + width)
        for (y in 0 until strip.height) {
            val at = y * width
            // An art pixel is two rows high, so every other row is the one before: "up", and nothing but zeros.
            val same = y > 0 && java.util.Arrays.equals(px, at, at + width, px, at - width, at)
            line[0] = if (same) 2 else 0
            if (same) line.fill(0, 1) else {
                var last = px[at]
                var entry = entry(last)
                for (x in 0 until width) {
                    val c = px[at + x]
                    if (c != last) { last = c; entry = entry(c) }
                    line[1 + x] = entry
                }
            }
            deflater.setInput(line)
            while (!deflater.needsInput()) body.write(chunk, 0, deflater.deflate(chunk))
        }
    }

    fun bytes(): ByteArray {
        deflater.finish()
        while (!deflater.finished()) body.write(chunk, 0, deflater.deflate(chunk))
        deflater.end()
        val out = ByteArrayOutputStream(body.size() + 1024)
        DataOutputStream(out).run {
            writeLong(-0x76afb1b8f2f5e5f6L)
            part("IHDR") { writeInt(width); writeInt(height); writeByte(8); writeByte(3); writeByte(0); writeByte(0); writeByte(0) }
            part("PLTE") { for (i in 0 until used) { writeByte(palette[i] shr 16); writeByte(palette[i] shr 8); writeByte(palette[i]) } }
            part("IDAT") { body.writeTo(this) }
            part("IEND") {}
        }
        return out.toByteArray()
    }

    private fun DataOutputStream.part(name: String, fill: DataOutputStream.() -> Unit) {
        val content = ByteArrayOutputStream().also { DataOutputStream(it).run { writeBytes(name); fill() } }.toByteArray()
        writeInt(content.size - 4)
        write(content)
        writeInt(CRC32().apply { update(content) }.value.toInt())
    }

    /** The most common colours of the first strip come first, with some room for what only shows up later. */
    private fun learn(px: IntArray) {
        val counts = HashMap<Int, Int>()
        var last = px[0]
        var run = 0
        for (c in px) { if (c == last) run++ else { counts.merge(last, run, Int::plus); last = c; run = 1 } }
        counts.merge(last, run, Int::plus)
        for ((c, _) in counts.entries.sortedByDescending { it.value }.take(256 - LATER)) { palette[used] = c; put(c, used++) }
    }

    private fun slot(c: Int): Int {
        var i = (c * -0x61c88647) ushr 18
        while (keys[i] != 0 && keys[i] != c) i = (i + 1) and (keys.size - 1)
        return i
    }

    private fun put(c: Int, entry: Int) {
        if (known > keys.size / 2) return
        val i = slot(c)
        keys[i] = c; entries[i] = entry.toByte(); known++
    }

    private fun entry(c: Int): Byte {
        val i = slot(c)
        if (keys[i] == c) return entries[i]
        var best = 0
        var least = Int.MAX_VALUE
        for (k in 0 until used) {
            val r = (palette[k] shr 16 and 255) - (c shr 16 and 255)
            val g = (palette[k] shr 8 and 255) - (c shr 8 and 255)
            val b = (palette[k] and 255) - (c and 255)
            val d = r * r + g * g + b * b
            if (d < least) { least = d; best = k }
        }
        if (least > CLOSE && used < 256) { best = used; palette[used++] = c }
        put(c, best)
        return best.toByte()
    }

    private companion object {
        const val LATER = 24

        /** Squared distance up to which nobody can tell two shades apart. */
        const val CLOSE = 48
    }
}
