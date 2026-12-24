package dev.asanchezbl.tarn

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.os.Build
import android.os.PerformanceHintManager
import android.os.Process
import android.text.TextPaint
import android.text.TextUtils
import androidx.core.content.res.ResourcesCompat
import dev.asanchezbl.tarn.scene.Align
import dev.asanchezbl.tarn.scene.Crew
import dev.asanchezbl.tarn.scene.Line
import dev.asanchezbl.tarn.scene.Palette
import dev.asanchezbl.tarn.shared.R
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.locks.LockSupport
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.asCoroutineDispatcher

/**
 * Paints rows on several cores at once. The rows are handed out in small portions, so a fast core takes more of them
 * and nobody waits for a slow one. The caller works too, and does not wait for helpers that never got to start.
 */
object Hands : Crew {
    private val count = Runtime.getRuntime().availableProcessors().coerceIn(1, 4)
    private val ids = CopyOnWriteArrayList<Int>()

    private fun worker(name: String) = { r: Runnable ->
        Thread({
            // What is on screen waits for these threads, so they get the priority Android has for that.
            runCatching { Process.setThreadPriority(Process.THREAD_PRIORITY_DISPLAY) }
            ids += Process.myTid()
            r.run()
        }, name).apply { isDaemon = true }
    }

    private val pool = if (count > 1) Executors.newFixedThreadPool(count - 1, worker("tarn-paint")) else null

    /** The one thread that composes pictures. */
    val brush: CoroutineDispatcher = Executors.newSingleThreadExecutor(worker("tarn-brush")).asCoroutineDispatcher()

    private class Shift(val rows: Int, val work: (Int, Int) -> Unit, val portion: Int) : Runnable {
        private val next = AtomicInteger()
        val done = AtomicInteger()
        @Volatile var trouble: Throwable? = null

        override fun run() {
            while (true) {
                val from = next.getAndAdd(portion)
                if (from >= rows) return
                val until = minOf(rows, from + portion)
                try { work(from, until) } catch (t: Throwable) { trouble = t }
                done.addAndGet(until - from)
            }
        }
    }

    override fun rows(count: Int, work: (Int, Int) -> Unit) {
        if (pool == null || count < 24) { work(0, count); return }
        val shift = Shift(count, work, maxOf(6, count / (this.count * 4)))
        repeat(this.count - 1) { pool.execute(shift) }
        shift.run()
        var spins = 0
        while (shift.done.get() < count) if (spins++ < 2_000) { if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) Thread.onSpinWait() } else LockSupport.parkNanos(20_000)
        shift.trouble?.let { throw it }
    }

    /** The threads that do the painting, for [Pace]. */
    fun threads(): IntArray = ids.toIntArray()
}

/**
 * Tells the system how long a picture may take and how long it took, so the processor speeds up when frames would be
 * late and slows down when there is time to spare.
 */
class Pace(context: Context, private val target: Long) {
    private val manager = runCatching { context.getSystemService(PerformanceHintManager::class.java) }.getOrNull()
    private var session: PerformanceHintManager.Session? = null
    private var known = 0

    fun took(nanos: Long) {
        val threads = Hands.threads()
        if (threads.size != known) {
            known = threads.size
            session?.close()
            session = runCatching { manager?.createHintSession(threads, target) }.getOrNull()
        }
        if (nanos > 0) runCatching { session?.reportActualWorkDuration(nanos) }
    }

    fun close() { session?.close(); session = null; known = 0 }
}

/** Draws [Line]s in the smooth face that goes with the pixel numerals. [unit] is the size of a grid pixel on screen. */
class Lettering(context: Context, private val unit: Float) {
    private val pen = TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply { typeface = ResourcesCompat.getFont(context, R.font.tarn_sans) }
    private val path = Path()
    private val oval = RectF()

    /** Width in grid pixels. */
    fun measure(text: String, size: Float): Float { pen.textSize = size * unit; return pen.measureText(text) / unit }

    fun draw(canvas: Canvas, lines: List<Line>, inks: Palette, centre: Float) {
        for (l in lines) {
            pen.textSize = l.size * unit
            // Long words shrink a little before they are cut.
            var room = if (l.room <= 0f) Float.MAX_VALUE else l.room * unit
            if (l.arc && l.room > 0f) room = l.room / 57.29578f * l.y * unit
            var text = l.text
            var wide = pen.measureText(text)
            if (wide > room) {
                pen.textSize *= (room / wide).coerceAtLeast(0.8f)
                text = TextUtils.ellipsize(text, pen, room, TextUtils.TruncateAt.END).toString()
                wide = pen.measureText(text)
            }
            for (pass in (if (l.shadow) 0 else 1)..1) {
                pen.color = if (pass == 0) inks.ink else inks[l.tone]
                pen.alpha = (l.alpha * 255).toInt().coerceIn(0, 255)
                val shift = if (pass == 0) unit * 0.6f else 0f
                if (l.arc) {
                    val r = l.y * unit
                    oval.set(centre - r, centre - r, centre + r, centre + r)
                    val sweep = wide / r * 57.29578f
                    path.rewind()
                    path.addArc(oval, l.x - 90f, sweep + 12f)
                    canvas.save()
                    canvas.translate(shift, shift)
                    canvas.drawTextOnPath(text, path, 0f, 0f, pen)
                    canvas.restore()
                } else {
                    val x = l.x * unit - when (l.align) { Align.Start -> 0f; Align.Centre -> wide / 2f; Align.End -> wide }
                    canvas.drawText(text, x + shift, l.y * unit + shift, pen)
                }
            }
        }
    }
}
