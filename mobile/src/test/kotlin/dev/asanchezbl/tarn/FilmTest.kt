package dev.asanchezbl.tarn

import android.app.Activity
import android.app.AlarmManager
import android.app.Application
import android.app.PendingIntent
import android.appwidget.AppWidgetHostView
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.os.Looper
import android.os.Parcel
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings
import android.util.SizeF
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.RemoteViews
import android.widget.TextView
import androidx.compose.remote.core.RcPlatformServices
import androidx.compose.remote.creation.RemoteComposeWriter
import androidx.test.core.app.ApplicationProvider
import dev.asanchezbl.tarn.forecast.Atlas
import dev.asanchezbl.tarn.forecast.HourForecast
import dev.asanchezbl.tarn.forecast.Sample
import dev.asanchezbl.tarn.forecast.Snapshot
import dev.asanchezbl.tarn.scene.Edge
import dev.asanchezbl.tarn.scene.Sky
import dev.asanchezbl.tarn.widget.ClockViews
import dev.asanchezbl.tarn.widget.Document
import dev.asanchezbl.tarn.widget.Film
import dev.asanchezbl.tarn.widget.Inkwell
import dev.asanchezbl.tarn.widget.Moment
import dev.asanchezbl.tarn.widget.PickHour
import dev.asanchezbl.tarn.widget.Take
import dev.asanchezbl.tarn.widget.TarnWidget
import dev.asanchezbl.tarn.widget.Trouble
import java.io.File
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadows.ShadowViewGroup

/** The moving widget, played by the very player that comes with Android. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], application = Application::class, qualifiers = "w427dp-h952dp-xxhdpi", shadows = [RealHost::class, Courier::class])
open class FilmTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val zone = ZoneId.systemDefault()
    private val five = SizeF(392f, 206f)

    @After fun tidy() { Courier.sent.clear(); Courier.options = Bundle(); Courier.refuse = false }

    private fun save(b: Bitmap, name: String) {
        val out = System.getProperty("tarn.shots") ?: return
        File(out).mkdirs()
        File(out, "$name-${Build.VERSION.SDK_INT}.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun forecast(hours: List<HourForecast>? = null) {
        val days = Sample.week(LocalDate.now(zone)).map { it.copy(zone = zone.id, hours = hours ?: it.hours, source = "test", fetchedAt = System.nanoTime()) }
        Store.of(context).change { a, now -> a.prefer(Atlas.LIVE, now) }
        Store.of(context).save(Snapshot("Barcelona", 41.45, 2.21, days))
    }

    private fun alarm(hours: Long = 9) {
        val show = PendingIntent.getActivity(context, 9, Intent(context, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        context.getSystemService(AlarmManager::class.java).setAlarmClock(AlarmManager.AlarmClockInfo(System.currentTimeMillis() + hours * 3_600_000, show), show)
    }

    private fun take(size: SizeF = five, hour: Int? = null, edge: Edge = Edge.Line) =
        Take.of(context, Moment.of(context, Store.of(context).shown.value, hour), size, edge)

    private val screen by lazy { Robolectric.buildActivity(Activity::class.java).setup().get() }

    private fun place(views: RemoteViews, w: Int, h: Int): FrameLayout {
        // the player only runs inside a window
        val host = FrameLayout(screen)
        screen.setContentView(FrameLayout(screen).apply { addView(host, w, h) })
        host.addView(views.apply(context, host))
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(listOf(w, h), listOf(host.width, host.height))
        return host
    }

    /** What a launcher puts a widget in. */
    private fun host(w: Int, h: Int) = AppWidgetHostView(screen).also { host ->
        screen.setContentView(FrameLayout(screen).apply { addView(host, w, h) })
    }.apply {
        setAppWidget(7, AppWidgetProviderInfo().also { i ->
            i.provider = ComponentName(context, "Widget")
            AppWidgetProviderInfo::class.java.getField("providerInfo").set(i, ActivityInfo().apply { nonLocalizedLabel = "Tarn"; applicationInfo = context.applicationInfo; packageName = context.packageName })
        })
        setPadding(0, 0, 0, 0)
    }

    private fun shot(v: View) = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888).also { v.draw(Canvas(it)) }

    private fun Bitmap.pixels() = IntArray(width * height).also { getPixels(it, 0, width, 0, 0, width, height) }

    private fun all(v: View, name: String): List<View> =
        (if (v.javaClass.simpleName == name) listOf(v) else emptyList()) + ((v as? ViewGroup)?.let { g -> (0 until g.childCount).flatMap { all(g.getChildAt(it), name) } }.orEmpty())

    private fun player(v: View) = all(v, "RemoteComposePlayer").singleOrNull()

    /** Android 16 asks Java for the time, and later versions ask Android, whose clock stands still in a test until it is moved. */
    private val tame = Build.VERSION.SDK_INT > 36
    private fun now() = if (tame) SystemClock.uptimeMillis() else LocalTime.now().run { minute * 60_000L + second * 1000 + nano / 1_000_000 }
    private fun pass(ms: Long) = if (tame) shadowOf(Looper.getMainLooper()).idleFor(ms, TimeUnit.MILLISECONDS) else Thread.sleep(ms)

    /** What the card should look like at picture [i] of the film, but for the clock. */
    private fun expected(t: Take, i: Int, seconds: Int): IntArray {
        val p = t.painter(context)
        val spot = p.clockSpot(t.moment.day.degrees(t.moment.hour), ClockViews.pen(), t.moment.alarm)
        val still = p.still(t.moment.day, t.moment.hour, t.moment.caption, spot)
        val art = IntArray(p.artW * p.artH)
        p.paint(still.copy(time = if (i == 0) seconds.toFloat() else i / 8f), art, seconds.toFloat())
        val b = Bitmap.createBitmap(t.width, t.height, Bitmap.Config.ARGB_8888)
        for (y in 0 until t.height) for (x in 0 until t.width) b.setPixel(x, y, art[(y - p.top) / p.scale * p.artW + (x - p.left) / p.scale])
        p.letters(still, t.moment.caption, Canvas(b), spot)
        return b.pixels()
    }

    private fun apart(p: Int, q: Int) =
        maxOf(kotlin.math.abs(Color.red(p) - Color.red(q)), kotlin.math.abs(Color.green(p) - Color.green(q)), kotlin.math.abs(Color.blue(p) - Color.blue(q)), kotlin.math.abs(Color.alpha(p) - Color.alpha(q)))

    /** How many pixels differ by more than [by], outside the row of the clock when [clock] is given. */
    private fun off(a: IntArray, b: IntArray, width: Int, clock: Rect? = null, by: Int = 2) = a.indices.count { k -> clock?.contains(k % width, k / width) != true && apart(a[k], b[k]) > by }

    /** Where the clock and the alarm are. */
    private fun clockRow(host: View, w: Int): Rect = all(host, "ClickAreaView").filter { it.contentDescription == context.getString(R.string.clock) || it.contentDescription.startsWith("Alarm") }
        .fold(Rect()) { r, v -> r.apply { union(v.left, v.top, v.right, v.bottom) } }.apply { right = minOf(right, w) }

    @Test fun androidPlaysTheRightPictureAtTheRightTime() {
        forecast()
        for (edge in listOf(Edge.Line, Edge.Fade)) for (hour in listOf(12, 15)) {
            val t = take(hour = hour, edge = edge)
            val host = place(Film.views(context, Film.make(context, t)!!, 7), t.width, t.height)
            assertNotNull("the player of this Android", player(host))
            val clock = clockRow(host, t.width)
            assertTrue("$clock", clock.width() in t.width / 5..t.width / 2 && clock.height() in t.height / 8..t.height / 3)
            // On some versions the clock cannot be stopped, so look which picture was due just before and just after.
            fun due() = (now() % 3_600_000 / 125 % 40).toInt()
            repeat(3) {
                val before = due()
                val seen = shot(host).pixels()
                val after = due()
                val wrong = setOf(before, after).minOf { off(expected(t, it, 5), seen, t.width, clock) }
                if (wrong > 0) { save(shot(host), "film-wrong"); save(Bitmap.createBitmap(expected(t, before, 5), t.width, t.height, Bitmap.Config.ARGB_8888), "film-right") }
                assertEquals("$edge at $hour, picture $before", 0, wrong)
                pass(310)
            }
            if (edge == Edge.Line) save(shot(host), "film-$hour")
        }
    }

    /** The clock in the document next to the one Android draws, which it takes over from. */
    @Test fun theClockTellsTheSameTimeAsAndroid() {
        forecast()
        val today = LocalDate.now(zone).atStartOfDay(zone).toInstant().toEpochMilli()
        // This clock only goes forward, so every time gets a day of its own.
        var day = 0
        val times = if (tame) listOf(5, 9 * 60 + 59, 10 * 60, 12 * 60 + 34, 13 * 60 + 7, 20 * 60 + 12, 23 * 60 + 48) else listOf(null)
        for (whole in listOf("24", "12")) for (size in listOf(five, SizeF(387f, 322f), SizeF(384f, 470f))) for (minute in if (size == five) times else times.take(2)) {
            Settings.System.putString(context.contentResolver, Settings.System.TIME_12_24, whole)
            SystemClock.setCurrentTimeMillis(if (minute == null) LocalDateTime.now().atZone(zone).toInstant().toEpochMilli() else today + (++day * 1440L + minute) * 60_000 + 1_000)
            alarm()
            val t = take(size, hour = 12)
            assertEquals(whole == "24", t.moment.whole)
            val android = place(TarnWidget.still(context, t, 7), t.width, t.height)
            minute?.let { assertEquals(if (whole == "24") "%d:%02d".format(it / 60, it % 60) else "%d:%02d".format((it / 60 + 11) % 12 + 1, it % 60), android.findViewById<TextView>(R.id.clock_time).text.toString()) }
            val right = shot(android)
            val mine = shot(place(Film.views(context, Film.still(context, t), 7), t.width, t.height))
            System.gc()
            val wrong = off(right.pixels(), mine.pixels(), t.width, by = 90)
            val name = "clock-$whole-${size.height.toInt()}-${minute ?: "now"}"
            println("film $name differs in $wrong pixels")
            save(mine, name)
            if (wrong > 60) save(right, "$name-right")
            assertTrue("$name: $wrong", wrong <= 60)
        }
    }

    @Test fun theDocumentIsWhatTheLibraryWouldWrite() {
        val png = Inkwell().run { png(byteArrayOf(of(Color.RED), of(Color.BLUE), of(0), of(Color.RED)), 2) }
        BitmapFactory.decodeByteArray(png, 0, png.size).run {
            assertEquals(listOf(Color.RED, Color.BLUE, 0, Color.RED), listOf(getPixel(0, 0), getPixel(1, 0), getPixel(0, 1), getPixel(1, 1)))
        }
        for (looks in listOf(0, 20)) {
            val mine = Document(300, 200, looks).run {
                val a = picture(2, 2, png)
                val f = sum(Document.SECOND, 8f, Document.TIMES, 40f, Document.MODULO, Document.FLOOR)
                val g = sum(f, 5f, Document.OVER, 7f, Document.PLUS)
                val h = sum(Document.MINUTE, 1f, Document.LEAST, 2f, Document.MINUS)
                smooth(false)
                draw(a, f, g, 2f, 2f, -3f, h, 27f, 44f)
                smooth(true)
                tap(77, "Alarma a las 7:00 \u00b7 mañana", 1, 2, 30, 40)
                tap(78, "nowhere", 30, 2, 30, 40)
                bytes()
            }
            fun tag(k: Int, v: Any) = RemoteComposeWriter.hTag(k.toShort(), v)
            val theirs = (if (looks == 0) RemoteComposeWriter(RcPlatformServices.None, 6, tag(5, 300), tag(6, 200)) else RemoteComposeWriter(RcPlatformServices.None, 7, tag(5, 300), tag(6, 200), tag(8, looks), tag(14, 258))).run {
                setRootContentBehavior(0, 34, 2, 5)
                val a = addBitmap(2, 2, png)
                val f = floatExpression(floatArrayOf(Document.SECOND, 8f, Document.TIMES, 40f, Document.MODULO, Document.FLOOR), null)
                val g = floatExpression(floatArrayOf(f, 5f, Document.OVER, 7f, Document.PLUS), null)
                val h = floatExpression(floatArrayOf(Document.MINUTE, 1f, Document.LEAST, 2f, Document.MINUS), null)
                getRcPaint().setFilterBitmap(false).commit()
                drawScaledBitmap(a, f, g, 2f, 2f, -3f, h, 27f, 44f, 6, 1f, null)
                getRcPaint().setFilterBitmap(true).commit()
                addClickArea(77, "Alarma a las 7:00 \u00b7 mañana", 1f, 2f, 30f, 40f, null)
                encodeToByteArray()
            }
            assertArrayEquals("$looks", theirs, mine)
        }
    }

    private fun options(vararg sizes: SizeF) { Courier.options = Bundle().apply { putParcelableArrayList(AppWidgetManager.OPTION_APPWIDGET_SIZES, ArrayList(sizes.toList())) } }

    /** Everything the launcher is handed by an update, in the order it arrives. */
    private fun sent(atOnce: Boolean = false): List<RemoteViews> = runBlocking {
        Courier.sent.clear()
        TarnWidget.update(context, 7, atOnce)
        Courier.sent.toList()
    }

    /** From the update of the app to the screen, in the view and at the size of a real phone, in turn on the main thread and on another. */
    @Test fun theLauncherGetsTheWholeWidgetAsOneFilm() {
        val (w, h) = 1161 to 966
        options(SizeF(387f, 322f), SizeF(700f, 180f))
        for (background in listOf(false, true)) {
            val pool = Executors.newSingleThreadExecutor()
            val host = host(w, h).apply { if (background) setExecutor(pool) }
            fun show(v: RemoteViews) {
                host.updateAppWidget(v)
                repeat(5) { pool.submit {}.get(); shadowOf(Looper.getMainLooper()).idle() }
                assertTrue("the film is not inside of anything", host.childCount == 1 && host.getChildAt(0).let { it === player(host) || player(host) == null })
            }
            forecast()
            val first = sent(atOnce = true)
            assertEquals("a card that stands still, then the film", 2, first.size)
            show(first[0])
            assertNotNull(player(host))
            val still = shot(host)
            show(first[1])
            assertEquals("as large as the widget", listOf(w, h), listOf(player(host)!!.width, player(host)!!.height))
            val moving = shot(host)
            save(moving, "film-widget")
            assertTrue("only what moves is different", off(still.pixels(), moving.pixels(), w) in 1..w * h / 4)
            assertEquals("no wait the second time", 1, sent(atOnce = true).size)

            // the next hour arrives while this one plays
            val old = player(host)
            forecast(List(24) { HourForecast(3f, Sky.Snow, 1f, 0f) })
            show(sent().single())
            assertTrue("a new one, and only one", player(host).let { it != null && it !== old })
            save(shot(host), "film-snow")

            Store.of(context).move(false)
            show(sent(atOnce = true).single())
            assertNull("standing still again", player(host))
            assertNotNull(host.findViewById<View>(R.id.clock_time))
            save(shot(host), "film-off")
            Store.of(context).move(true)
            show(sent().single())
            assertNotNull("and moving again", player(host))
        }
    }

    /** Whatever a launcher or a version of Android has against the film, there is always the card that stands still. */
    @Test fun aRefusedFilmLeavesTheStillCard() {
        forecast()
        options(five)
        Courier.refuse = true
        val v = sent(atOnce = true).single()
        assertNull(player(place(v, 1176, 618)))
        assertTrue(Trouble.last(context)!!.startsWith("no films here (Android "))
        Courier.refuse = false
        assertEquals(1, sent().size)
        assertNull("all is well again", Trouble.last(context))
    }

    @Test fun everyPlaceToTapDoesItsPart() {
        forecast()
        alarm()
        options(SizeF(387f, 322f))
        val host = place(sent().single(), 1161, 966)
        Courier.sent.clear()
        val areas = all(host, "ClickAreaView")
        val seen = areas.map { Rect(it.left, it.top, it.right, it.bottom) }
        for ((i, a) in seen.withIndex()) for (b in seen.drop(i + 1)) assertFalse("$a on $b", Rect.intersects(a, b))
        val columns = seen.filter { it.bottom == 966 }.sortedBy { it.left }
        assertEquals(24, columns.size)
        assertTrue("$columns", columns.all { it.width() in 28..60 && it.height() > 150 } && columns.zipWithNext().all { (a, b) -> a.right == b.left })
        val app = context as Application
        fun opened(text: String): Intent? { areas.first { text in it.contentDescription }.performClick(); return shadowOf(app).nextStartedActivity }
        assertEquals(MainActivity::class.java.name, opened(context.getString(R.string.open_app))?.component?.className)
        assertNotNull("without a clock app Tarn itself opens", opened("Clock"))
        assertNotNull(opened("Alarm at"))

        // three in the morning, and then the same hour again
        val three = areas.first { it.left == columns[3].left && it.bottom == 966 }
        three.performClick()
        val tap = shadowOf(app).broadcastIntents.last { it.component?.className == PickHour::class.java.name }
        assertEquals(3, tap.getIntExtra("hour", -1))
        fun until(what: String, done: () -> Boolean) {
            val end = System.nanoTime() + 20_000_000_000
            while (!done()) { assertTrue(what, System.nanoTime() < end); shadowOf(Looper.getMainLooper()).idle(); Thread.sleep(20) }
        }
        val prefs = context.getSharedPreferences("widget", Context.MODE_PRIVATE)
        // Android delivers the tap by itself, and the card goes ahead of its film
        until("picked") { prefs.getInt("hour-7", -1) == 3 }
        until("sent") { Film.ready(take(SizeF(387f, 322f), hour = 3)) && Courier.sent.size >= 2 }
        val picked = shot(place(Courier.sent.last(), 1161, 966)).pixels()
        val asked = take(SizeF(387f, 322f), hour = 3)
        if (tame) assertEquals("the card of that hour", 0, off(shot(place(Film.views(context, Film.make(context, asked)!!, 7), 1161, 966)).pixels(), picked, 1161))
        Courier.sent.clear()
        PickHour().onReceive(context, tap)
        assertEquals("back to now", -1, prefs.getInt("hour-7", -1))
        until("sent back") { Courier.sent.isNotEmpty() }
    }

    @Test fun everySizeAndSkyFits() {
        val skies = listOf(Sky.Clear, Sky.Fog, Sky.HeavyRain, Sky.Thunder, Sky.Snow)
        alarm()
        for (size in listOf(five, SizeF(300f, 150f), SizeF(387f, 322f), SizeF(411f, 700f), SizeF(780f, 300f))) for (sky in skies) {
            forecast(List(24) { HourForecast(8f, sky, 1f, 9f) })
            val t = take(size, 13)
            val at = System.nanoTime()
            val film = Film.shoot(context, t, limited = true)
            assertNotNull("$size $sky", film)
            println("film $size $sky ${film!!.size / 1024} KB ${(System.nanoTime() - at) / 1_000_000} ms")
            assertTrue("${film.size} bytes", film.size < 900_000)
        }
    }

    /** The one edge that is not cut on the pixels of the art. */
    @Test fun aPlainCardIsAsRoundAsAndroidWantsIt() {
        forecast()
        val t = take(edge = Edge.Plain)
        val b = shot(place(Film.views(context, Film.make(context, t)!!, 7), t.width, t.height))
        save(b, "film-plain")
        val r = context.resources.getDimension(android.R.dimen.system_app_widget_background_radius).toInt()
        assertTrue(r > 20)
        for ((x, y) in listOf(0 to 0, t.width - 1 to 0, 0 to t.height - 1, t.width - 1 to t.height - 1)) assertEquals(0, b.getPixel(x, y))
        val inside = (r * 0.36f).toInt()
        assertEquals(255, b.getPixel(inside, inside) ushr 24)
        assertEquals(255, b.getPixel(t.width - 1 - inside, t.height - 1 - inside) ushr 24)
        assertEquals(255, b.getPixel(t.width / 2, 0) ushr 24)
    }

    @Test fun itRestsWhenThePhoneSavesPower() {
        assertTrue(Film.wanted(context))
        val power = shadowOf(context.getSystemService(PowerManager::class.java))
        power.setIsPowerSaveMode(true)
        assertFalse(Film.wanted(context))
        power.setIsPowerSaveMode(false)
        assertTrue(Film.wanted(context))
    }

    /** With -Ptarn.reel=<folder> this saves the widget as the player shows it, picture by picture. */
    @Test fun reel() {
        val out = File(System.getProperty("tarn.reel")?.takeIf { tame } ?: return, "widget").apply { mkdirs() }
        forecast()
        val today = LocalDate.now(zone).atStartOfDay(zone).toInstant().toEpochMilli()
        for (hour in listOf(12, 15, 19, 22)) {
            SystemClock.setCurrentTimeMillis(today + (hour * 60 + 24) * 60_000L)
            val t = take(hour = hour)
            val host = place(Film.views(context, Film.make(context, t)!!, 7), t.width, t.height)
            val start = now() - now() % 5000 + 5000
            repeat(40) { i ->
                pass(start + i * 125 + 10 - now())
                shot(host).let { b -> File(out, "%02d-%02d.png".format(hour, i)).outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) } }
            }
        }
    }
}

/** Robolectric comes with a stand-in for the view launchers put widgets in. This one leaves everything to Android's own. */
@Implements(AppWidgetHostView::class)
class RealHost : ShadowViewGroup()

/** Takes what the app hands to the launcher, the way it arrives there. With [refuse] it does not accept films. */
@Implements(AppWidgetManager::class)
class Courier {
    @Implementation fun getAppWidgetOptions(id: Int): Bundle = options

    @Implementation fun getAppWidgetIds(provider: ComponentName): IntArray = intArrayOf(7)

    @Implementation fun updateAppWidget(id: Int, views: RemoteViews) {
        val film = RemoteViews::class.java.getDeclaredMethod("hasDrawInstructions").apply { isAccessible = true }.invoke(views) as Boolean
        require(!(refuse && film)) { "no films here" }
        val parcel = Parcel.obtain()
        views.writeToParcel(parcel, 0)
        parcel.setDataPosition(0)
        sent += RemoteViews(parcel)
        parcel.recycle()
    }

    companion object {
        val sent: MutableList<RemoteViews> = java.util.Collections.synchronizedList(mutableListOf())
        var options = Bundle()
        var refuse = false
    }
}

/** The same on Android 17, whose player is a newer one with limits of its own. */
@Config(sdk = [37], application = Application::class, qualifiers = "w427dp-h952dp-xxhdpi", shadows = [RealHost::class, Courier::class])
class FilmOnNextAndroidTest : FilmTest()
