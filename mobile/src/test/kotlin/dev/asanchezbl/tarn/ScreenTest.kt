package dev.asanchezbl.tarn

import android.app.Activity
import android.app.Application
import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.WorkManager
import dev.asanchezbl.tarn.forecast.Atlas
import dev.asanchezbl.tarn.forecast.Found
import dev.asanchezbl.tarn.forecast.Sample
import dev.asanchezbl.tarn.forecast.Snapshot
import dev.asanchezbl.tarn.scene.Edge
import dev.asanchezbl.tarn.ui.Theatre
import dev.asanchezbl.tarn.widget.EdgeActivity
import java.io.File
import java.time.Duration
import java.time.LocalDate
import java.time.ZoneId
import java.util.concurrent.TimeUnit
import kotlin.math.roundToInt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowChoreographer

/** The Pixel 9 Pro at its default resolution, 960 by 2142. One test per class, see the build file. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], application = Application::class, qualifiers = "w427dp-h952dp-360dpi")
abstract class Phone {
    protected val context: Context = ApplicationProvider.getApplicationContext()
    protected lateinit var screen: MainActivity

    /** Frames come at 60 a second of simulated time, and only when the test lets time pass. */
    @Before fun steadyFrames() {
        ShadowChoreographer.setPaused(true)
        ShadowChoreographer.setFrameDelay(Duration.ofMillis(16))
        WorkManager.initialize(context, Configuration.Builder().build())
    }

    protected fun open(real: Boolean = true) {
        if (real) {
            val zone = ZoneId.systemDefault()
            val days = Sample.week(LocalDate.now(zone)).map { it.copy(zone = zone.id, source = "Open-Meteo", fetchedAt = System.currentTimeMillis()) }
            val store = Store.of(context)
            store.welcomed = true
            val reus = Found("Reus", "Tarragona, España", 41.156, 1.107, "Europe/Madrid")
            val kyoto = Found("Kioto", "Japón", 35.02, 135.75, "Asia/Tokyo")
            store.change { a, now -> a.prefer(Atlas.LIVE, now).plus(reus, now).plus(kyoto, now + 1) }
            store.save(Snapshot("Barcelona", 41.45, 2.21, days))
            store.save(Snapshot("Reus", 41.156, 1.107, days.map { d -> d.copy(hours = Sample.week(LocalDate.now(zone))[5].hours) }, id = reus.id))
            store.save(Snapshot("Kioto", 35.02, 135.75, days.map { d -> d.copy(zone = "Asia/Tokyo", hours = Sample.week(LocalDate.now(zone))[4].hours) }, id = kyoto.id))
        }
        screen = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        wait(60)
    }

    /** Another window than the main one. */
    protected var screenOf: View? = null
    protected val view: View get() = screenOf ?: screen.window.decorView
    protected val density get() = context.resources.displayMetrics.density
    protected val scale get() = Theatre.scaleFor(view.width)
    protected val row get() = (44 * density).roundToInt()
    protected val heroHeight get() = (Theatre.skyFor(view.height - row * 7 - (62 * density).roundToInt(), 0, scale) + 284) * scale

    protected fun wait(frames: Int) = repeat(frames) {
        shadowOf(Looper.getMainLooper()).idleFor(40, TimeUnit.MILLISECONDS)
        Thread.sleep(12) // painting happens on real background threads
    }

    protected fun shot(name: String): Bitmap {
        val b = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888).also { view.draw(Canvas(it)) }
        System.getProperty("tarn.shots")?.let { d -> File(d).mkdirs(); File(d, "$name.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) } }
        return b
    }

    protected fun drag(x0: Float, y0: Float, x1: Float, y1: Float, steps: Int = 12) {
        val t = SystemClock.uptimeMillis()
        fun send(action: Int, k: Float) = view.dispatchTouchEvent(MotionEvent.obtain(t, SystemClock.uptimeMillis(), action, x0 + (x1 - x0) * k, y0 + (y1 - y0) * k, 0))
        send(MotionEvent.ACTION_DOWN, 0f)
        for (k in 1..steps) { wait(1); send(MotionEvent.ACTION_MOVE, k / steps.toFloat()) }
        wait(4)
        send(MotionEvent.ACTION_UP, 1f)
        wait(2)
    }

    protected fun tap(x: Float, y: Float) {
        val t = SystemClock.uptimeMillis()
        view.dispatchTouchEvent(MotionEvent.obtain(t, t, MotionEvent.ACTION_DOWN, x, y, 0))
        wait(1)
        view.dispatchTouchEvent(MotionEvent.obtain(t, SystemClock.uptimeMillis(), MotionEvent.ACTION_UP, x, y, 0))
        wait(12)
    }

    protected fun hourX(h: Int) = view.width * (23f + h * 11.83f) / 320f
    protected val timelineY get() = heroHeight - 34f * scale
}

class LightsTest : Phone() {
    @Test fun everyLight() {
        open()
        val seen = HashSet<Int>()
        for (h in listOf(7, 12, 15, 19, 22)) {
            tap(hourX(h), timelineY)
            wait(60)
            seen += shot("phone-$h").getPixel(view.width / 2, 200)
        }
        assertEquals("five different skies", 5, seen.size)
    }
}

class DragTest : Phone() {
    @Test fun draggingTheTimelineRepaintsTheScene() {
        open()
        tap(hourX(3), timelineY)
        wait(50)
        val before = shot("phone-3")
        drag(hourX(3), timelineY, hourX(13), timelineY)
        wait(60)
        assertNotEquals(before.getPixel(view.width / 2, 40), shot("phone-dragged").getPixel(view.width / 2, 40))
    }
}

class WeekTest : Phone() {
    @Test fun anotherDayAndTheTilesBelow() {
        open()
        tap(hourX(12), timelineY)
        wait(20)
        tap(view.width * 0.2f, heroHeight + 62 * density + row * 4.5f)
        wait(60)
        shot("phone-snow-day")
        drag(view.width * 0.5f, view.height * 0.85f, view.width * 0.5f, view.height * 0.55f)
        wait(50)
        shot("phone-scroll-1")
        drag(view.width * 0.5f, view.height * 0.9f, view.width * 0.5f, view.height * 0.1f)
        wait(50)
        shot("phone-scroll-2")
        repeat(3) { drag(view.width * 0.5f, view.height * 0.9f, view.width * 0.5f, view.height * 0.1f) }
        wait(50)
        shot("phone-end")
    }
}

@Config(qualifiers = "es-w427dp-h952dp-360dpi")
class WelcomeTest : Phone() {
    @Test fun theFirstStartLeadsToTheLake() {
        shadowOf(context as Application).grantPermissions(android.Manifest.permission.ACCESS_COARSE_LOCATION)
        open(real = false)
        shot("welcome-1")
        val store = Store.of(context)
        assertEquals(null, store.shown.value.home)
        val main = view.height - 100 * density
        val second = view.height - 40 * density
        tap(view.width / 2f, second)
        wait(60)
        shot("welcome-search")
        screen.onBackPressedDispatcher.onBackPressed()
        wait(60)
        tap(view.width / 2f, main)
        wait(60)
        assertEquals(Atlas.LIVE, store.shown.value.home)
        shot("welcome-2")
        tap(view.width / 2f, main)
        wait(60)
        assertEquals(true, store.background)
        shot("welcome-3")
        tap(view.width / 2f, second)
        wait(60)
        shot("welcome-4")
        assertEquals(true, store.welcomed)
    }
}

@Config(qualifiers = "es-w427dp-h952dp-360dpi")
class PlacesTest : Phone() {
    @Test fun placesCanBeOpenedPreferredAndRemoved() {
        shadowOf(context as Application).grantPermissions(android.Manifest.permission.ACCESS_COARSE_LOCATION)
        open()
        val store = Store.of(context)
        shot("phone-now")
        tap(60 * scale.toFloat(), 38f * scale)
        wait(60)
        shot("places")
        val first = 6 + 48 + 6 + 52 + 14
        fun card(k: Int) = first * density + (68 * k + 34 + 6 * k) * scale
        // the star of the second card
        tap(view.width - 45 * density, card(1))
        wait(60)
        assertEquals("Reus", store.shown.value.place(store.shown.value.home).name)
        shot("places-home")
        tap(view.width * 0.3f, card(2))
        wait(60)
        shot("place-kyoto")
        assertEquals("looking does not change the default", "Reus", store.shown.value.place(store.shown.value.home).name)
        tap(60 * scale.toFloat(), 38f * scale)
        wait(60)
        tap(view.width - 50 * density, 30 * density)
        wait(30)
        shot("places-edit")
        tap(view.width - 45 * density, card(1))
        wait(60)
        assertEquals(listOf("Kioto"), store.shown.value.atlas.places.map { it.name })
        assertEquals("the star moves on", "Kioto", store.shown.value.place(store.shown.value.home).name)
    }
}

@Config(qualifiers = "es-w427dp-h952dp-360dpi")
class PullTest : Phone() {
    @Test fun pullingDownFetches() {
        shadowOf(context as Application).grantPermissions(android.Manifest.permission.ACCESS_COARSE_LOCATION)
        open()
        val t = SystemClock.uptimeMillis()
        fun send(action: Int, y: Float) = view.dispatchTouchEvent(MotionEvent.obtain(t, SystemClock.uptimeMillis(), action, view.width / 2f, y, 0))
        send(MotionEvent.ACTION_DOWN, 700f)
        for (k in 1..10) { wait(1); send(MotionEvent.ACTION_MOVE, 700f + k * 25f) }
        wait(8)
        shot("pull-part")
        for (k in 1..14) { wait(1); send(MotionEvent.ACTION_MOVE, 950f + k * 40f) }
        wait(8)
        val ready = shot("pull-ready")
        send(MotionEvent.ACTION_UP, 1510f)
        wait(6)
        shot("pull-busy")
        // Nobody answers the question where we are in here, so this also covers giving up on it.
        repeat(20) { Thread.sleep(1_000); wait(10) }
        val after = shot("pull-after")
        fun plate(b: Bitmap) = (0 until 60 * scale).count { b.getPixel(view.width / 2, it) == b.getPixel(view.width / 2 + 17 * scale, 300) }
        assertNotEquals("the arrow is gone", plate(ready), plate(after))
    }
}

@Config(qualifiers = "es-w427dp-h952dp-xxhdpi")
class SpanishTest : Phone() {
    @Test fun fullResolutionInSpanish() {
        open()
        tap(hourX(18), timelineY)
        wait(60)
        shot("phone-es")
        drag(view.width * 0.5f, view.height * 0.9f, view.width * 0.5f, view.height * 0.15f)
        drag(view.width * 0.5f, view.height * 0.9f, view.width * 0.5f, view.height * 0.4f)
        wait(50)
        shot("phone-es-tiles")
    }
}

/** Choosing how the widget ends, over the wallpaper. */
class EdgeTest : Phone() {
    @Test fun theOutlineIsAChoice() {
        open()
        val store = Store.of(context)
        assertEquals(Edge.Line, store.edge.value)
        val page = Robolectric.buildActivity(EdgeActivity::class.java, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, 5)).setup().get()
        screenOf = page.window.decorView
        wait(40)
        val b = shot("edges")
        assertEquals("the wallpaper shows between the cards", 0, b.getPixel(3, b.height / 2) ushr 24)
        assertEquals("the widget stays when nothing is chosen", Activity.RESULT_OK, shadowOf(page).resultCode)
        tap(view.width / 2f, view.height / 2f)
        wait(20)
        assertEquals(Edge.Fade, store.edge.value)
        assertTrue("done after one tap", page.isFinishing)
    }
}

/** With -Ptarn.reel=<folder> this draws a walk through the phone app, frame by frame, fifteen a second. */
@Config(qualifiers = "w427dp-h952dp-hdpi")
class ReelTest : Phone() {
    private var n = 0
    private lateinit var out: File

    private fun frame() {
        shadowOf(Looper.getMainLooper()).idleFor(33, TimeUnit.MILLISECONDS)
        Thread.sleep(25)
        shadowOf(Looper.getMainLooper()).idleFor(33, TimeUnit.MILLISECONDS)
        Thread.sleep(25)
        val b = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888).also { view.draw(Canvas(it)) }
        File(out, "%04d.png".format(n++)).outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun rest(seconds: Float) = repeat((seconds * 15).roundToInt()) { frame() }

    /** One finger down, through all of [stops], and up again. */
    private fun glide(vararg stops: Pair<Float, Float>, seconds: Float) {
        val t = SystemClock.uptimeMillis()
        fun send(action: Int, x: Float, y: Float) = view.dispatchTouchEvent(MotionEvent.obtain(t, SystemClock.uptimeMillis(), action, x, y, 0))
        send(MotionEvent.ACTION_DOWN, stops[0].first, stops[0].second)
        for ((a, b) in stops.toList().zipWithNext()) {
            val frames = (seconds * 15 / (stops.size - 1)).roundToInt()
            for (k in 1..frames) {
                val e = (k / frames.toFloat()).let { it * it * (3 - 2 * it) }
                send(MotionEvent.ACTION_MOVE, a.first + (b.first - a.first) * e, a.second + (b.second - a.second) * e)
                frame()
            }
        }
        send(MotionEvent.ACTION_UP, stops.last().first, stops.last().second)
    }

    @Test fun reel() {
        out = File(System.getProperty("tarn.reel") ?: return).apply { mkdirs() }
        open()
        tap(hourX(7), timelineY)
        wait(60)
        rest(1.2f)
        val y = timelineY
        glide(hourX(7) to y, hourX(12) to y, seconds = 1.6f)
        rest(1f)
        glide(hourX(12) to y, hourX(15) to y, seconds = 1.2f)
        rest(1.6f)
        glide(hourX(15) to y, hourX(19) to y, seconds = 1.4f)
        rest(1.2f)
        glide(hourX(19) to y, hourX(22) to y, seconds = 1.2f)
        rest(1.6f)
        val x = view.width / 2f
        glide(x to view.height * 0.85f, x to view.height * 0.3f, seconds = 1f)
        rest(1.2f)
        glide(x to view.height * 0.3f, x to view.height * 0.95f, seconds = 1f)
        rest(1f)
        glide(hourX(22) to y, hourX(7) to y, seconds = 2.4f)
        rest(0.6f)
    }
}
