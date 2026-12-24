package dev.asanchezbl.tarn.widget

import android.appwidget.AppWidgetManager
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Bundle
import android.util.SizeF
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.os.BundleCompat
import androidx.lifecycle.lifecycleScope
import dev.asanchezbl.tarn.CardPainter
import dev.asanchezbl.tarn.R
import dev.asanchezbl.tarn.Store
import dev.asanchezbl.tarn.scene.Edge
import dev.asanchezbl.tarn.scene.Palette
import dev.asanchezbl.tarn.ui.PixelCorners
import dev.asanchezbl.tarn.ui.Sans
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

/**
 * Whether the widget moves, and how it ends against the wallpaper, tried on the wallpaper itself. The launcher opens this when the widget is
 * held and edited, and the app from its menu.
 */
class EdgeActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val id = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
        // Leaving without choosing keeps the widget too.
        if (id != AppWidgetManager.INVALID_APPWIDGET_ID) setResult(RESULT_OK, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id))
        val store = Store.of(this)
        setContent {
            EdgePage(store, size(id), { on ->
                store.move(on)
                lifecycleScope.launch { TarnWidget.updateAll(applicationContext) }
            }) { edge ->
                store.choose(edge)
                lifecycleScope.launch { TarnWidget.updateAll(applicationContext); finish() }
            }
        }
    }

    /** As large as the widget is on the home screen, if that is known and fits. */
    private fun size(id: Int): DpSize {
        val most = resources.configuration.screenWidthDp - 24f
        val known = AppWidgetManager.getInstance(this).getAppWidgetOptions(id)
            ?.let { BundleCompat.getParcelableArrayList(it, AppWidgetManager.OPTION_APPWIDGET_SIZES, SizeF::class.java) }?.firstOrNull()
            ?.takeIf { it.width in 200f..most && it.height >= 120f }
        return known?.let { DpSize(it.width.dp, it.height.dp) } ?: DpSize(minOf(most, 392f).dp, 206.dp)
    }
}

@Composable
internal fun EdgePage(store: Store, size: DpSize, onMove: (Boolean) -> Unit = store::move, onChoose: (Edge) -> Unit) {
    val context = LocalContext.current
    val shown by store.shown.collectAsState()
    val chosen by store.edge.collectAsState()
    val moving by store.moving.collectAsState()
    val moment = remember(shown) { Moment.of(context, shown, null) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).safeDrawingPadding().padding(vertical = 12.dp), Arrangement.spacedBy(18.dp), Alignment.CenterHorizontally) {
        if (Film.possible) {
            val inks = remember(moment) { moment.day.still(moment.hour).palette }
            Label(
                stringResource(if (moving) R.string.moving_on else R.string.moving_off), inks, moving,
                Modifier.toggleable(moving, role = Role.Switch, onValueChange = onMove).padding(vertical = 8.dp),
            )
            val trouble = remember(moving) { Trouble.last(context) }
            if (moving && trouble != null) Label(stringResource(R.string.moving_refused, trouble), inks, false, Modifier.padding(horizontal = 16.dp))
        }
        Column(Modifier.selectableGroup(), Arrangement.spacedBy(18.dp), Alignment.CenterHorizontally) {
            for (edge in Edge.entries) Choice(moment, edge, edge == chosen, size) { onChoose(edge) }
        }
    }
}

/** A line of text on a plate that reads on any wallpaper, light when it is [on]. */
@Composable
private fun Label(text: String, inks: Palette, on: Boolean, modifier: Modifier) {
    val scale = LocalContext.current.resources.displayMetrics.density.roundToInt()
    BasicText(
        text,
        modifier.clip(PixelCorners(4, scale)).background(Color(if (on) inks.light else inks.ink)).padding(horizontal = 18.dp, vertical = 8.dp),
        TextStyle(Color(if (on) inks.ink else inks.light), 16.sp, fontFamily = Sans),
    )
}

@Composable
private fun Choice(m: Moment, edge: Edge, chosen: Boolean, size: DpSize, onChoose: () -> Unit) {
    val context = LocalContext.current
    val density = context.resources.displayMetrics.density
    val round = context.resources.getDimension(android.R.dimen.system_app_widget_background_radius)
    val w = (size.width.value * density).roundToInt()
    val h = (size.height.value * density).roundToInt()
    val painter = remember(w, h) { CardPainter(context, w, h, CardPainter.WITH_CLOCK, edge, round) }
    val spot = remember(m, painter) { painter.clockSpot(m.day.degrees(m.hour), ClockViews.pen(), m.alarm) }
    val state = remember(m, painter) { painter.still(m.day, m.hour, m.caption, spot) }
    val picture = remember(m, painter) { Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { painter.draw(state, m.caption, Canvas(it), spot) }.asImageBitmap() }
    Box(Modifier.selectable(chosen, role = Role.RadioButton, onClick = onChoose)) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.size(size).clearAndSetSemantics {}) {
                val shape = if (edge == Edge.Plain) Modifier.clip(RoundedCornerShape((round / density).dp)) else Modifier
                Image(picture, null, Modifier.fillMaxSize().then(shape), contentScale = ContentScale.FillBounds, filterQuality = FilterQuality.None)
                // The same views as on the home screen.
                AndroidView({ FrameLayout(it) }, Modifier.fillMaxSize()) { it.removeAllViews(); it.addView(ClockViews.build(context, painter, spot, state.palette, m.alarm).apply(context, it)) }
            }
            Label(
                stringResource(when (edge) { Edge.Line -> R.string.edge_line; Edge.Fade -> R.string.edge_fade; Edge.Plain -> R.string.edge_plain }),
                state.palette, chosen, Modifier.padding(top = 8.dp),
            )
        }
        // Over the clock, which would open the clock app.
        Box(Modifier.matchParentSize().selectable(chosen, role = Role.RadioButton, onClick = onChoose).clearAndSetSemantics {})
    }
}
