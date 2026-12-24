package dev.asanchezbl.tarn.widget

import android.content.Context
import android.graphics.Paint
import android.graphics.Typeface
import android.util.TypedValue
import android.view.View
import android.widget.RemoteViews
import dev.asanchezbl.tarn.Bell
import dev.asanchezbl.tarn.CardPainter
import dev.asanchezbl.tarn.ClockSpot
import dev.asanchezbl.tarn.R
import dev.asanchezbl.tarn.scene.Palette
import dev.asanchezbl.tarn.system.Apps
import kotlin.math.roundToInt

/** Where the time and the alarm go, in real pixels. The still card and the film both follow it, so nothing jumps between them. */
internal class ClockPlace(painter: CardPainter, spot: ClockSpot) {
    val s = painter.scale
    private val base = painter.y(spot.baseline)

    val size = spot.size * s
    val top = topOf(size)

    /** The digits have a little air on their left. Pull them onto the same edge as the city. */
    val left = painter.x(painter.layout.margin - 1f).roundToInt()

    val small = painter.alarmSize * s
    val smallTop = topOf(small)

    /** From the clock to the bell, from the bell to its time, and how far the shadow of that time falls. */
    val space = ((CardPainter.ALARM_GAP - 1f) * s).roundToInt()
    val bellTop = (base - Bell.HEIGHT * s).roundToInt().coerceAtLeast(0)
    val gap = 2 * s
    val nudge = (s / 2f).roundToInt().coerceAtLeast(1)

    private fun topOf(size: Float) = (base + ClockViews.pen().apply { textSize = size }.fontMetrics.ascent).roundToInt().coerceAtLeast(0)
}

/** The part of the still card the system keeps ticking: the time, and the next alarm beside it. */
object ClockViews {
    /** Measures text the way the launcher will draw it. */
    fun pen() = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.create("sans-serif", Typeface.NORMAL) }

    fun build(context: Context, painter: CardPainter, spot: ClockSpot, inks: Palette, alarm: String?): RemoteViews {
        val v = RemoteViews(context.packageName, R.layout.clock)
        val at = ClockPlace(painter, spot)
        val s = at.s
        val apps = Apps(context)

        for ((id, colour) in listOf(R.id.clock_shadow to inks.ink, R.id.clock_time to inks.light)) {
            v.setTextViewTextSize(id, TypedValue.COMPLEX_UNIT_PX, at.size)
            v.setTextColor(id, colour)
        }
        v.setViewPadding(R.id.clock_shadow, s, s, 0, 0)
        v.setViewPadding(R.id.clock_time, 0, 0, s, s)
        v.setViewPadding(R.id.clock, at.left, at.top, 0, 3 * s)
        apps.clock()?.let { v.setOnClickPendingIntent(R.id.clock, it) }

        if (alarm == null) {
            v.setViewVisibility(R.id.alarm, View.GONE)
            return v
        }
        v.setViewVisibility(R.id.alarm, View.VISIBLE)
        v.setViewPadding(R.id.alarm, at.space, 0, 4 * s, 0)
        v.setImageViewBitmap(R.id.alarm_bell, Bell.bitmap(s, inks.light, inks.ink))
        v.setViewPadding(R.id.alarm_bell, 0, at.bellTop, 0, 0)
        for ((id, colour) in listOf(R.id.alarm_shadow to inks.ink, R.id.alarm_time to inks.light)) {
            v.setTextViewText(id, alarm)
            v.setTextViewTextSize(id, TypedValue.COMPLEX_UNIT_PX, at.small)
            v.setTextColor(id, colour)
        }
        v.setViewPadding(R.id.alarm_shadow, at.gap + at.nudge, at.smallTop + at.nudge, 0, 0)
        v.setViewPadding(R.id.alarm_time, at.gap, at.smallTop, at.nudge, at.nudge)
        v.setContentDescription(R.id.alarm, context.getString(R.string.alarm_at, alarm))
        apps.alarms()?.let { v.setOnClickPendingIntent(R.id.alarm, it) }
        return v
    }
}
