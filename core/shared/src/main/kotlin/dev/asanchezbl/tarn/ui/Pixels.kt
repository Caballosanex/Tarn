package dev.asanchezbl.tarn.ui

import android.graphics.Bitmap
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import dev.asanchezbl.tarn.Hands
import dev.asanchezbl.tarn.scene.CardState
import dev.asanchezbl.tarn.scene.Sheet
import dev.asanchezbl.tarn.scene.Spot
import dev.asanchezbl.tarn.scene.World
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** The pixels of one tone on a sheet, in white, ready to be tinted. */
fun Sheet.mask(tone: Int): ImageBitmap {
    val px = IntArray(width * height) { if (ink[it].toInt() == tone) -1 else 0 }
    return Bitmap.createBitmap(px, width, height, Bitmap.Config.ARGB_8888).asImageBitmap()
}

/** Draws [image] with every pixel a square of [scale] screen pixels, never smoothed. */
fun DrawScope.pixels(image: ImageBitmap, x: Int, y: Int, scale: Int, tint: Color? = null) = drawImage(
    image, IntOffset.Zero, IntSize(image.width, image.height), IntOffset(x, y), IntSize(image.width * scale, image.height * scale),
    colorFilter = tint?.let { ColorFilter.tint(it, BlendMode.SrcIn) }, filterQuality = FilterQuality.None,
)

/** Corners rounded in whole art pixels, like the card in the film. */
class PixelCorners(private val radius: Int, private val scale: Int) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val r = radius
        val s = scale.toFloat()
        val inset = IntArray(r) { y ->
            val dy = r - y - 0.5f
            (r - sqrt(r * r - dy * dy)).roundToInt()
        }
        val path = Path()
        val w = size.width
        val h = size.height
        path.moveTo(inset[0] * s, 0f)
        path.lineTo(w - inset[0] * s, 0f)
        for (y in 0 until r) { path.lineTo(w - inset[y] * s, y * s); path.lineTo(w - inset[y] * s, (y + 1) * s) }
        path.lineTo(w, h - r * s)
        for (y in r - 1 downTo 0) { path.lineTo(w - inset[y] * s, h - (y + 1) * s); path.lineTo(w - inset[y] * s, h - y * s) }
        path.lineTo(inset[0] * s, h)
        for (y in 0 until r) { path.lineTo(inset[y] * s, h - y * s); path.lineTo(inset[y] * s, h - (y + 1) * s) }
        path.lineTo(0f, r * s)
        for (y in r - 1 downTo 0) { path.lineTo(inset[y] * s, (y + 1) * s); path.lineTo(inset[y] * s, y * s) }
        path.close()
        return Outline.Generic(path)
    }
}

/** Still views of the shore under any weather, for the list of places. */
class Postcards {
    private val world = World(Hands)
    private val px = IntArray(World.WIDTH * World.HEIGHT)

    /**
     * [width] by [height] art pixels. With the horizon near the bottom, or looking at the sun or the moon, which then
     * stands [light] of the way across.
     */
    @Synchronized
    fun paint(s: CardState, width: Int, height: Int, light: Float? = null): ImageBitmap {
        world.paint(s, px)
        var left = ((World.WIDTH - width) / 2).coerceAtLeast(0)
        var top = World.ABOVE + 146 - height
        if (light != null) {
            val p = World.at(Spot.Sky, s.reference, s.moonPhase)
            left = (World.LEFT + p.x - width * light).toInt().coerceIn(0, maxOf(0, World.WIDTH - width))
            top = (World.ABOVE + p.y - height * 0.42f).toInt().coerceIn(World.ABOVE, top)
        }
        val wide = minOf(width, World.WIDTH)
        return Bitmap.createBitmap(px, top * World.WIDTH + left, World.WIDTH, wide, height, Bitmap.Config.ARGB_8888).asImageBitmap()
    }
}
