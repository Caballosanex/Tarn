package dev.asanchezbl.tarn.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Build
import android.os.Bundle
import android.text.format.DateFormat
import android.util.Log
import android.util.SizeF
import android.util.TypedValue
import android.widget.RemoteViews
import androidx.core.os.BundleCompat
import dev.asanchezbl.tarn.Background
import dev.asanchezbl.tarn.Caption
import dev.asanchezbl.tarn.CardPainter
import dev.asanchezbl.tarn.MainActivity
import dev.asanchezbl.tarn.R
import dev.asanchezbl.tarn.Shown
import dev.asanchezbl.tarn.Store
import dev.asanchezbl.tarn.Words
import dev.asanchezbl.tarn.scene.Edge
import dev.asanchezbl.tarn.scene.SceneDay
import dev.asanchezbl.tarn.shared.R as Shared
import dev.asanchezbl.tarn.system.Alarms
import java.time.LocalTime
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.cancellation.CancellationException
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Puts the card on the home screen: as a [Film] where the launcher can play one, and as a still picture everywhere else. */
object TarnWidget {
    /** Counts the updates of each widget, so that one overtaken by a newer one does not answer after it. */
    private val turns = ConcurrentHashMap<Int, Int>()

    private class Overtaken : CancellationException("a newer update is on its way")

    suspend fun updateAll(context: Context) {
        val ids = AppWidgetManager.getInstance(context).getAppWidgetIds(ComponentName(context, TarnWidgetReceiver::class.java))
        for (id in ids) update(context, id)
    }

    /** With [atOnce] a card that stands still goes ahead of the film, for someone who has just tapped. */
    suspend fun update(context: Context, id: Int, atOnce: Boolean = false) = withContext(Dispatchers.Default) {
        val turn = turns.merge(id, 1, Int::plus)
        fun goOn() { if (turns[id] != turn) throw Overtaken() }
        val store = Store.of(context)
        val manager = AppWidgetManager.getInstance(context)
        val moment = Moment.of(context, store.shown.value, Picked.hour(context, id))
        val takes = sizes(manager.getAppWidgetOptions(id)).associateWith { Take.of(context, moment, it, store.edge.value) }
        try {
            if (store.moving.value && Film.wanted(context)) try {
                if (atOnce && !takes.values.all(Film::ready)) manager.updateAppWidget(id, RemoteViews(takes.mapValues { (_, t) -> Film.views(context, Film.still(context, t), id) }))
                val films = takes.mapValues { (_, t) -> Film.make(context, t, ::goOn)?.let { Film.views(context, it, id) } }
                goOn()
                if (null !in films.values) { manager.updateAppWidget(id, RemoteViews(films.mapValues { it.value!! })); Trouble.none(context); return@withContext }
            } catch (e: Overtaken) {
                throw e
            } catch (e: Exception) {
                // Launchers and versions differ in what they accept. A picture that stands still is better than none.
                Log.w("Tarn", "the film did not go through", e)
                Trouble.note(context, e)
            }
            goOn()
            manager.updateAppWidget(id, RemoteViews(takes.mapValues { (_, t) -> still(context, t, id) }))
        } catch (_: Overtaken) {
        }
    }

    /** Every size the launcher may show the widget in, such as one for each way the phone can be held. */
    internal fun sizes(options: Bundle?): List<SizeF> {
        val exact = options?.let { BundleCompat.getParcelableArrayList(it, AppWidgetManager.OPTION_APPWIDGET_SIZES, SizeF::class.java) }.orEmpty()
        fun dp(key: String) = options?.getInt(key)?.toFloat() ?: 0f
        val range = listOf(
            SizeF(dp(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH), dp(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT)),
            SizeF(dp(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH), dp(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT)),
        )
        return exact.ifEmpty { range }.filter { it.width > 0 && it.height > 0 }.distinct().take(4).ifEmpty { listOf(SizeF(392f, 206f)) }
    }

    /** The card as ordinary views. */
    internal fun still(context: Context, take: Take, id: Int): RemoteViews {
        val (m, w, h, edge) = take
        val painter = take.painter(context)
        val spot = painter.clockSpot(m.day.degrees(m.hour), ClockViews.pen(), m.alarm)
        val state = painter.still(m.day, m.hour, m.caption, spot)
        val v = RemoteViews(context.packageName, R.layout.widget)
        v.setImageViewBitmap(R.id.picture, Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { painter.draw(state, m.caption, Canvas(it), spot) })
        v.setContentDescription(R.id.picture, m.description(m.hour))
        // Without a radius of its own the launcher would round the card, straight across the pixels of its outline.
        if (edge == Edge.Plain) v.setViewOutlinePreferredRadiusDimen(android.R.id.background, android.R.dimen.system_app_widget_background_radius)
        else v.setViewOutlinePreferredRadius(android.R.id.background, 2f, TypedValue.COMPLEX_UNIT_DIP)
        v.setOnClickPendingIntent(R.id.open, open(context))

        val first = painter.firstColumn.roundToInt()
        val last = (painter.firstColumn + 24 * painter.columnWidth).roundToInt()
        v.setViewLayoutHeight(R.id.hours, painter.panelHeight.toFloat(), TypedValue.COMPLEX_UNIT_PX)
        v.setViewPadding(R.id.hours, first, 0, w - last, 0)
        for ((hour, column) in COLUMNS.withIndex()) {
            v.setOnClickPendingIntent(column, pick(context, id, hour))
            v.setContentDescription(column, m.description(hour))
        }
        v.removeAllViews(R.id.time)
        v.addView(R.id.time, ClockViews.build(context, painter, spot, state.palette, m.alarm))
        return v
    }

    internal fun open(context: Context): PendingIntent =
        PendingIntent.getActivity(context, 0, Intent(context, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    internal fun pick(context: Context, id: Int, hour: Int): PendingIntent = PendingIntent.getBroadcast(
        context, id * 24 + hour, Intent(context, PickHour::class.java).addFlags(Intent.FLAG_RECEIVER_FOREGROUND).putExtra(PickHour.WIDGET, id).putExtra(PickHour.HOUR, hour),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    val COLUMNS = intArrayOf(
        R.id.hour_0, R.id.hour_1, R.id.hour_2, R.id.hour_3, R.id.hour_4, R.id.hour_5, R.id.hour_6, R.id.hour_7,
        R.id.hour_8, R.id.hour_9, R.id.hour_10, R.id.hour_11, R.id.hour_12, R.id.hour_13, R.id.hour_14, R.id.hour_15,
        R.id.hour_16, R.id.hour_17, R.id.hour_18, R.id.hour_19, R.id.hour_20, R.id.hour_21, R.id.hour_22, R.id.hour_23,
    )
}

/** One card to draw: a moment, for a surface of [width] by [height] pixels. */
internal data class Take(val moment: Moment, val width: Int, val height: Int, val edge: Edge) {
    fun painter(context: Context) =
        CardPainter(context, width, height, CardPainter.WITH_CLOCK, edge, context.resources.getDimension(android.R.dimen.system_app_widget_background_radius))

    companion object {
        fun of(context: Context, moment: Moment, size: SizeF, edge: Edge): Take {
            val density = context.resources.displayMetrics.density
            return Take(moment, (size.width * density).roundToInt().coerceIn(200, 2400), (size.height * density).roundToInt().coerceIn(200, 2400), edge)
        }
    }
}

/** Everything one card shows. */
internal data class Moment(
    val day: SceneDay, val hour: Int, val caption: Caption, val hours: List<String>, val stamp: Long,
    val alarm: String?,
    /** Whether the clock counts to 24. */
    val whole: Boolean,
) {
    fun description(h: Int) = hours[h]

    companion object {
        fun of(context: Context, shown: Shown, picked: Int?): Moment {
            val words = Words(context)
            val place = shown.place(shown.home)
            val today = place.days().firstOrNull()
            val day = today?.toScene() ?: place.empty()
            val hour = picked ?: LocalTime.now(place.zone).hour
            val sky = when {
                place.id == null -> context.getString(R.string.choose_place)
                today == null || place.outdated() -> context.getString(Shared.string.waiting)
                else -> words.sky(day, hour)
            }
            return Moment(
                day, hour,
                Caption(place.name ?: context.getString(if (place.live) R.string.here_now else Shared.string.app_name), sky, words.hour(hour), List(4) { words.hour(it * 6) }),
                List(24) { if (day.blank) words.hour(it) else context.getString(Shared.string.hour_description, words.hour(it), words.sky(day, it), day.degrees(it)) },
                if (today == null) -1L else today.fetchedAt xor today.localDate.toEpochDay(),
                Alarms.next(context), DateFormat.is24HourFormat(context),
            )
        }
    }

    // SceneDay has no value equality, so compare what is drawn.
    override fun equals(other: Any?) = other is Moment && hour == other.hour && stamp == other.stamp && caption == other.caption && hours == other.hours &&
        alarm == other.alarm && whole == other.whole
    override fun hashCode() = (hour * 31 + caption.hashCode()) * 31 + hours.hashCode()
}

/** The hour someone has tapped on a widget. It stays for a while, then the card goes back to now. */
private object Picked {
    private const val HOLD_MS = 15 * 60_000L

    private fun book(context: Context) = context.getSharedPreferences("widget", Context.MODE_PRIVATE)

    fun hour(context: Context, id: Int): Int? = book(context).run {
        getInt("hour-$id", -1).takeIf { it in 0..23 && System.currentTimeMillis() - getLong("at-$id", 0) in 0 until HOLD_MS }
    }

    /** Tapping the same hour again goes back to now. */
    fun tap(context: Context, id: Int, hour: Int) {
        if (hour(context, id) == hour) forget(context, id)
        else book(context).edit().putInt("hour-$id", hour).putLong("at-$id", System.currentTimeMillis()).apply()
    }

    fun forget(context: Context, id: Int) = book(context).edit().remove("hour-$id").remove("at-$id").apply()
}

/** Why the last film did not reach the home screen. The widget settings show it, since a widget cannot. */
internal object Trouble {
    private fun book(context: Context) = context.getSharedPreferences("widget", Context.MODE_PRIVATE)

    fun last(context: Context): String? = book(context).getString("trouble", null)

    fun note(context: Context, e: Exception) = book(context).edit().putString("trouble", "${e.message ?: e.javaClass.simpleName} (Android ${Build.VERSION.RELEASE}, ${Build.ID})").apply()

    fun none(context: Context) { if (last(context) != null) book(context).edit().remove("trouble").apply() }
}

/** Keeps the app awake for work that takes longer than a broadcast. */
internal fun BroadcastReceiver.work(block: suspend () -> Unit) {
    val pending: BroadcastReceiver.PendingResult? = goAsync()
    CoroutineScope(Dispatchers.Default).launch { try { block() } finally { pending?.finish() } }
}

class PickHour : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getIntExtra(WIDGET, AppWidgetManager.INVALID_APPWIDGET_ID)
        val hour = intent.getIntExtra(HOUR, -1)
        if (id == AppWidgetManager.INVALID_APPWIDGET_ID || hour !in 0..23) return
        Picked.tap(context, id, hour)
        work { TarnWidget.update(context, id, atOnce = true) }
    }

    internal companion object {
        const val WIDGET = "widget"
        const val HOUR = "hour"
    }
}

class TarnWidgetReceiver : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) = work { for (id in ids) TarnWidget.update(context, id, atOnce = true) }

    override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, id: Int, options: Bundle?) = work { TarnWidget.update(context, id, atOnce = true) }

    override fun onDeleted(context: Context, ids: IntArray) = ids.forEach { Picked.forget(context, it) }

    override fun onEnabled(context: Context) = Background.schedule(context)

    override fun onDisabled(context: Context) = Background.schedule(context)
}
