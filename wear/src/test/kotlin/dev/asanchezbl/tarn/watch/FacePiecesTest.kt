package dev.asanchezbl.tarn.watch

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import dev.asanchezbl.tarn.Hands
import dev.asanchezbl.tarn.forecast.Sample
import dev.asanchezbl.tarn.scene.Air
import dev.asanchezbl.tarn.scene.SceneDay
import dev.asanchezbl.tarn.scene.Sky
import dev.asanchezbl.tarn.scene.Sheet
import dev.asanchezbl.tarn.scene.Vista
import java.io.File
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Draws the pictures and writes the document the watch face module is made of, from the same code as everything else.
 * With -Ptarn.face=<its res folder> they are written there, see docs/ARCHITECTURE.md.
 */
class FacePiecesTest : Wrist() {
    private val res = System.getProperty("tarn.face")
    private fun piece(b: Bitmap, name: String) { res?.let { File(it, "drawable-nodpi/$name.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) } } }

    private fun Sheet.big(tones: IntArray): Bitmap {
        val small = Bitmap.createBitmap(IntArray(width * height) { val t = ink[it].toInt(); if (t < 0) 0 else tones[t] }, width, height, Bitmap.Config.ARGB_8888)
        return Bitmap.createScaledBitmap(small, width * 2, height * 2, false)
    }

    /** A numeral with its shadow, in the middle of a cell of [CELL] by [TALL] art pixels. */
    private fun digit(c: Char): Sheet = Sheet(CELL, TALL).apply {
        clear()
        if (c == ':') for (pass in 2 downTo 0) for (top in listOf(17, 39)) for (y in 0 until 8) for (x in 0 until 8) {
            if ((x == 0 || x == 7) && (y == 0 || y == 7)) continue
            put(2 + x + pass, top + y + pass, if (pass == 0) 3 else 0)
        }
        else temperature((c - '0').toFloat(), CELL + 22, 0)
    }

    /** Only the edge of a numeral, so little of the screen is lit while the watch rests. */
    private fun outline(s: Sheet): Sheet = Sheet(s.width, s.height).apply {
        clear()
        fun on(x: Int, y: Int) = x in 0 until width && y in 0 until height && s.ink[y * width + x].toInt() == 3
        for (y in 0 until height) for (x in 0 until width) if (on(x, y) && !(on(x - 1, y) && on(x + 1, y) && on(x, y - 1) && on(x, y + 1))) put(x, y, 3)
    }

    @Test fun face() {
        pieces()
        weather()
        films()
        val document = FaceDocument.write()
        res?.let { File(it, "raw/watchface.xml").writeText(document) }
        assertEquals("The document in the face module is this one", document, File("../face/src/main/res/raw/watchface.xml").readText())
    }

    private fun pieces() {
        // The numerals are cream over a two pixel shadow. At rest only their edge, so little of the screen is lit.
        val inks = intArrayOf(0xE6060C16.toInt(), 0, 0, 0xFFFDF3D8.toInt())
        val dim = intArrayOf(0, 0, 0, 0xFFC9BE9C.toInt())
        for (c in "0123456789:") {
            val s = digit(c)
            val name = if (c == ':') "colon" else "$c"
            fun cut(b: Bitmap) = Bitmap.createBitmap(b, 0, 0, if (c == ':') FaceDocument.COLON else FaceDocument.CELL, FaceDocument.TALL)
            piece(cut(s.big(inks)), "digit_$name")
            piece(cut(outline(s).big(dim)), "rest_$name")
        }
        val reference = SceneDay.Reference
        val hours = mapOf("night" to 2, "dawn" to 7, "morning" to 9, "noon" to 12, "afternoon" to 17, "sunset" to 19, "dusk" to 20, "evening" to 22)
        for ((name, _) in FaceDocument.HOURS) {
            piece(Glance("", "", "", null, reference.still(hours.getValue(name)).copy(time = 2.3f, temperature = 0f)).face(context), "lake_$name")
        }
        piece(resting(), "rest_lake")
        val plus = Bitmap.createBitmap(12, 12, Bitmap.Config.ARGB_8888)
        for (i in 1..10) for (k in 5..6) { plus.setPixel(i, k, inks[3]); plus.setPixel(k, i, inks[3]) }
        piece(Bitmap.createScaledBitmap(plus, 24, 24, false), "plus")
    }

    /** The lake while the watch rests: the light on snow, windows and water, almost out. */
    private fun resting(): Bitmap {
        val state = SceneDay.Reference.still(4).copy(time = 2.3f)
        val px = IntArray(Vista.SIZE * Vista.SIZE)
        Vista(Hands) { _, _ -> 0f }.lake(state, px, plates = false)
        for (i in px.indices) px[i] = when (px[i]) {
            state.palette.light -> 0xFF6E6748.toInt()
            state.palette.mist -> 0xFF1E3340.toInt()
            else -> 0xFF shl 24
        }
        // The numbers stand without their plates then, so they need the dark.
        for ((cx, cy) in Vista.SLOTS) for (y in -22 until 22) for (x in -22 until 22) if (x * x + y * y < 22 * 22) px[(cy + y) * Vista.SIZE + cx + x] = 0xFF shl 24
        return Bitmap.createScaledBitmap(Bitmap.createBitmap(px, Vista.SIZE, Vista.SIZE, Bitmap.Config.ARGB_8888), Glance.FACE, Glance.FACE, false)
    }

    /** What the watch app paints for it, over a day and in different weather. */
    private fun weather() {
        val days = Sample.week(LocalDate.of(2026, 12, 23))
        for ((d, h) in listOf(0 to 2, 0 to 7, 0 to 9, 0 to 12, 0 to 15, 0 to 18, 0 to 19, 0 to 22, 4 to 13)) {
            val scene = days[d].toScene()
            write(Glance(if (h == 12 || h == 15) "Santa Perp\u00e8tua de Mogoda" else "Barcelona", "", "", scene.degrees(h), scene.still(h).copy(time = 2.3f)).face(context), "vista-$d-$h")
        }
    }

    /** The films, to see that they move and that nobody notices where they start again. */
    private fun films() {
        val days = Sample.week(LocalDate.of(2026, 12, 23))
        val clear = days[0].toScene()
        fun under(sky: Sky) = SceneDay(FloatArray(24) { 6f }, List(24) { sky }, List(24) { Air.of(sky, 0.35f) }, clear.clock, clear.moonPhase)
        for ((name, scene, h) in listOf(Triple("night", clear, 22), Triple("sunset", clear, 19), Triple("rain", under(Sky.HeavyRain), 15), Triple("snow", under(Sky.Snow), 13), Triple("storm", under(Sky.Thunder), 21))) {
            val glance = Glance("Barcelona", "", "", scene.degrees(h), scene.still(h).copy(time = 2.3f))
            val t0 = System.nanoTime()
            val film = glance.film(context)
            println("$name ${film.size} bytes, ${(System.nanoTime() - t0) / 1_000_000} ms")
            System.getProperty("tarn.shots")?.let { File(it, "film-$name.png").writeBytes(film) }
            val sheet = BitmapFactory.decodeByteArray(film, 0, film.size)
            assertEquals(Film.ACROSS * Glance.FACE to Film.DOWN * Glance.FACE, sheet.width to sheet.height)
            // Below the lettering every colour is one of the painting's own: four inks, bare or behind a plate.
            val px = IntArray(sheet.width * 300).also { sheet.getPixels(it, 0, sheet.width, 0, 156, sheet.width, 300) }
            assertTrue(px.toSet().size.toString(), px.toSet().size <= 12)
            assertTrue(px.toSet().containsAll(scene.still(h).palette.run { listOf(ink, deep, mist, light) }))
        }
    }

    private companion object {
        const val CELL = FaceDocument.CELL / 2
        const val TALL = FaceDocument.TALL / 2
    }
}
