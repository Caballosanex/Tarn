package dev.asanchezbl.tarn.ui

import android.content.Context
import android.os.PowerManager
import android.provider.Settings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import dev.asanchezbl.tarn.Hands
import dev.asanchezbl.tarn.Lettering
import dev.asanchezbl.tarn.Pace
import dev.asanchezbl.tarn.scene.Align
import dev.asanchezbl.tarn.scene.CardLayout
import dev.asanchezbl.tarn.scene.CardState
import dev.asanchezbl.tarn.scene.Director
import dev.asanchezbl.tarn.scene.Knob
import dev.asanchezbl.tarn.scene.Line
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The room the lettering takes in the corner of the sky, in art pixels. */
data class Corner(val width: Int = 0, val drop: Int = 0, val floor: Int = 46)

/** The living scene: keeps the [director] moving and paints what is in view. */
class Show(val theatre: Theatre, val director: Director) {
    var lake by mutableStateOf<Frame?>(null)
        private set
    var bank by mutableStateOf<Frame?>(null)
        private set

    /** The lake without lettering, for close-ups. */
    var view by mutableStateOf<Frame?>(null)
        private set
    var hour by mutableIntStateOf(director.hour)
        private set
    var inks by mutableStateOf(director.inks)
        private set

    var corner = Corner()
    var lakeInView: () -> Boolean = { true }
    var closeUps: () -> Boolean = { false }

    private val windows by lazy { Windows() }

    suspend fun run(context: Context) = coroutineScope {
        val calm = Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
        val power = context.getSystemService(PowerManager::class.java)
        val pace = Pace(context, 7_000_000)
        var last = 0L
        var job: Job? = null
        var drawn: Corner? = null
        var beat = 0
        try {
            while (true) {
                val at = withFrameNanos { it }
                // Every frame of the display while something follows a finger, sixty a second for rain and water.
                val gap = if (!director.atRest) 0L else if (power.isPowerSaveMode) 31_000_000L else 15_000_000L
                if (at - last < gap) continue
                val dt = if (last == 0L) 0f else (at - last) / 1e9f
                last = at
                if (calm && lake != null && director.atRest && drawn == corner && (!closeUps() || view != null)) continue
                drawn = corner
                val s = director.step(dt, corner.width).copy(drop = corner.drop, labelFloor = corner.floor)
                if (lakeInView() || bank == null) bank = theatre.bank(s)
                hour = director.hour
                inks = director.inks
                if (job?.isActive == true) continue
                val wide = lakeInView() || lake == null
                val near = closeUps() && (beat++ % 2 == 0 || view == null)
                if (wide || near) job = launch {
                    val (a, b) = withContext(Hands.brush) {
                        val start = System.nanoTime()
                        val pair = (if (wide) theatre.lake(s) else null) to (if (near) windows.paint(s) else null)
                        pace.took(System.nanoTime() - start)
                        pair
                    }
                    if (a != null) lake = a
                    if (b != null) view = b
                }
            }
        } finally {
            pace.close()
        }
    }
}

@Composable
fun Running(show: Show) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    LaunchedEffect(show) { owner.repeatOnLifecycle(Lifecycle.State.STARTED) { show.run(context) } }
}

/** What is written on the scene. */
class Script(val name: String?, val caption: String, val hour: String, val ticks: List<String>)

/** Draws the lake, hanging back while the page scrolls by [y] pixels, and the bank coming up in front of it. */
fun DrawScope.scene(show: Show, lettering: Lettering, script: Script?, y: Int, ground: Color) {
    val theatre = show.theatre
    val scale = theatre.scale
    val far = -(y * 0.45f).toInt()
    show.lake?.let { f ->
        pixels(f.picture, theatre.left, far, scale)
        if (script?.name != null) drawIntoCanvas {
            val c = it.nativeCanvas
            val s = f.state
            val digits = if (s.temperature.isNaN()) 0f else 78f + (kotlin.math.floor(s.temperature + 0.5f).toInt().toString().length - 1) * 40f
            val room = theatre.layout.width - digits - 28f
            c.save()
            c.translate(theatre.left.toFloat(), far.toFloat())
            val wide = minOf(lettering.measure(script.name, CardLayout.CITY_SIZE), room - 12f)
            lettering.draw(
                c, listOf(
                    Line(script.name, 19.7f, theatre.layout.cityBaseline + s.drop, CardLayout.CITY_SIZE, align = Align.Start, room = room - 12f),
                    Line(script.caption, 19.7f, theatre.layout.skyBaseline + s.drop, CardLayout.SKY_SIZE + 0.4f, align = Align.Start, room = room),
                ), s.palette, 0f,
            )
            c.restore()
            // a small triangle after the name says that it opens something
            val x = theatre.left + (19 + wide.toInt() + 6) * scale
            val top = far + (theatre.layout.cityBaseline.toInt() + s.drop - 7) * scale
            for (r in 0..3) drawRect(Color(s.palette.light), Offset((x + r * scale).toFloat(), (top + r * scale).toFloat()), Size((7 - 2 * r) * scale.toFloat(), scale.toFloat()))
        }
    }
    show.bank?.let { f ->
        val near = theatre.bankTop - y
        pixels(f.picture, theatre.left, near, scale)
        val under = near + f.picture.height * scale
        drawRect(ground, Offset(0f, under.toFloat()), Size(size.width, maxOf(0f, size.height - under)))
        if (script != null) drawIntoCanvas {
            val c = it.nativeCanvas
            c.save()
            c.translate(theatre.left.toFloat(), -y.toFloat())
            lettering.draw(c, hours(theatre.layout, f.state, script, lettering), f.state.palette, 0f)
            c.restore()
        }
    }
}

private fun hours(layout: CardLayout, s: CardState, script: Script, lettering: Lettering): List<Line> {
    val lift = if (s.knob == Knob.Drop) 3f else 0f
    val half = lettering.measure(script.hour, 10.4f) / 2f
    val x = layout.cursorX(s.cursor).coerceIn(layout.margin + half - 4f, layout.width - 14f - half)
    return listOf(Line(script.hour, x, layout.hourBaseline - lift, 10.4f)) + script.ticks.mapIndexed { i, t ->
        if (i == 0) Line(t, layout.margin.toFloat(), layout.tickBaseline, 9f, 2, Align.Start) else Line(t, layout.barLeft(i * 6) + 3f, layout.tickBaseline, 9f, 2)
    }
}
