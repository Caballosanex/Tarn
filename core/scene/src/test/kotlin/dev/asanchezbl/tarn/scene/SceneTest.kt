package dev.asanchezbl.tarn.scene

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SceneTest {
    @Test fun everyHourUsesOnlyItsFourInks() {
        val card = CardRenderer(276, 284)
        val out = IntArray(276 * 284)
        for (h in 0..23) {
            val s = SceneDay.Reference.still(h)
            card.render(s, out)
            val inks = (0..3).map { s.palette[it] }.toSet()
            assertTrue("hour $h", out.toSet() == inks)
        }
    }

    @Test fun sameInputSamePicture() {
        val a = IntArray(290 * 300)
        val b = IntArray(290 * 300)
        CardRenderer(290, 300).render(SceneDay.Reference.still(15), a)
        CardRenderer(290, 300).run { render(SceneDay.Reference.still(3), b); render(SceneDay.Reference.still(15), b) }
        assertArrayEquals(a, b)
    }

    @Test fun oddSizesAndExtremeValuesDraw() {
        val moods = Sky.entries.map { Air.of(it) }
        for ((w, h) in listOf(200 to 180, 276 to 284, 331 to 420, 600 to 260)) for (air in moods) {
            val day = SceneDay(FloatArray(24) { if (it % 2 == 0) -38f else 104f }, List(24) { Sky.Clear }, List(24) { air }, SunClock(9.4f, 15.1f), 0.08f)
            CardRenderer(w, h).render(day.still(13), IntArray(w * h))
        }
    }

    @Test fun scaleIsWholeAndShowsTheLandscape() {
        assertEquals(4, CardLayout.scaleFor(1150, 1200))
        assertEquals(3, CardLayout.scaleFor(1150, 800))
        assertEquals(1, CardLayout.scaleFor(200, 200))
        // room for a clock: a little smaller rather than cropped, but never tiny
        assertEquals(3, CardLayout.scaleFor(1152, 1050, 304))
        assertEquals(2, CardLayout.scaleFor(900, 540, 304))
    }

    @Test fun shortWinterDaysKeepTheirLight() {
        val clock = SunClock(8.23f, 17.43f)
        assertEquals(SunClock.REF_SET, clock.reference(17.43f), 0.01f)
        assertEquals(13.1f, clock.reference(12.83f), 0.1f)
        assertTrue(clock.reference(3f) < 5f)
    }

    @Test fun directorLandsExactlyOnTheHour() {
        val d = Director(SceneDay.Reference, 7)
        d.select(22)
        var s = d.step(0.033f)
        repeat(200) { s = d.step(0.033f) }
        assertTrue(d.atRest)
        assertEquals(22f, s.cursor, 0f)
        assertEquals(8f, s.temperature, 0f)
        assertEquals("night", s.palette.name)
    }

    /** A film of the lake ends where it began, in any weather. */
    @Test fun theFilmClosesItsRound() {
        val round = 5f
        val vista = Vista(loop = round) { text, size -> text.length * size / 2 }
        fun at(s: CardState, time: Float) = IntArray(Vista.SIZE * Vista.SIZE).also { vista.lake(s.copy(time = time), it) }
        fun apart(a: IntArray, b: IntArray) = a.indices.count { a[it] != b[it] } * 100f / a.size
        val clock = SceneDay.Reference.clock
        for (sky in Sky.entries) for (hour in listOf(13, 19, 23)) {
            val s = SceneDay(FloatArray(24), List(24) { sky }, List(24) { Air.of(sky, 0.4f) }, clock, 0.4f).still(hour)
            val first = at(s, 0.001f)
            // Two milliseconds lie between them, in which rain does fall a little. Lightning strikes at the start of a round.
            if (sky != Sky.Thunder) assertTrue("$sky at $hour has a seam", apart(first, at(s, round - 0.001f)) < 0.3f)
            assertTrue("$sky at $hour stands still", apart(first, at(s, round / 2)) > 0.01f)
        }
    }
}
