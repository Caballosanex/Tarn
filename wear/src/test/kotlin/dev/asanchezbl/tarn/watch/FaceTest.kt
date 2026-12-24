package dev.asanchezbl.tarn.watch

import android.app.Activity
import android.app.Application
import android.app.RemoteInput
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Path
import android.os.Bundle
import android.os.Looper
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.view.ViewConfiguration
import androidx.test.core.app.ApplicationProvider
import androidx.wear.input.RemoteInputIntentHelper
import androidx.wear.protolayout.DeviceParametersBuilders
import androidx.wear.tiles.RequestBuilders
import androidx.wear.tiles.testing.TestTileClient
import androidx.work.Configuration
import com.google.common.util.concurrent.ListenableFuture
import androidx.work.WorkManager
import dev.asanchezbl.tarn.Store
import dev.asanchezbl.tarn.forecast.Atlas
import dev.asanchezbl.tarn.forecast.Found
import dev.asanchezbl.tarn.forecast.Sample
import dev.asanchezbl.tarn.forecast.Snapshot
import dev.asanchezbl.tarn.scene.Director
import dev.asanchezbl.tarn.scene.Lens
import java.io.File
import java.time.Duration
import java.time.LocalDate
import java.time.ZoneId
import java.util.concurrent.Executor
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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

/** The 45 mm Pixel Watch 5: 456 by 456, round, 320 dpi. One test per class, see the build file. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], application = Application::class, qualifiers = "w228dp-h228dp-round-watch-xhdpi")
abstract class Wrist {
    protected val context: Context = ApplicationProvider.getApplicationContext()
    protected lateinit var screen: WatchActivity
    protected val view get() = screen.window.decorView

    /** Frames come at 60 a second of simulated time, and only when the test lets time pass. */
    @Before fun steadyFrames() {
        ShadowChoreographer.setPaused(true)
        ShadowChoreographer.setFrameDelay(Duration.ofMillis(16))
        WorkManager.initialize(context, Configuration.Builder().build())
    }

    protected fun open(place: String = "Barcelona") {
        save(place)
        launch()
    }

    protected fun launch() {
        val c = Robolectric.buildActivity(WatchActivity::class.java).setup()
        screen = c.get()
        wait(5)
        c.windowFocusChanged(true)
        wait(60)
    }

    protected val store get() = Store.of(context)

    protected fun save(place: String, brief: String? = null, id: String = Atlas.LIVE, shift: Float = 0f) {
        val zone = ZoneId.systemDefault()
        val days = Sample.week(LocalDate.now(zone)).map { it.copy(hours = it.hours.map { h -> h.copy(temperature = h.temperature + shift) }, zone = zone.id, source = "Open-Meteo", fetchedAt = System.currentTimeMillis()) }
        if (store.shown.value.home == null) store.change { a, now -> a.prefer(Atlas.LIVE, now) }
        store.save(Snapshot(place, 41.45, 2.21, days, brief, id = id))
    }

    protected fun wait(frames: Int) = repeat(frames) {
        shadowOf(Looper.getMainLooper()).idleFor(33, TimeUnit.MILLISECONDS)
        Thread.sleep(9) // painting happens on real background threads
    }

    protected fun shot(name: String): Bitmap {
        val b = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        c.clipPath(Path().apply { addCircle(view.width / 2f, view.height / 2f, view.width / 2f, Path.Direction.CW) })
        view.draw(c)
        write(b, name)
        return b
    }

    protected fun write(b: Bitmap, name: String) {
        System.getProperty("tarn.shots")?.let { d -> File(d).mkdirs(); File(d, "$name.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) } }
    }

    /** Turns the crown by a share of the way from one stop to the next. Positive goes into the picture. */
    protected fun crown(turn: Float) {
        val factor = ViewConfiguration.get(context).scaledVerticalScrollFactor
        val t = SystemClock.uptimeMillis()
        val p = arrayOf(MotionEvent.PointerProperties().apply { id = 0 })
        val c = arrayOf(MotionEvent.PointerCoords().apply { setAxisValue(MotionEvent.AXIS_SCROLL, turn * 0.62f * view.height / factor) })
        assertTrue(view.dispatchGenericMotionEvent(MotionEvent.obtain(t, t, MotionEvent.ACTION_SCROLL, 1, p, c, 0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_ROTARY_ENCODER, 0)))
    }

    protected fun drag(x0: Float, y0: Float, x1: Float, y1: Float, steps: Int = 10) {
        val t = SystemClock.uptimeMillis()
        fun send(action: Int, k: Float) = view.dispatchTouchEvent(MotionEvent.obtain(t, SystemClock.uptimeMillis(), action, x0 + (x1 - x0) * k, y0 + (y1 - y0) * k, 0))
        send(MotionEvent.ACTION_DOWN, 0f)
        for (k in 1..steps) { wait(1); send(MotionEvent.ACTION_MOVE, k / steps.toFloat()) }
        wait(1)
        send(MotionEvent.ACTION_UP, 1f)
    }

    protected fun press(x: Float, y: Float) {
        val t = SystemClock.uptimeMillis()
        view.dispatchTouchEvent(MotionEvent.obtain(t, t, MotionEvent.ACTION_DOWN, x, y, 0))
        repeat(30) {
            wait(1)
            Thread.sleep(25) // the long press is timed by the real clock
            view.dispatchTouchEvent(MotionEvent.obtain(t, SystemClock.uptimeMillis(), MotionEvent.ACTION_MOVE, x, y, 0))
        }
        view.dispatchTouchEvent(MotionEvent.obtain(t, SystemClock.uptimeMillis(), MotionEvent.ACTION_UP, x, y, 0))
    }

    protected fun tap(x: Float, y: Float) = drag(x, y, x, y, 1)

    protected fun same(a: Bitmap, b: Bitmap): Float {
        var n = 0
        for (y in 0 until a.height step 4) for (x in 0 until a.width step 4) if (a.getPixel(x, y) == b.getPixel(x, y)) n++
        return n / (a.width * a.height / 16f)
    }

    protected fun hourX(h: Int) = 2f * (31f + h * 166f / 23f)
}

class CrownTest : Wrist() {
    @Test fun theCrownGoesInAndOutAndTheRimMovesTheDay() {
        open()
        tap(hourX(12), 440f)
        wait(60)
        val whole = shot("face-home")
        crown(0.1f)
        wait(60)
        assertTrue("a nudge falls back", same(whole, shot("face-nudge")) > 0.75f)
        crown(0.6f)
        wait(60)
        val places = shot("face-places")
        assertTrue("the picture grows", same(whole, places) < 0.6f)
        // look around, then go in
        drag(228f, 300f, 300f, 160f)
        wait(60)
        // The hour decides where it starts. From the lowest place there is no going down, only up.
        if (same(places, shot("face-places-moved")) > 0.7f) { drag(228f, 160f, 170f, 300f); wait(60) }
        assertTrue("the view follows the finger", same(places, shot("face-places-moved")) < 0.7f)
        crown(0.6f)
        wait(60)
        val inside = shot("face-inside")
        // the hours still follow the finger in here
        drag(hourX(12), 440f, hourX(15), 435f)
        wait(60)
        assertTrue("another hour", same(inside, shot("face-inside-rain")) < 0.6f)
        // a flick leads to the next place
        val here = shot("face-here")
        drag(300f, 150f, 140f, 120f, 4)
        wait(70)
        assertTrue("another place", same(here, shot("face-next")) < 0.8f)
        tap(hourX(12), 440f)
        crown(-2f)
        wait(70)
        assertTrue("back at the whole scene", same(whole, shot("face-back")) > 0.75f)
    }
}

class PlacesTest : Wrist() {
    @Test fun everyPlaceHasSomethingToSay() {
        open("Santa Perpètua de Mogoda")
        tap(hourX(12), 440f)
        wait(60)
        shot("face-long-name")
        // a tap on the cottage opens the places there, another goes in
        tap(300f, 310f)
        wait(60)
        shot("places-tapped")
        tap(228f, 228f)
        wait(60)
        val inside = shot("place-tapped")
        screen.onBackPressedDispatcher.onBackPressed()
        wait(60)
        val out = shot("place-back")
        assertTrue(same(inside, out) < 0.8f)
        screen.onBackPressedDispatcher.onBackPressed()
        wait(60)
        shot("place-back-home")
        assertFalse(screen.isFinishing)
        screen.onBackPressedDispatcher.onBackPressed()
        assertTrue("the last step leaves the app", screen.isFinishing)
    }
}

class PainterTest : Wrist() {
    @Test fun allPlacesAndTiles() {
        val words = DialWords(context)
        val days = Sample.week(LocalDate.of(2026, 12, 23))
        for (size in listOf(456, 408)) for ((i, spot) in dev.asanchezbl.tarn.scene.Spot.entries.withIndex()) {
            val hour = listOf(12, 9, 17, 16, 19, 15, 7)[i]
            val scene = days[0].toScene()
            val face = FacePainter(context, size)
            val s = scene.still(hour).copy(time = 2f)
            face.lens.go(spot)
            repeat(200) { face.lens.step(0.03f, s.reference, s.moonPhase) }
            assertTrue(face.lens.atRest)
            assertEquals("sharp at rest", 0f, face.lens.scale % 1f, 0f)
            val b = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
            face.draw(Canvas(b), Backdrop().paint(s, 0), s, words.of("Barcelona", days, 0, scene, hour, java.time.LocalDateTime.of(2026, 12, 23, hour, 10)))
            write(b, "spot-$size-$i")
        }
        for (hour in listOf(0, 3, 8, 15, 18, 20, 21, 23)) {
            val scene = days[0].toScene()
            val face = FacePainter(context, 456)
            val s = scene.still(hour).copy(time = 2f)
            repeat(3) { face.lens.step(0.03f, s.reference, s.moonPhase) }
            val b = Bitmap.createBitmap(456, 456, Bitmap.Config.ARGB_8888)
            face.draw(Canvas(b), Backdrop().paint(s, Lens.lift(0f)), s, words.of("Barcelona", days, 0, scene, hour, java.time.LocalDateTime.of(2026, 12, 23, hour, 10)))
            write(b, "home-$hour")
        }
        save("Barcelona")
        write(Glance.of(context).round(context, 456), "tile-now")
        save("Barcelona", "Clear and calm tonight, dropping to 5 degrees by dawn.")
        val g = Glance.of(context)
        assertTrue(g.spoken.contains("by dawn"))
        write(g.round(context, 456), "tile-written")
    }
}

@Config(qualifiers = "es-w228dp-h228dp-round-watch-xhdpi")
class SpanishTest : Wrist() {
    @Test fun spanishFits() {
        val words = DialWords(context)
        val days = Sample.week(LocalDate.of(2026, 12, 23))
        for ((i, spot) in dev.asanchezbl.tarn.scene.Spot.entries.withIndex()) {
            val scene = days[4].toScene()
            val face = FacePainter(context, 456)
            val s = scene.still(13).copy(time = 2f)
            face.lens.go(spot)
            repeat(200) { face.lens.step(0.03f, s.reference, s.moonPhase) }
            val b = Bitmap.createBitmap(456, 456, Bitmap.Config.ARGB_8888)
            face.draw(Canvas(b), Backdrop().paint(s, 0), s, words.of("Barcelona", days, 4, scene, 13, java.time.LocalDateTime.of(2026, 12, 23, 13, 10)))
            write(b, "es-$i")
        }
        save("Barcelona")
        write(Glance.of(context).round(context, 456), "tile-es")
    }
}

@Config(qualifiers = "es-w228dp-h228dp-round-watch-xhdpi")
class FirstRunTest : Wrist() {
    @Test fun itAsksOnlyWhenThereIsNoPhone() {
        launch()
        shot("watch-looking")
        assertEquals(null, store.shown.value.home)
        repeat(8) { Thread.sleep(1_000); wait(10) }
        val asking = shot("watch-first-run")
        assertTrue("nothing is invented", store.shown.value.forecasts.isEmpty())
        // A finger or the crown finds nothing to open yet.
        tap(228f, 80f)
        crown(1f)
        wait(40)
        assertTrue(same(asking, shot("watch-first-run-touched")) > 0.7f)
        // The phone turns up with its default place, and the question goes away by itself.
        val phone = Atlas().plus(Found("Reus", "Tarragona, España", 41.15, 1.11, "Europe/Madrid"), 5).run { prefer(places.first().id, 6) }
        assertTrue(store.merge(phone))
        save("Reus", id = phone.home!!)
        wait(80)
        shot("watch-from-phone")
        assertEquals(phone.home, store.shown.value.home)
        assertTrue(same(asking, shot("watch-from-phone")) < 0.7f)
    }
}

@Config(qualifiers = "es-w228dp-h228dp-round-watch-xhdpi")
class WristPlacesTest : Wrist() {
    @Test fun theNameOpensTheListAndTheStarChangesTheDefault() {
        val reus = Found("Reus", "Tarragona, España", 41.15, 1.11, "Europe/Madrid")
        val oslo = Found("Oslo", "Noruega", 59.91, 10.75, "Europe/Oslo")
        save("Barcelona")
        store.change { a, now -> a.plus(reus, now).plus(oslo, now + 1) }
        save("Reus", id = reus.id, shift = 3f)
        save("Oslo", id = oslo.id, shift = -11f)
        launch()
        val lake = shot("list-before")
        tap(70f, 100f)
        wait(40)
        val list = shot("list")
        assertTrue("the list opens", same(lake, list) < 0.6f)
        // the star of the card in the middle
        crown(0.35f * -1f)
        wait(30)
        shot("list-turned")
        tap(228f, 228f)
        wait(60)
        shot("list-viewed")
        screen.onBackPressedDispatcher.onBackPressed()
        assertTrue(screen.isFinishing)
    }
}

@Config(qualifiers = "es-w228dp-h228dp-round-watch-xhdpi")
class WristStarTest : Wrist() {
    @Test fun theStarIsTheDefaultOnBothDevices() {
        val reus = Found("Reus", "Tarragona, España", 41.15, 1.11, "Europe/Madrid")
        save("Barcelona")
        store.change { a, now -> a.plus(reus, now) }
        save("Reus", id = reus.id, shift = 3f)
        launch()
        tap(70f, 100f)
        wait(40)
        crown(-0.35f)
        wait(30)
        val before = shot("star-before")
        tap(400f, 228f)
        wait(30)
        shot("star-after")
        assertEquals("the default has changed", reus.id, store.shown.value.home)
        assertTrue(same(before, shot("star-after")) > 0.5f)
        // holding a card offers to remove it
        press(120f, 228f)
        wait(20)
        shot("card-held")
        tap(400f, 228f)
        wait(30)
        assertTrue("it is off the list", store.shown.value.atlas.places.isEmpty())
        shot("card-gone")
    }
}

@Config(qualifiers = "es-w228dp-h228dp-round-watch-xhdpi")
class WristPullTest : Wrist() {
    @Test fun pullingTheSceneAsksForNewData() {
        open()
        val calm = shot("pull-before")
        val t = SystemClock.uptimeMillis()
        fun send(action: Int, y: Float) = view.dispatchTouchEvent(MotionEvent.obtain(t, SystemClock.uptimeMillis(), action, 228f, y, 0))
        send(MotionEvent.ACTION_DOWN, 140f)
        for (k in 1..12) { wait(1); send(MotionEvent.ACTION_MOVE, 140f + k * 8f) }
        wait(2)
        shot("pull-half")
        for (k in 1..8) { wait(1); send(MotionEvent.ACTION_MOVE, 236f + k * 8f) }
        wait(2)
        shot("pull-ready")
        send(MotionEvent.ACTION_UP, 300f)
        wait(12)
        shot("pull-turning")
        wait(400)
        // Real weather may have arrived by now, so put the old day back to compare.
        save("Barcelona")
        wait(80)
        assertTrue("the arrow leaves", same(calm, shot("pull-done")) > 0.75f)
    }
}

@Config(qualifiers = "es-w228dp-h228dp-round-watch-xhdpi")
class WristSearchTest : Wrist() {
    @Test fun aPlaceCanBeAddedFromTheWrist() {
        open()
        tap(70f, 100f)
        wait(40)
        crown(-0.35f)
        wait(30)
        shot("add-list")
        // the button in the middle once the list has only one card
        tap(228f, 262f)
        wait(10)
        val asked = shadowOf(screen).nextStartedActivityForResult
        assertTrue("the watch offers speech and keyboard", RemoteInputIntentHelper.isActionRemoteInput(asked.intent))
        val input = RemoteInputIntentHelper.getRemoteInputsExtra(asked.intent)!!.toTypedArray()
        val answer = Intent().also { RemoteInput.addResultsToIntent(input, it, Bundle().apply { putCharSequence(input[0].resultKey, "Vilafranca") }) }
        shadowOf(screen).receiveResult(asked.intent, Activity.RESULT_OK, answer)
        wait(20)
        shot("search-waiting")
        repeat(6) { Thread.sleep(1_000); wait(10) }
        shot("search-found")
        // Without a network there is nothing to choose.
        val there = runCatching { java.net.InetAddress.getByName("geocoding-api.open-meteo.com") }.isSuccess || System.getProperty("https.proxyHost") != null
        org.junit.Assume.assumeTrue(there)
        tap(228f, 236f)
        repeat(12) { Thread.sleep(1_000); wait(10) }
        shot("search-added")
        assertEquals(1, store.shown.value.atlas.places.size)
        assertEquals("adding does not change the default", Atlas.LIVE, store.shown.value.home)
    }
}

/** Asks for the tile the way the system does. */
class TileTest : Wrist() {
    @Test fun theSystemFindsTheTileAndGetsAPicture() {
        val pm = context.packageManager
        val found = pm.queryIntentServices(Intent("androidx.wear.tiles.action.BIND_TILE_PROVIDER").setPackage(context.packageName), PackageManager.GET_META_DATA).single().serviceInfo
        assertEquals(LakeTile::class.java.name, found.name)
        assertEquals("com.google.android.wearable.permission.BIND_TILE_PROVIDER", found.permission)
        assertTrue(found.exported)
        assertEquals("Tarn", found.loadLabel(pm).toString())
        assertTrue("there is a preview", found.metaData.getInt("androidx.wear.tiles.PREVIEW") != 0)

        val client = TestTileClient(LakeTile(), Executor(Runnable::run))
        val watch = DeviceParametersBuilders.DeviceParameters.Builder().setScreenWidthDp(228).setScreenHeightDp(228).setScreenDensity(2f)
            .setScreenShape(DeviceParametersBuilders.SCREEN_SHAPE_ROUND).build()
        fun <T> soon(f: ListenableFuture<T>): T { while (!f.isDone) { Thread.sleep(20); shadowOf(Looper.getMainLooper()).idle() }; return f.get() }
        for (known in listOf(false, true)) {
            if (known) save("Barcelona")
            val tile = soon(client.requestTile(RequestBuilders.TileRequest.Builder().setDeviceConfiguration(watch).build()))
            assertEquals(1, tile.tileTimeline!!.timelineEntries.size)
            val got = soon(client.requestTileResourcesAsync(RequestBuilders.ResourcesRequest.Builder().setVersion(tile.resourcesVersion).setDeviceConfiguration(watch).build()))
            assertEquals(tile.resourcesVersion, got.version)
            val png = got.idToImageMapping.getValue("lake").inlineResource!!.data
            val b = android.graphics.BitmapFactory.decodeByteArray(png, 0, png.size)
            assertEquals(456, b.width)
            assertTrue("small enough to hand over", png.size < 300_000)
            write(b, if (known) "tile-service" else "tile-service-empty")
        }
    }
}

/** With -Ptarn.reel=<folder> this draws a walk through the watch app, frame by frame, thirty a second. */
class ReelTest : Wrist() {
    @Test fun reel() {
        val out = File(System.getProperty("tarn.reel") ?: return).apply { mkdirs() }
        val days = Sample.week(LocalDate.of(2026, 12, 23))
        val scene = days[0].toScene()
        val words = DialWords(context)
        val face = FacePainter(context, 456)
        val lens = face.lens
        val back = Backdrop()
        val director = Director(scene, 18)
        var n = 0
        val b = Bitmap.createBitmap(456, 456, Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        fun run(seconds: Float, each: (Float) -> Unit = {}) {
            val frames = (seconds * 30).toInt()
            for (k in 0 until frames) {
                each((k + 1f) / frames)
                val s = director.step(1 / 30f)
                lens.step(1 / 30f, s.reference, s.moonPhase)
                val now = java.time.LocalDateTime.of(2026, 12, 23, 18, 0)
                face.draw(c, back.paint(s, dev.asanchezbl.tarn.scene.Lens.lift(lens.depth)), s, words.of("Barcelona", days, 0, scene, director.hour, now))
                File(out, "%04d.png".format(n++)).outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
            }
        }
        fun turn(by: Float, seconds: Float) { var was = 0f; run(seconds) { k -> val e = k * k * (3 - 2 * k); lens.crown(by * (e - was)); was = e } }
        fun hours(from: Float, to: Float, seconds: Float) { run(seconds) { k -> director.scrub(from + (to - from) * k * k * (3 - 2 * k)) }; director.settle() }
        lens.suggest(dev.asanchezbl.tarn.scene.Spot.Cottage)
        run(1.2f)
        turn(1f, 1.3f); run(1.2f)
        turn(1f, 1.2f); run(1.8f)
        lens.go(dev.asanchezbl.tarn.scene.Spot.Lake); run(1.4f)
        hours(18f, 15f, 1.2f); run(1.6f)
        turn(-2f, 1.8f); run(0.8f)
        hours(15f, 22f, 2.4f); run(0.8f)
        lens.suggest(dev.asanchezbl.tarn.scene.Spot.Sky)
        turn(2f, 2.2f); run(1.6f)
        lens.go(dev.asanchezbl.tarn.scene.Spot.Reeds); run(2.2f)
        turn(-2f, 1.8f); run(1f)
    }
}
