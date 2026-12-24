package dev.asanchezbl.tarn.scene

import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LensTest {
    private val lens = Lens(456)
    private val noon = 12f

    private fun run(seconds: Float) = repeat((seconds * 60).toInt()) { lens.step(1 / 60f, noon, 0.5f) }
    private fun rests() { run(3f); assertTrue(lens.atRest); assertEquals("whole pixels", 0f, lens.scale % 1f, 0f) }

    @Test fun theCrownStopsAtThreeDepths() {
        rests()
        assertEquals(2f, lens.scale, 0f)
        lens.crown(0.1f); rests()
        assertTrue("a nudge falls back", lens.home)
        repeat(8) { lens.crown(0.1f); run(0.1f) }
        rests()
        assertEquals(3f, lens.scale, 0f)
        lens.crown(5f); rests()
        assertEquals(5f, lens.scale, 0f)
        assertTrue(lens.open)
        lens.crown(-0.4f); rests()
        assertEquals("one step out", 3f, lens.scale, 0f)
        lens.crown(-9f); rests()
        assertTrue(lens.home)
    }

    @Test fun aDragLeadsToTheNearestPlace() {
        lens.go(Spot.Summit, inside = false); rests()
        // even when the finger is gone before the next frame
        lens.drag(0f, -200f)
        lens.release(0f, -200f, noon, 0.5f)
        assertFalse(lens.atRest)
        rests()
        assertEquals(Spot.Lake, lens.focus)
        val mark = World.mark(Spot.Lake, noon, 0.5f)
        assertTrue(abs(lens.centre.x - mark.x) < 0.5f && abs(lens.centre.y - mark.y) < 0.5f)
    }

    @Test fun aFlickInsideGoesToTheNeighbour() {
        lens.go(Spot.Cottage); rests()
        // pushing the picture left brings what is on the right
        lens.drag(-120f, 0f); run(0.05f)
        lens.release(-120f, 0f, noon, 0.5f); rests()
        assertEquals(Spot.Woods, lens.focus)
        lens.drag(120f, 0f); lens.release(120f, 0f, noon, 0.5f); rests()
        assertTrue(lens.focus == Spot.Cottage || lens.focus == Spot.Jetty)
        lens.drag(10f, 0f); lens.release(10f, 0f, noon, 0.5f)
        val still = lens.focus
        rests()
        assertEquals("a small slip stays", still, lens.focus)
    }

    @Test fun backStepsOutAndThenLetsGo() {
        lens.go(Spot.Lake); rests()
        assertTrue(lens.back()); rests()
        assertTrue(lens.back()); rests()
        assertFalse(lens.back())
    }

    @Test fun everyPlaceIsReachableAndKeepsInsideThePainting() {
        for (from in Spot.entries) {
            val seen = mutableSetOf(from)
            repeat(3) {
                for (s in seen.toList()) for ((dx, dy) in listOf(100f to 0f, -100f to 0f, 0f to 100f, 0f to -100f, 80f to 80f, -80f to 80f, 80f to -80f, -80f to -80f)) {
                    lens.go(s); run(0.1f); lens.drag(dx, dy); lens.release(dx, dy, noon, 0.5f)
                    seen += lens.focus
                }
            }
            assertEquals("from $from", Spot.entries.toSet(), seen)
        }
        for (spot in Spot.entries) for (h in 0..23) {
            lens.go(spot)
            repeat(200) { lens.step(1 / 60f, h.toFloat(), 0.5f) }
            val half = 456 / lens.scale / 2
            assertTrue(lens.centre.x - half >= -World.LEFT && lens.centre.x + half <= 276 + World.LEFT && lens.centre.y - half >= -World.ABOVE)
        }
    }

    @Test fun theRoundScreenDrawsAtEveryHourAndDepth() {
        val dial = Dial(lens) { t, s -> t.length * s * 0.5f }
        val day = SceneDay.Reference
        val panels = Spot.entries.associateWith { Panel(it, Icon.Drop, "Title", "-12.5", "mm", listOf("One", "Two")) }
        val text = DialText("A very long name for a town", "Sunny", "Noon", panels, List(7) { DayCell("Mon", Knob.Sun, -10, -20) }, 3)
        for (h in 0..23) for (spot in Spot.entries) {
            lens.go(spot)
            for (k in 0..60) {
                lens.step(1 / 20f, day.clock.reference(h.toFloat()), 0.5f)
                if (k % 6 == 0) dial.compose(day.still(h), text)
                if (k == 30) { lens.back(); lens.back() }
            }
            assertTrue(dial.lines.all { it.alpha in 0f..1f && !it.x.isNaN() && !it.y.isNaN() })
        }
    }
}
