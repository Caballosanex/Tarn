package dev.asanchezbl.tarn.widget

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Build
import android.os.PowerManager
import android.util.Log
import android.util.LruCache
import android.widget.RemoteViews
import androidx.annotation.RequiresApi
import androidx.annotation.VisibleForTesting
import dev.asanchezbl.tarn.Bell
import dev.asanchezbl.tarn.R
import dev.asanchezbl.tarn.scene.Edge
import dev.asanchezbl.tarn.system.Apps
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.util.zip.CRC32
import java.util.zip.Deflater
import kotlin.math.ceil
import kotlin.math.roundToInt

/**
 * The card on the widget as a film. An app cannot draw on the home screen, it can only hand things over. So all the
 * pictures of a few seconds that repeat go to the launcher at once, in a document that says which one to show when.
 * Android 16 and later have a player for it, which stops by itself when the home screen is out of sight.
 *
 * Android does not let such a document sit among ordinary views. So it is the whole widget: the clock, the alarm and
 * the places to tap are in it too.
 */
internal object Film {
    /** Pictures per second, like the lake on the watch face. */
    const val PACE = 8

    /** How often the player looks which picture is due. More often than [PACE], so that none comes late or is left out. */
    private const val LOOKS = 20

    /** Lengths that go into an hour without a rest, because the player counts the seconds of the hour. The first suits the waves best. */
    private val ROUNDS = intArrayOf(5, 4, 3, 2)

    /** Android 17 shows no document with more than 20 MB of pictures. */
    private const val ROOM = 17_000_000L

    /** A picture wider or higher than this may not fit the graphics memory of a phone. */
    private const val WIDEST = 4096

    private val done = LruCache<Take, ByteArray>(6)

    val possible: Boolean get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA

    /** Not while the phone saves battery, nor for someone who has turned animations off. */
    fun wanted(context: Context): Boolean =
        possible && ValueAnimator.areAnimatorsEnabled() && !context.getSystemService(PowerManager::class.java).isPowerSaveMode

    /** True when the film has been made before. */
    fun ready(take: Take): Boolean = done[take] != null

    /** Makes the film. Takes a good part of a second. [goOn] is asked between pictures and may throw. Null when nothing moves, or it would be too large. */
    fun make(context: Context, take: Take, goOn: () -> Unit = {}): ByteArray? =
        done[take] ?: shoot(context, take, limited(), goOn)?.also { done.put(take, it) }

    /** The same card with a clock that goes and nothing else that moves. It is quick to make. */
    fun still(context: Context, take: Take): ByteArray = Stage(context, take).run {
        val inks = Inkwell()
        val px = IntArray(w * h)
        painter.paint(state, px)
        document(limited()) { drawArt(picture(w, h, inks.png(ByteArray(w * h) { inks.of(px[it]) }, w)), 0f, 0f, w, h, 0, 0) }
    }

    /** What the launcher gets: the document, and what a tap on each of its places does. */
    @RequiresApi(Build.VERSION_CODES.BAKLAVA)
    fun views(context: Context, film: ByteArray, id: Int): RemoteViews {
        val v = RemoteViews(RemoteViews.DrawInstructions.Builder(listOf(film)).build())
        val open = TarnWidget.open(context)
        val apps = Apps(context)
        v.setOnClickPendingIntent(R.id.open, open)
        v.setOnClickPendingIntent(R.id.picture, open)
        v.setOnClickPendingIntent(R.id.clock, apps.clock() ?: open)
        v.setOnClickPendingIntent(R.id.alarm, apps.alarms() ?: open)
        for ((hour, column) in TarnWidget.COLUMNS.withIndex()) v.setOnClickPendingIntent(column, TarnWidget.pick(context, id, hour))
        return v
    }

    /** Whether the player can be told how often to look. The one in Android 16 cannot. */
    private fun limited() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA && RemoteViews.DrawInstructions.getSupportedVersion() >= 7

    /** Paints the pictures and writes the document. [limited] is for players that can be told how often to look. */
    @VisibleForTesting
    fun shoot(context: Context, take: Take, limited: Boolean, goOn: () -> Unit = {}): ByteArray? = Stage(context, take).run {
        val seconds = ROUNDS.firstOrNull { (it * PACE + 1L) * w * h * 4 < ROOM } ?: return null
        val inks = Inkwell()
        val px = IntArray(w * h)
        painter.paint(state, px)
        val ground = ByteArray(w * h) { inks.of(px[it]) }
        // Only what moves goes on the film. Everything else is the same in every picture and stays clear.
        val moves = BooleanArray(w * h)
        val frames = List(seconds * PACE) { i ->
            goOn()
            // The very first moment is the end of the round before. Time 0 would mean a still.
            painter.paint(state.copy(time = if (i == 0) seconds.toFloat() else i / PACE.toFloat()), px, seconds.toFloat())
            ByteArray(w * h) { p -> inks.of(px[p]).also { if (it != ground[p]) moves[p] = true } }
        }
        var x0 = w; var y0 = h; var x1 = 0; var y1 = 0
        for (p in moves.indices) if (moves[p]) {
            val x = p % w; val y = p / w
            x0 = minOf(x0, x); x1 = maxOf(x1, x + 1); y0 = minOf(y0, y); y1 = maxOf(y1, y + 1)
        }
        if (x1 <= x0) return null
        val fw = x1 - x0
        val fh = y1 - y0
        val across = minOf(frames.size, WIDEST / fw)
        if (across == 0) return null
        val down = (frames.size + across - 1) / across
        if (down * fh > WIDEST) return null
        val sheet = ByteArray(across * fw * down * fh)
        for ((i, f) in frames.withIndex()) for (y in 0 until fh) for (x in 0 until fw) {
            val p = (y0 + y) * w + x0 + x
            if (moves[p]) sheet[(i / across * fh + y) * across * fw + i % across * fw + x] = f[p]
        }
        goOn()
        document(limited) {
            val back = picture(w, h, inks.png(ground, w))
            val reel = picture(across * fw, down * fh, inks.png(sheet, across * fw))
            val now = sum(Document.SECOND, PACE.toFloat(), Document.TIMES, frames.size.toFloat(), Document.MODULO, Document.FLOOR)
            val left = sum(now, across.toFloat(), Document.MODULO, fw.toFloat(), Document.TIMES)
            val top = sum(now, across.toFloat(), Document.OVER, Document.FLOOR, fh.toFloat(), Document.TIMES)
            drawArt(back, 0f, 0f, w, h, 0, 0)
            drawArt(reel, left, top, fw, fh, x0, y0)
        }.also { Log.i("Tarn", "film of ${frames.size} pictures, $fw x $fh, ${it.size / 1024} KB") }
    }

    /** One card and everything on it that is the same in a film and a still. */
    private class Stage(private val context: Context, private val take: Take) {
        val painter = take.painter(context)
        private val moment = take.moment
        private val spot = painter.clockSpot(moment.day.degrees(moment.hour), ClockViews.pen(), moment.alarm)
        val state = painter.still(moment.day, moment.hour, moment.caption, spot)
        val w = painter.artW
        val h = painter.artH

        /** The document around the [art]: the words, the clock and the places to tap. */
        fun document(limited: Boolean, art: Document.() -> Unit): ByteArray = Document(take.width, take.height, if (limited) LOOKS else 0).run {
            // The other edges are cut on the pixels of the art. This one is as round as Android wants its widgets.
            if (take.edge == Edge.Plain) round(take.width, take.height, painter.corner)
            // Art pixels stay square. The lettering may be smoothed, should the launcher want another size.
            smooth(false)
            art()
            smooth(true)
            for ((x, y, b) in lettering(take.width, take.height, take.height - painter.panelHeight) { painter.letters(state, moment.caption, it, spot) }) draw(picture(b), x, y, b)
            val (clock, alarm, bottom) = clock()
            taps(clock, alarm, bottom)
            bytes()
        }

        fun Document.drawArt(picture: Int, left: Float, top: Float, w: Int, h: Int, x: Int, y: Int) {
            val s = painter.scale.toFloat()
            val right = if (left.isNaN()) sum(left, w.toFloat(), Document.PLUS) else left + w
            val bottom = if (top.isNaN()) sum(top, h.toFloat(), Document.PLUS) else top + h
            draw(picture, left, top, right, bottom, painter.left + x * s, painter.top + y * s, painter.left + (x + w) * s, painter.top + (y + h) * s)
        }

        /** The time, put together from pictures of the digits, and the alarm. Returns where each ends on the right, and at the bottom. */
        private fun Document.clock(): Triple<Int, Int, Int> {
            val at = ClockPlace(painter, spot)
            val s = at.s
            val pen = ClockViews.pen().apply { textSize = at.size }
            val lines = pen.fontMetricsInt
            val digit = (0..9).maxOf { pen.measureText("$it") }.roundToInt()
            val colon = pen.measureText(":").roundToInt()

            // A cell of nothing, for the hours before ten, then the digits with the zero at the end, then the colon.
            val air = 2
            val cw = digit + s + 2 * air
            val ch = lines.descent - lines.ascent + s
            val cells = Bitmap.createBitmap(cw * CELLS.length, ch, Bitmap.Config.ARGB_8888)
            Canvas(cells).let { c ->
                for ((colour, d) in listOf(state.palette.ink to s, state.palette.light to 0)) {
                    pen.color = colour
                    for ((i, t) in CELLS.withIndex()) c.drawText("$t", (i * cw + air + d).toFloat(), (d - lines.ascent).toFloat(), pen)
                }
            }
            val sheet = picture(cells)
            fun cell(n: Float, x: Float) {
                val from = if (n.isNaN()) sum(n, cw.toFloat(), Document.TIMES) else n * cw
                val to = if (n.isNaN()) sum(from, cw.toFloat(), Document.PLUS) else from + cw
                draw(sheet, from, 0f, to, ch.toFloat(), sum(x, air.toFloat(), Document.MINUS), at.top.toFloat(), sum(x, (cw - air).toFloat(), Document.PLUS), (at.top + ch).toFloat())
            }
            fun place(value: Float) = sum(value, 9f, Document.PLUS, 10f, Document.MODULO, 1f, Document.PLUS)

            val sixty = 60f
            val of24 = sum(Document.MINUTE, sixty, Document.OVER, Document.FLOOR)
            val hour = if (moment.whole) of24 else sum(of24, 11f, Document.PLUS, 12f, Document.MODULO, 1f, Document.PLUS)
            val tens = sum(hour, 10f, Document.OVER, Document.FLOOR)
            val minute = sum(Document.MINUTE, sixty, Document.MODULO)
            // One digit less before ten, and everything moves up.
            val second = sum(tens, 1f, Document.LEAST, digit.toFloat(), Document.TIMES, at.left.toFloat(), Document.PLUS)
            fun after(px: Int) = sum(second, px.toFloat(), Document.PLUS)
            cell(tens, at.left.toFloat())
            cell(place(sum(hour, 10f, Document.MODULO)), second)
            cell(CELLS.indexOf(':').toFloat(), after(digit))
            cell(place(sum(minute, 10f, Document.OVER, Document.FLOOR)), after(digit + colon))
            cell(place(sum(minute, 10f, Document.MODULO)), after(2 * digit + colon))
            val long = 3 * digit + colon + s
            val bottom = at.top + ch + 3 * s
            val text = moment.alarm ?: return Triple(at.left + digit + long, at.left + digit + long, bottom)

            val bell = Bell.bitmap(s, state.palette.light, state.palette.ink)
            pen.textSize = at.small
            val small = pen.fontMetricsInt
            val b = Bitmap.createBitmap(
                bell.width + at.gap + ceil(pen.measureText(text)).toInt() + at.nudge,
                maxOf(at.bellTop + bell.height, at.smallTop + small.descent - small.ascent + at.nudge), Bitmap.Config.ARGB_8888,
            )
            Canvas(b).let { c ->
                c.drawBitmap(bell, 0f, at.bellTop.toFloat(), null)
                for ((colour, d) in listOf(state.palette.ink to at.nudge, state.palette.light to 0)) {
                    pen.color = colour
                    c.drawText(text, (bell.width + at.gap + d).toFloat(), (at.smallTop - small.ascent + d).toFloat(), pen)
                }
            }
            val x = after(long + at.space)
            draw(picture(b), 0f, 0f, b.width.toFloat(), b.height.toFloat(), x, 0f, sum(x, b.width.toFloat(), Document.PLUS), b.height.toFloat())
            // The places to tap stay where they are, so the border lies in the middle of where it can be.
            return Triple(at.left + (digit + at.space) / 2 + long, at.left + digit + long + at.space + b.width + 4 * s, maxOf(bottom, b.height))
        }

        /** The player keeps these in no order, so none may lie over another. */
        private fun Document.taps(clock: Int, alarm: Int, bottom: Int) {
            val (width, height) = take.width to take.height
            val panel = height - painter.panelHeight
            tap(R.id.clock, context.getString(R.string.clock), 0, 0, clock, bottom)
            if (alarm > clock) tap(R.id.alarm, context.getString(R.string.alarm_at, moment.alarm), clock, 0, alarm, bottom)
            tap(R.id.picture, moment.description(moment.hour), alarm, 0, width, bottom)
            tap(R.id.open, context.getString(R.string.open_app), 0, bottom, width, panel)
            fun column(i: Int) = (painter.firstColumn + i * painter.columnWidth).roundToInt().coerceIn(0, width)
            for ((hour, id) in TarnWidget.COLUMNS.withIndex()) tap(id, moment.description(hour), column(hour), panel, column(hour + 1), height)
        }
    }

    private const val CELLS = " 1234567890:"

    /** The lettering above and below row [middle], each cut out as small as it goes, with where it belongs. */
    private fun lettering(width: Int, height: Int, middle: Int, draw: (Canvas) -> Unit): List<Triple<Int, Int, Bitmap>> {
        val all = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        draw(Canvas(all))
        val row = IntArray(width)
        return listOf(0 to middle, middle to height).mapNotNull { (from, until) ->
            var x0 = width; var x1 = 0; var y0 = until; var y1 = from
            for (y in from until until) {
                all.getPixels(row, 0, width, 0, y, width, 1)
                val first = row.indexOfFirst { it != 0 }
                if (first < 0) continue
                x0 = minOf(x0, first); x1 = maxOf(x1, row.indexOfLast { it != 0 } + 1); y0 = minOf(y0, y); y1 = y + 1
            }
            if (x1 <= x0) null else Triple(x0, y0, Bitmap.createBitmap(all, x0, y0, x1 - x0, y1 - y0))
        }
    }
}

/**
 * Writes a document for Android's Remote Compose player: numbers one after the other, the way the version that came with
 * Android 16 reads them. A widget needs ten of its instructions. A test compares the result with what Google's library writes.
 *
 * Where a number is only known while playing, a NaN with the number of its [sum] in it stands in for it.
 */
internal class Document(width: Int, height: Int, looks: Int) {
    private val out = ByteArrayOutputStream(200_000)
    private val to = DataOutputStream(out)
    private var next = 42

    init {
        to.writeByte(0)
        if (looks > 0) {
            // Version 1.1, with a list of properties: what it may use, and how many times a second it is drawn at most.
            to.writeInt(0x048C0000 or 1); to.writeInt(1); to.writeInt(0)
            val properties = listOf(5 to width, 6 to height, 8 to looks, 14 to WIDGET)
            to.writeInt(properties.size)
            for ((key, value) in properties) { to.writeShort(key); to.writeShort(4); to.writeInt(value) }
        } else {
            to.writeInt(1); to.writeInt(0); to.writeInt(0)
            to.writeInt(width); to.writeInt(height); to.writeLong(0)
        }
        // Centred, and scaled until it covers the whole view, like the still picture.
        to.writeByte(65)
        for (v in intArrayOf(0, 2 or 32, 2, 5)) to.writeInt(v)
    }

    /** Takes a picture along. The number it returns stands for it. */
    fun picture(width: Int, height: Int, png: ByteArray): Int {
        to.writeByte(101)
        to.writeInt(next); to.writeInt(width); to.writeInt(height)
        to.writeInt(png.size); to.write(png)
        return next++
    }

    fun picture(b: Bitmap): Int = picture(b.width, b.height, ByteArrayOutputStream().also { b.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray())

    /** A value the player works out anew for every picture. The operators come after what they work on. */
    fun sum(vararg terms: Float): Float {
        to.writeByte(81)
        to.writeInt(next); to.writeInt(terms.size)
        for (t in terms) to.writeInt(t.toRawBits())
        return name(next++)
    }

    /** Whether what is drawn from here on is smoothed when it is scaled. */
    fun smooth(on: Boolean) { to.writeByte(40); to.writeInt(1); to.writeInt(17 or if (on) 1 shl 16 else 0) }

    /** Draws a part of a picture into a rectangle. */
    fun draw(picture: Int, left: Float, top: Float, right: Float, bottom: Float, toLeft: Float, toTop: Float, toRight: Float, toBottom: Float) {
        to.writeByte(149)
        to.writeInt(picture)
        for (v in floatArrayOf(left, top, right, bottom, toLeft, toTop, toRight, toBottom)) to.writeInt(v.toRawBits())
        to.writeInt(6); to.writeFloat(1f); to.writeInt(0)
    }

    /** Draws all of [b] at its own size. */
    fun draw(picture: Int, x: Int, y: Int, b: Bitmap) =
        draw(picture, 0f, 0f, b.width.toFloat(), b.height.toFloat(), x.toFloat(), y.toFloat(), (x + b.width).toFloat(), (y + b.height).toFloat())

    /** Nothing drawn from here on shows outside a rectangle with round corners. */
    fun round(width: Int, height: Int, radius: Float) {
        val w = width.toFloat()
        val h = height.toFloat()
        val r = minOf(radius, w / 2, h / 2)
        val bend = 0.70710677f
        val path = floatArrayOf(
            name(10), r, 0f,
            name(11), r, 0f, w - r, 0f, name(13), w - r, 0f, w, 0f, w, r, bend,
            name(11), w, r, w, h - r, name(13), w, h - r, w, h, w - r, h, bend,
            name(11), w - r, h, r, h, name(13), r, h, 0f, h, 0f, h - r, bend,
            name(11), 0f, h - r, 0f, r, name(13), 0f, r, 0f, 0f, r, 0f, bend,
            name(15),
        )
        to.writeByte(123)
        to.writeInt(next); to.writeInt(path.size)
        for (v in path) to.writeInt(v.toRawBits())
        to.writeByte(38); to.writeInt(next++)
    }

    /** A place to tap. What happens then is up to the [RemoteViews] around the document, under the same [id]. */
    fun tap(id: Int, description: String, left: Int, top: Int, right: Int, bottom: Int) {
        if (right <= left || bottom <= top) return
        val text = description.toByteArray()
        to.writeByte(102)
        to.writeInt(next); to.writeInt(text.size); to.write(text)
        to.writeByte(64)
        to.writeInt(id); to.writeInt(next++)
        for (v in intArrayOf(left, top, right, bottom)) to.writeFloat(v.toFloat())
        to.writeInt(0)
    }

    fun bytes(): ByteArray = out.toByteArray()

    companion object {
        /** Seconds since the full hour, with fractions. */
        val SECOND = name(1)

        /** Minutes since midnight. */
        val MINUTE = name(3)
        val PLUS = name(0x310001)
        val MINUS = name(0x310002)
        val TIMES = name(0x310003)
        val OVER = name(0x310004)
        val MODULO = name(0x310005)
        val LEAST = name(0x310006)
        val FLOOR = name(0x31000E)

        private fun name(id: Int) = Float.fromBits(id or -0x800000)

        /** Instructions for widgets, and the older ones, of which one sets the scale. */
        private const val WIDGET = 256 or 2
    }
}

/** Gives every colour of the art a small number, and writes pictures made of those numbers as PNG. Number 0 is clear. */
internal class Inkwell {
    private val colours = IntArray(16)
    private var used = 1
    private var last = 0
    private var lastIs: Byte = 0

    fun of(colour: Int): Byte {
        if (colour == last) return lastIs
        var i = 0
        while (i < used && colours[i] != colour) i++
        if (i == used) { check(used < colours.size) { "more than ${colours.size} colours" }; colours[used++] = colour }
        last = colour; lastIs = i.toByte()
        return lastIs
    }

    fun png(px: ByteArray, width: Int): ByteArray {
        val height = px.size / width
        val deflater = Deflater(Deflater.BEST_COMPRESSION)
        val body = ByteArrayOutputStream(120_000)
        val chunk = ByteArray(32_768)
        val line = ByteArray(1 + (width + 1) / 2)
        for (y in 0 until height) {
            for (x in 0 until width step 2) {
                val b = if (x + 1 < width) px[y * width + x + 1].toInt() else 0
                line[1 + x / 2] = (px[y * width + x].toInt() shl 4 or b).toByte()
            }
            deflater.setInput(line)
            while (!deflater.needsInput()) body.write(chunk, 0, deflater.deflate(chunk))
        }
        deflater.finish()
        while (!deflater.finished()) body.write(chunk, 0, deflater.deflate(chunk))
        deflater.end()
        val out = ByteArrayOutputStream(body.size() + 256)
        DataOutputStream(out).run {
            writeLong(-0x76afb1b8f2f5e5f6L)
            part("IHDR") { writeInt(width); writeInt(height); writeByte(4); writeByte(3); writeByte(0); writeByte(0); writeByte(0) }
            part("PLTE") { for (i in 0 until used) { writeByte(colours[i] shr 16); writeByte(colours[i] shr 8); writeByte(colours[i]) } }
            part("tRNS") { writeByte(0) }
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
}
