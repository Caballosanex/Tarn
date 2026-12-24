package dev.asanchezbl.tarn.watch

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Rect
import dev.asanchezbl.tarn.Hands
import dev.asanchezbl.tarn.Lettering
import dev.asanchezbl.tarn.scene.CardState
import dev.asanchezbl.tarn.scene.Dial
import dev.asanchezbl.tarn.scene.DialText
import dev.asanchezbl.tarn.scene.Lens
import dev.asanchezbl.tarn.scene.World
import kotlin.math.roundToInt

/** Paints the lake for the camera to move over. Three bitmaps take turns, so none is painted while it may still be on its way to the screen. */
class Backdrop {
    private val world = World(Hands)
    private val px = IntArray(World.WIDTH * World.HEIGHT)
    private val pair = List(3) { Bitmap.createBitmap(World.WIDTH, World.HEIGHT, Bitmap.Config.ARGB_8888) }
    private var turn = 0

    fun paint(s: CardState, lift: Int): Bitmap {
        world.paint(s, px, lift)
        val b = pair[turn]
        turn = (turn + 1) % pair.size
        b.setPixels(px, 0, World.WIDTH, 0, 0, World.WIDTH, World.HEIGHT)
        return b
    }
}

/** Puts the lake, the numerals and the lettering together on a round screen [size] pixels wide. */
class FacePainter(context: Context, val size: Int) {
    val lens = Lens(size)
    private val lettering = Lettering(context, lens.unit.toFloat())
    val dial = Dial(lens, lettering::measure)

    private val sheet = dial.sheet
    private val pixels = IntArray(sheet.width * sheet.height)
    private val hud = Bitmap.createBitmap(sheet.width, sheet.height, Bitmap.Config.ARGB_8888)
    private val target = Rect(0, 0, sheet.width * lens.unit, sheet.height * lens.unit)
    private val plain = Paint().apply { isFilterBitmap = false; isAntiAlias = false }
    private val matrix = Matrix()
    private var last: Any? = null

    fun draw(canvas: Canvas, lake: Bitmap, s: CardState, text: DialText?) {
        // The lettering and numerals stay as they are while only the water moves.
        val key = listOf(lens.depth, lens.centre, lens.scale, lens.focus, s.cursor, s.temperature, s.palette, s.knob, s.bars, text, dial.pull, dial.spin)
        if (key != last) {
            last = key
            if (text == null) dial.veil() else dial.compose(s, text)
            tint(s)
        }
        finish(canvas, lake, s)
    }

    /** The still picture for the tile. */
    fun glance(canvas: Canvas, lake: Bitmap, s: CardState, city: String, sky: String, brief: String) {
        dial.glance(s, city, sky, brief)
        last = null
        tint(s)
        finish(canvas, lake, s)
    }

    private fun tint(s: CardState) {
        for (i in pixels.indices) { val t = sheet.ink[i].toInt(); pixels[i] = if (t < 0) 0 else s.palette[t] }
        hud.setPixels(pixels, 0, sheet.width, 0, 0, sheet.width, sheet.height)
    }

    private fun finish(canvas: Canvas, lake: Bitmap, s: CardState) {
        canvas.drawColor(s.palette.ink)
        var x = size / 2f - (lens.centre.x + World.LEFT) * lens.scale
        var y = size / 2f - (lens.centre.y + World.ABOVE) * lens.scale
        // At rest every art pixel lands on whole screen pixels.
        if (lens.atRest) { x = x.roundToInt().toFloat(); y = y.roundToInt().toFloat() }
        matrix.setScale(lens.scale, lens.scale)
        matrix.postTranslate(x, y)
        canvas.drawBitmap(lake, matrix, plain)
        canvas.drawBitmap(hud, null, target, plain)
        lettering.draw(canvas, dial.lines, s.palette, size / 2f)
    }
}
