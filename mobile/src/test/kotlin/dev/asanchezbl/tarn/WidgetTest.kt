package dev.asanchezbl.tarn

import android.app.Activity
import android.app.AlarmManager
import android.app.Application
import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.os.Looper
import android.provider.AlarmClock
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextClock
import android.widget.TextView
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.glance.appwidget.ExperimentalGlanceRemoteViewsApi
import androidx.glance.appwidget.compose
import androidx.test.core.app.ApplicationProvider
import dev.asanchezbl.tarn.forecast.Atlas
import dev.asanchezbl.tarn.forecast.Found
import dev.asanchezbl.tarn.forecast.HourForecast
import dev.asanchezbl.tarn.forecast.Sample
import dev.asanchezbl.tarn.forecast.Snapshot
import dev.asanchezbl.tarn.scene.Edge
import dev.asanchezbl.tarn.scene.SceneDay
import dev.asanchezbl.tarn.scene.Sky
import dev.asanchezbl.tarn.system.Alarms
import dev.asanchezbl.tarn.widget.ClockViews
import dev.asanchezbl.tarn.widget.TarnWidget
import java.io.File
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.ZonedDateTime
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], application = Application::class, qualifiers = "w427dp-h952dp-xxhdpi")
class WidgetTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val zone = ZoneId.systemDefault()

    private fun save(b: Bitmap, name: String) {
        val out = System.getProperty("tarn.shots") ?: return
        File(out).mkdirs()
        File(out, "$name.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @OptIn(ExperimentalGlanceRemoteViewsApi::class)
    private suspend fun render(size: DpSize): View = place(TarnWidget().compose(context, size = size), size)

    private fun place(views: android.widget.RemoteViews, size: DpSize): View {
        // a clock only ticks inside a window
        val screen = Robolectric.buildActivity(Activity::class.java).setup().get()
        val host = FrameLayout(screen)
        host.addView(views.apply(context, host))
        screen.setContentView(host)
        shadowOf(Looper.getMainLooper()).idle()
        val d = context.resources.displayMetrics.density
        val w = (size.width.value * d).toInt()
        val h = (size.height.value * d).toInt()
        host.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY))
        host.layout(0, 0, w, h)
        return host
    }

    private fun shot(v: View) = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888).also { v.draw(Canvas(it)) }

    private fun clickables(v: View, found: MutableList<View> = mutableListOf()): List<View> {
        if (v.visibility != View.VISIBLE) return found
        if (v.hasOnClickListeners()) found += v
        if (v is ViewGroup) for (i in 0 until v.childCount) clickables(v.getChildAt(i), found)
        return found
    }

    private fun install(pkg: String, name: String, vararg filters: IntentFilter) {
        val pm = shadowOf(context.packageManager)
        val activity = ActivityInfo().apply {
            packageName = pkg
            this.name = "$pkg.Main"
            exported = true
            nonLocalizedLabel = name
            applicationInfo = ApplicationInfo().apply { packageName = pkg; nonLocalizedLabel = name; flags = ApplicationInfo.FLAG_INSTALLED }
        }
        pm.addOrUpdateActivity(activity)
        for (f in filters) pm.addIntentFilterForActivity(ComponentName(pkg, activity.name), f)
    }

    private fun launcher() = IntentFilter(Intent.ACTION_MAIN).apply {
        addCategory(Intent.CATEGORY_LAUNCHER)
        addCategory(Intent.CATEGORY_DEFAULT)
    }

    private fun installClock() {
        install("com.example.clock", "Clock", launcher(), IntentFilter(AlarmClock.ACTION_SHOW_ALARMS).apply { addCategory(Intent.CATEGORY_DEFAULT) })
    }

    private fun setAlarm(at: ZonedDateTime) {
        val show = PendingIntent.getActivity(context, 9, Intent(context, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        context.getSystemService(AlarmManager::class.java).setAlarmClock(AlarmManager.AlarmClockInfo(at.toInstant().toEpochMilli(), show), show)
    }

    private fun forecast(place: String = "Vilafranca del Penedès", hours: List<HourForecast>? = null) {
        val days = Sample.week(LocalDate.now(zone)).map {
            it.copy(zone = zone.id, sunrise = 8.23f, sunset = 17.43f, hours = hours ?: it.hours, source = "test", fetchedAt = System.nanoTime())
        }
        Store.of(context).change { a, now -> a.prefer(Atlas.LIVE, now) }
        Store.of(context).save(Snapshot(place, 41.45, 2.21, days))
    }

    @Test fun widgetHasOneTouchColumnPerHour() = runTest {
        forecast("Barcelona")
        val v = render(DpSize(384.dp, 372.dp))
        save(shot(v), "widget-preview")
        val columns = clickables(v).filter { it.width in 28..60 && it.height > 150 }
        assertEquals(24, columns.size)
    }

    /** The picture the launcher shows before the widget is placed: noon in a zone where it is noon right now. */
    @Test fun previewAtNoon() = runTest {
        val there = ZoneOffset.ofHours(12 - ZonedDateTime.now(ZoneOffset.UTC).hour)
        val days = Sample.week(LocalDate.now(there)).map { it.copy(zone = there.id, source = "test", fetchedAt = System.nanoTime()) }
        Store.of(context).change { a, now -> a.prefer(Atlas.LIVE, now) }
        Store.of(context).save(Snapshot("Barcelona", 41.45, 2.21, days))
        save(shot(render(DpSize(392.dp, 206.dp))), "preview-phone")
        RuntimeEnvironment.setQualifiers("+es")
        val v = render(DpSize(392.dp, 206.dp))
        for (id in listOf(R.id.clock_shadow, R.id.clock_time)) v.findViewById<TextView>(id).text = "12:00"
        v.measure(View.MeasureSpec.makeMeasureSpec(v.width, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(v.height, View.MeasureSpec.EXACTLY))
        v.layout(0, 0, v.width, v.height)
        save(shot(v), "preview-phone-es")
    }

    @Test fun theClockTicksAndOpensTheClockApp() = runTest {
        installClock()
        forecast()
        setAlarm(ZonedDateTime.now(zone).plusHours(9))
        val v = render(DpSize(316.dp, 400.dp))
        save(shot(v), "clock-strip")
        val clock = v.findViewById<TextClock>(R.id.clock_time)
        assertNotNull(clock)
        assertTrue("shows ${clock.text}", clock.text.matches(Regex("\\d{1,2}:\\d\\d")))
        assertEquals(View.VISIBLE, v.findViewById<View>(R.id.alarm).visibility)

        fun opened(id: Int): Intent {
            v.findViewById<View>(id).performClick()
            return shadowOf(context as Application).nextStartedActivity
        }
        assertEquals("com.example.clock", opened(R.id.clock).component?.packageName)
        // anywhere on the scene opens the app
        clickables(v).first { it.width > 800 }.performClick()
        assertEquals(MainActivity::class.java.name, shadowOf(context as Application).nextStartedActivity.component?.className)
        val alarms = opened(R.id.alarm)
        assertEquals(AlarmClock.ACTION_SHOW_ALARMS, alarms.action)
        assertEquals("com.example.clock", alarms.component?.packageName)
        // the clock is a comfortable target: 48 dp at three pixels per dp
        assertTrue(v.findViewById<View>(R.id.clock).run { width >= 144 && height >= 144 })
    }

    @Test fun clockFitsEverySizeAndTemperature() = runTest {
        installClock()
        setAlarm(ZonedDateTime.now(zone).plusHours(9))
        for ((name, size) in listOf("short" to DpSize(384.dp, 350.dp), "middle" to DpSize(384.dp, 408.dp), "tall" to DpSize(384.dp, 470.dp), "small" to DpSize(300.dp, 250.dp))) {
            forecast()
            save(shot(render(size)), "clock-$name")
        }
        forecast("San Sebastián de los Reyes", List(24) { HourForecast(-12f + it * 0.01f, Sky.Snow, 1f, 0f) })
        val v = render(DpSize(384.dp, 350.dp))
        save(shot(v), "clock-cold")
        assertTrue(v.findViewById<View>(R.id.clock_row).right < v.width)
    }

    @Test fun clocksAtEveryLight() {
        val words = Words(context)
        val size = DpSize(384.dp, 408.dp)
        for ((w, h) in listOf(1152 to 1224, 1152 to 1050)) for (hour in listOf(7, 9, 12, 15, 19, 22)) {
            val p = CardPainter(context, w, h, CardPainter.WITH_CLOCK)
            val c = Caption("Barcelona", words.sky(SceneDay.Reference, hour), words.hour(hour), List(4) { words.hour(it * 6) })
            val spot = p.clockSpot(SceneDay.Reference.degrees(hour), ClockViews.pen(), "7:00")
            val s = p.still(SceneDay.Reference, hour, c, spot)
            val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(b)
            p.draw(s, c, canvas, spot)
            place(ClockViews.build(context, p, spot, s.palette, "7:00"), size).draw(canvas)
            save(b, "light-$h-$hour")
        }
    }

    /** The size it is meant for, five columns by two rows, in everything that can happen to it. */
    @Test @Config(sdk = [36], application = Application::class, qualifiers = "es-w427dp-h952dp-xxhdpi")
    fun fiveByTwo() = runTest {
        installClock()
        val size = DpSize(392.dp, 206.dp)
        save(shot(render(size)), "five-empty")
        setAlarm(ZonedDateTime.now(zone).plusDays(3))
        forecast("Santa Perpètua de Mogoda")
        val v = render(size)
        save(shot(v), "five-now")
        assertEquals("an hour under every finger", 24, clickables(v).count { it.width in 28..60 && it.height > 120 })
        assertTrue("the clock can be tapped", v.findViewById<View>(R.id.clock).run { width >= 144 && height >= 100 })
        forecast("San Sebastián de los Reyes", List(24) { HourForecast(-12f + it * 0.01f, Sky.Snow, 1f, 0f) })
        val cold = render(size)
        save(shot(cold), "five-cold")
        assertTrue(cold.findViewById<View>(R.id.clock_row).right < cold.width - 180 * 3)
        // the four column size, and the smallest height the system may give two rows
        save(shot(render(DpSize(310.dp, 206.dp))), "four-cold")
        save(shot(render(DpSize(392.dp, 150.dp))), "five-flat")
    }

    /** Two rows high and three to five columns wide, on several grids. */
    @Test fun lowCards() {
        val words = Words(context)
        for ((w, h) in listOf(392 to 206, 392 to 240, 310 to 206, 232 to 206, 392 to 330)) for (hour in listOf(3, 7, 9, 12, 15, 18, 19, 22)) {
            val p = CardPainter(context, w * 3, h * 3, CardPainter.WITH_CLOCK)
            val c = Caption("Barcelona", words.sky(SceneDay.Reference, hour), words.hour(hour), List(4) { words.hour(it * 6) })
            val spot = p.clockSpot(SceneDay.Reference.degrees(hour), ClockViews.pen(), "7:00".takeIf { hour % 2 == 1 })
            val s = p.still(SceneDay.Reference, hour, c, spot)
            val b = Bitmap.createBitmap(w * 3, h * 3, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(b)
            p.draw(s, c, canvas, spot)
            place(ClockViews.build(context, p, spot, s.palette, "7:00".takeIf { hour % 2 == 1 }), DpSize(w.dp, h.dp)).draw(canvas)
            save(b, "low-$w-$h-$hour")
        }
    }

    /** The ways a card can end against the wallpaper. */
    @Test fun edges() {
        val words = Words(context)
        for (edge in Edge.entries) for ((w, h) in listOf(392 to 206, 392 to 400)) for (hour in listOf(3, 9, 12, 19)) {
            val p = CardPainter(context, w * 3, h * 3, CardPainter.WITH_CLOCK, edge, 28f * 3)
            val c = Caption("Barcelona", words.sky(SceneDay.Reference, hour), words.hour(hour), List(4) { words.hour(it * 6) })
            val spot = p.clockSpot(SceneDay.Reference.degrees(hour), ClockViews.pen(), null)
            val s = p.still(SceneDay.Reference, hour, c, spot)
            val b = Bitmap.createBitmap(w * 3, h * 3, Bitmap.Config.ARGB_8888)
            p.draw(s, c, Canvas(b), spot)
            assertEquals("the corner is clear", if (edge == Edge.Plain) 255 else 0, b.getPixel(3, 3) ushr 24)
            if (edge == Edge.Line) assertEquals("black all around", Color.BLACK, b.getPixel(b.width / 2, 5))
            assertEquals("the lake is not", 255, b.getPixel(b.width / 2, b.height - 90) ushr 24)
            place(ClockViews.build(context, p, spot, s.palette, null), DpSize(w.dp, h.dp)).draw(Canvas(b))
            save(b, "edge-${edge.name.lowercase()}-$h-$hour")
        }
    }

    @Test fun alarmText() {
        val now = ZonedDateTime.of(2026, 12, 23, 22, 0, 0, 0, zone)
        fun at(day: Int, hour: Int) = Alarms.text(context, ZonedDateTime.of(2026, 12, day, hour, 5, 0, 0, zone), now)
        assertEquals("7:05 am", at(24, 7))
        assertEquals("Mon 7:05 am", at(28, 7))
        assertNull(at(23, 7))
        assertNull(Alarms.next(context))
    }

    @Test fun cardsForEveryHour() {
        val words = Words(context)
        val p = CardPainter(context, 1152, 1186)
        val day = SceneDay.Reference
        for (h in listOf(7, 12, 15, 19, 22)) {
            val b = Bitmap.createBitmap(p.width, p.height, Bitmap.Config.ARGB_8888)
            val c = Caption("Barcelona", words.sky(day, h), words.hour(h), List(4) { words.hour(it * 6) })
            p.draw(p.still(day, h, c, null), c, Canvas(b))
            save(b, "card-$h")
        }
        assertEquals("Sunset 8:02 pm", words.sky(day, 19))
        assertEquals("Heavy rain", words.sky(day, 15))
    }

    @Test @Config(sdk = [36], application = Application::class, qualifiers = "es-w427dp-h952dp-xxhdpi")
    fun spanishFits() = runTest {
        installClock()
        forecast("San Sebastián de los Reyes")
        setAlarm(ZonedDateTime.now(zone).plusDays(3))
        save(shot(render(DpSize(384.dp, 350.dp))), "clock-es")
    }

    @Test fun theWidgetFollowsTheDefaultPlace() = runTest {
        // nothing chosen yet: an invitation, and no numbers
        save(shot(render(DpSize(384.dp, 372.dp))), "widget-empty")
        forecast("Barcelona")
        val store = Store.of(context)
        val reus = Found("Reus", "Tarragona, España", 41.156, 1.107, "Europe/Madrid")
        store.change { a, now -> a.plus(reus, now).prefer(reus.id, now + 1) }
        // chosen, but its forecast is still on the way
        save(shot(render(DpSize(384.dp, 372.dp))), "widget-waiting")
        assertEquals("Reus", store.shown.value.place(store.shown.value.home).name)
        store.save(store.shown.value.forecasts.getValue(Atlas.LIVE).copy(place = "Reus", id = reus.id))
        store.change { a, now -> a.minus(reus.id, now + 2) }
        assertNull("its forecast goes with it", store.shown.value.forecasts[reus.id])
        assertNull("nothing left to call home", store.shown.value.home)
    }
}
