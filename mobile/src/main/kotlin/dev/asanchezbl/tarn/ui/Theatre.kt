package dev.asanchezbl.tarn.ui

import android.graphics.Bitmap
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import dev.asanchezbl.tarn.Hands
import dev.asanchezbl.tarn.scene.CardLayout
import dev.asanchezbl.tarn.scene.CardState
import dev.asanchezbl.tarn.scene.SceneRenderer
import dev.asanchezbl.tarn.scene.Stage
import dev.asanchezbl.tarn.scene.World

/** One painted moment, and what it shows. */
class Frame(val picture: ImageBitmap, val state: CardState)

/** A few bitmaps that take turns: one is on screen while another is painted. */
private class Rack(val width: Int, val height: Int, count: Int) {
    private val sets = List(count) { Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888) }
    private var turn = 0
    val pixels = IntArray(width * height)

    fun hang(s: CardState): Frame {
        val b = sets[turn]
        turn = (turn + 1) % sets.size
        b.setPixels(pixels, 0, width, 0, 0, width, height)
        return Frame(b.asImageBitmap(), s)
    }
}

/**
 * Paints the big scene for a screen [width] pixels wide with [above] art rows of sky over the painted card, at the
 * size of the art. The GPU does the enlarging. The lake and the bank are separate pictures: the bank with the
 * timeline is quick enough to paint in the frame a finger moves, the lake follows from other threads.
 */
class Theatre(val width: Int, val scale: Int, val above: Int) {
    private val artW = (width + scale - 1) / scale
    private val stage = Stage(artW, above, Hands)
    val layout: CardLayout get() = stage.layout

    /** Pixels cut from the left when the art does not divide evenly. */
    val left = -((artW * scale - width) / 2)

    /** Height of the whole painted card, bank included, in screen pixels. */
    val height = (above + SceneRenderer.ART_H) * scale
    val bankTop = (above + SceneRenderer.BANK_TOP) * scale

    private val far = Rack(artW, stage.height, 3)
    private val near = Rack(artW, Stage.BANK, 2)

    fun lake(s: CardState): Frame { stage.lake(s, far.pixels); return far.hang(s) }
    fun bank(s: CardState): Frame { stage.bank(s, near.pixels); return near.hang(s) }

    companion object {
        /** The film shows 320 art pixels across. Pick the whole-number scale that comes closest without cropping the painting. */
        fun scaleFor(width: Int): Int = maxOf(1, width / 300)

        /** As much sky as leaves the whole week in view, but never so little that the lettering has no air. */
        fun skyFor(room: Int, top: Int, scale: Int): Int = (room / scale - SceneRenderer.ART_H).coerceIn(70 + top / scale / 2, 170)
    }
}

/** The same lake without lettering, once for all the tiles that look into it. */
class Windows {
    private val world = World(Hands)
    private val rack = Rack(World.WIDTH, World.HEIGHT, 3)

    fun paint(s: CardState): Frame { world.paint(s, rack.pixels); return rack.hang(s) }
}
