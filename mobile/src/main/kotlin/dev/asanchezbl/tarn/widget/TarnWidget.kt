package dev.asanchezbl.tarn.widget

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.unit.dp
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalContext
import androidx.glance.LocalSize
import androidx.glance.action.ActionParameters
import androidx.glance.action.actionParametersOf
import androidx.glance.action.clickable
import androidx.glance.appwidget.AndroidRemoteViews
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.appWidgetBackground
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.state.updateAppWidgetState
import androidx.glance.currentState
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.ContentScale
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxHeight
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.width
import androidx.glance.semantics.contentDescription
import androidx.glance.semantics.semantics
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
import kotlin.math.roundToInt

private val PICKED = intPreferencesKey("hour")
private val PICKED_AT = longPreferencesKey("at")
private val HOUR = ActionParameters.Key<Int>("hour")

/** A tapped hour stays for a while, then the card goes back to now. */
private const val HOLD_MS = 15 * 60_000L

class TarnWidget : GlanceAppWidget() {
    override val sizeMode = SizeMode.Exact

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val store = Store.of(context)
        provideContent {
            val shown by store.shown.collectAsState()
            val edge by store.edge.collectAsState()
            val prefs = currentState<Preferences>()
            val picked = prefs[PICKED]?.takeIf { System.currentTimeMillis() - (prefs[PICKED_AT] ?: 0) < HOLD_MS }
            Card(Moment.of(LocalContext.current, shown, picked), edge)
        }
    }

    @Composable
    private fun Card(m: Moment, edge: Edge) {
        val context = LocalContext.current
        val size = LocalSize.current
        val density = context.resources.displayMetrics.density
        val w = (size.width.value * density).roundToInt().coerceIn(200, 2400)
        val h = (size.height.value * density).roundToInt().coerceIn(200, 2400)
        val round = android.R.dimen.system_app_widget_background_radius
        val painter = remember(w, h, edge) { CardPainter(context, w, h, CardPainter.WITH_CLOCK, edge, context.resources.getDimension(round)) }
        val spot = remember(m, painter) { painter.clockSpot(m.day.degrees(m.hour), ClockViews.pen(), m.alarm) }
        val state = remember(m, painter) { painter.still(m.day, m.hour, m.caption, spot) }
        val picture = remember(m, painter) {
            Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { painter.draw(state, m.caption, Canvas(it), spot) }
        }
        val open = Intent(context, MainActivity::class.java)
        // Without a radius of its own the launcher would round the card, straight across the pixels of its outline.
        val shape = GlanceModifier.fillMaxSize().appWidgetBackground().run { if (edge == Edge.Plain) cornerRadius(round) else cornerRadius(2.dp) }
        Box(shape) {
            Image(ImageProvider(picture), m.description(m.hour), GlanceModifier.fillMaxSize(), ContentScale.Crop)
            Column(GlanceModifier.fillMaxSize()) {
                Box(
                    GlanceModifier.fillMaxWidth().defaultWeight()
                        .clickable(actionStartActivity(open))
                        .semantics { contentDescription = context.getString(R.string.open_app) },
                ) {}
                Row(GlanceModifier.fillMaxWidth().height((painter.panelHeight / density).dp)) {
                    Spacer(GlanceModifier.width((painter.firstColumn / density).dp).fillMaxHeight())
                    // Glance rows hold ten children at most, so the day goes in four blocks of six hours.
                    for (block in 0..3) Row(GlanceModifier.width((painter.columnWidth * 6 / density).dp).fillMaxHeight()) {
                        for (hour in block * 6 until block * 6 + 6) Box(
                            GlanceModifier.defaultWeight().fillMaxHeight()
                                .clickable(actionRunCallback<PickHour>(actionParametersOf(HOUR to hour)))
                                .semantics { contentDescription = m.description(hour) },
                        ) {}
                    }
                }
            }
            AndroidRemoteViews(ClockViews.build(context, painter, spot, state.palette, m.alarm))
        }
    }
}

/** Everything one card shows. A data class, so the bitmap is only redrawn when something changed. */
internal data class Moment(
    val day: SceneDay, val hour: Int, val caption: Caption, val hours: List<String>, val stamp: Long,
    val alarm: String?,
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
                Alarms.next(context),
            )
        }
    }

    // SceneDay has no value equality, so compare what is drawn.
    override fun equals(other: Any?) = other is Moment && hour == other.hour && stamp == other.stamp && caption == other.caption && hours == other.hours &&
        alarm == other.alarm
    override fun hashCode() = (hour * 31 + caption.hashCode()) * 31 + hours.hashCode()
}

class PickHour : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val hour = parameters[HOUR] ?: return
        updateAppWidgetState(context, glanceId) { p ->
            // Tapping the same hour again goes back to now.
            if (p[PICKED] == hour) p.remove(PICKED) else { p[PICKED] = hour; p[PICKED_AT] = System.currentTimeMillis() }
        }
        TarnWidget().update(context, glanceId)
    }
}

class TarnWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = TarnWidget()

    override fun onEnabled(context: Context) {
        super.onEnabled(context)
        Background.schedule(context)
    }

    override fun onDisabled(context: Context) {
        super.onDisabled(context)
        Background.schedule(context)
    }
}
