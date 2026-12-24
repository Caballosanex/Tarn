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

/** The part of the widget the system keeps ticking: the time, and the next alarm beside it. */
object ClockViews {
    /** Measures text the way the launcher will draw it. */
    fun pen() = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.create("sans-serif", Typeface.NORMAL) }

    fun build(context: Context, painter: CardPainter, spot: ClockSpot, inks: Palette, alarm: String?): RemoteViews {
        val v = RemoteViews(context.packageName, R.layout.clock)
        val s = painter.scale
        val base = painter.y(spot.baseline)
        val pen = pen()
        val apps = Apps(context)

        val size = spot.size * s
        pen.textSize = size
        val top = (base + pen.fontMetrics.ascent).roundToInt().coerceAtLeast(0)
        // The digits have a little air on their left. Pull them onto the same edge as the city.
        val left = painter.x(painter.layout.margin - 1f).roundToInt()
        for ((id, colour) in listOf(R.id.clock_shadow to inks.ink, R.id.clock_time to inks.light)) {
            v.setTextViewTextSize(id, TypedValue.COMPLEX_UNIT_PX, size)
            v.setTextColor(id, colour)
        }
        v.setViewPadding(R.id.clock_shadow, s, s, 0, 0)
        v.setViewPadding(R.id.clock_time, 0, 0, s, s)
        v.setViewPadding(R.id.clock, left, top, 0, 3 * s)
        apps.clock()?.let { v.setOnClickPendingIntent(R.id.clock, it) }

        if (alarm == null) {
            v.setViewVisibility(R.id.alarm, View.GONE)
            return v
        }
        val small = painter.alarmSize * s
        pen.textSize = small
        val textTop = (base + pen.fontMetrics.ascent).roundToInt().coerceAtLeast(0)
        v.setViewVisibility(R.id.alarm, View.VISIBLE)
        v.setViewPadding(R.id.alarm, ((CardPainter.ALARM_GAP - 1f) * s).roundToInt(), 0, 4 * s, 0)
        v.setImageViewBitmap(R.id.alarm_bell, Bell.bitmap(s, inks.light, inks.ink))
        v.setViewPadding(R.id.alarm_bell, 0, (base - Bell.HEIGHT * s).roundToInt().coerceAtLeast(0), 0, 0)
        for ((id, colour) in listOf(R.id.alarm_shadow to inks.ink, R.id.alarm_time to inks.light)) {
            v.setTextViewText(id, alarm)
            v.setTextViewTextSize(id, TypedValue.COMPLEX_UNIT_PX, small)
            v.setTextColor(id, colour)
        }
        val gap = 2 * s
        val nudge = (s / 2f).roundToInt().coerceAtLeast(1)
        v.setViewPadding(R.id.alarm_shadow, gap + nudge, textTop + nudge, 0, 0)
        v.setViewPadding(R.id.alarm_time, gap, textTop, nudge, nudge)
        v.setContentDescription(R.id.alarm, context.getString(R.string.alarm_at, alarm))
        apps.alarms()?.let { v.setOnClickPendingIntent(R.id.alarm, it) }
        return v
    }
}
