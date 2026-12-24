package dev.asanchezbl.tarn.watch

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import dev.asanchezbl.tarn.Brief
import dev.asanchezbl.tarn.Hands
import dev.asanchezbl.tarn.Keeper
import dev.asanchezbl.tarn.Lettering
import dev.asanchezbl.tarn.Store
import dev.asanchezbl.tarn.Words
import dev.asanchezbl.tarn.scene.CardState
import dev.asanchezbl.tarn.scene.Lens
import dev.asanchezbl.tarn.scene.Vista
import dev.asanchezbl.tarn.shared.R as Shared
import java.time.LocalDateTime

/** The default place at this moment, for the surfaces outside the app. */
class Glance(private val city: String, private val sky: String, private val brief: String, private val degrees: Int?, private val state: CardState) {
    val spoken: String get() = listOfNotNull(city, sky.ifEmpty { null }, degrees?.let { "$it\u00b0" }, brief.ifEmpty { null }).joinToString(". ")

    /** The round tile. */
    fun round(context: Context, size: Int): Bitmap {
        val face = FacePainter(context, size)
        repeat(3) { face.lens.step(0.1f, state.reference, state.moonPhase) }
        val out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        face.glance(Canvas(out), Backdrop().paint(state, Lens.lift(0f)), state, city, sky, brief)
        return out
    }

    /** The background of the watch face, a square of [FACE] pixels whatever the watch. */
    fun face(context: Context): Bitmap = strip(context, 1) { state }.next()

    /**
     * The same in motion: [Film.FRAMES] pictures on one sheet, row by row, which the face shows one after the other. The
     * last leads back to the first. It is a PNG, see [IndexedPng].
     */
    fun film(context: Context): ByteArray {
        val png = IndexedPng(Film.ACROSS * FACE, Film.DOWN * FACE)
        // Half a frame in, because time 0 means a picture that never moves.
        for (row in strip(context, Film.ACROSS, Film.SECONDS.toFloat()) { state.copy(time = (it + 0.5f) / Film.FRAMES * Film.SECONDS) }) png.add(row)
        return png.bytes()
    }

    /** Pictures side by side, on the same bitmap each time. It ends when a film of [loop] seconds does. */
    private fun strip(context: Context, across: Int, loop: Float = 0f, moment: (Int) -> CardState): Iterator<Bitmap> = iterator {
        val unit = FACE / Vista.SIZE
        val lettering = Lettering(context, unit.toFloat())
        val vista = Vista(Hands, loop, lettering::measure)
        val out = Bitmap.createBitmap(across * FACE, FACE, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val title = if (city.isEmpty()) null else Bitmap.createBitmap(FACE, FACE, Bitmap.Config.ARGB_8888)
            .also { lettering.draw(Canvas(it), listOf(vista.title(city, degrees)), state.palette, FACE / 2f) }
        val px = IntArray(Vista.SIZE * Vista.SIZE)
        val lake = Bitmap.createBitmap(Vista.SIZE, Vista.SIZE, Bitmap.Config.ARGB_8888)
        val hard = Paint().apply { isFilterBitmap = false; isAntiAlias = false }
        for (k in 0 until if (loop > 0f) Film.FRAMES else 1) {
            vista.lake(moment(k), px)
            lake.setPixels(px, 0, Vista.SIZE, 0, 0, Vista.SIZE, Vista.SIZE)
            val x = k % across * FACE
            canvas.drawBitmap(lake, null, Rect(x, 0, x + FACE, FACE), hard)
            if (title != null) canvas.drawBitmap(title, x.toFloat(), 0f, null)
            if (k % across == across - 1) yield(out)
        }
    }

    companion object {
        const val FACE = 456

        /** Now, or [at] another moment at the place. */
        fun of(context: Context, at: LocalDateTime? = null): Glance {
            val shown = Store.of(context).shown.value
            val place = shown.place(shown.home)
            val now = at ?: LocalDateTime.now(place.zone)
            val words = Words(context)
            val days = place.days(now.toLocalDate())
            val scene = days.firstOrNull()?.toScene() ?: place.empty(now.toLocalDate())
            val state = scene.still(now.hour).copy(time = 2.3f)
            val city = place.name ?: context.getString(Shared.string.app_name)
            if (days.isEmpty()) return Glance(city, "", context.getString(if (place.id == null) R.string.welcome_open else R.string.no_forecast), null, state)
            // The phone's sentence is about the moment it was written. After a while the watch makes its own.
            val written = place.snapshot?.brief?.takeIf { Keeper.age(context, place.id) < 2 * 3_600_000 }
            return Glance(city, words.sky(scene, now.hour), written ?: Brief(context, words).of(days.first(), now.hour, days.getOrNull(1)), scene.degrees(now.hour), state)
        }

        /** Fetches in a while, when what there is has become old. */
        fun freshen(context: Context) {
            val home = Store.of(context).shown.value.home ?: return
            if (Keeper.age(context, home) > 90 * 60_000) WatchKeeper.freshenLater(context)
        }
    }
}
