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
import androidx.glance.appwidget.updateAll
import androidx.lifecycle.lifecycleScope
import dev.asanchezbl.tarn.CardPainter
import dev.asanchezbl.tarn.R
import dev.asanchezbl.tarn.Store
import dev.asanchezbl.tarn.scene.Edge
import dev.asanchezbl.tarn.ui.PixelCorners
import dev.asanchezbl.tarn.ui.Sans
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

/**
 * How the widget ends against the wallpaper, tried on the wallpaper itself. The launcher opens this when the widget is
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
            EdgePage(store, size(id)) { edge ->
                store.choose(edge)
                lifecycleScope.launch { TarnWidget().updateAll(applicationContext); finish() }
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
internal fun EdgePage(store: Store, size: DpSize, onChoose: (Edge) -> Unit) {
    val context = LocalContext.current
    val shown by store.shown.collectAsState()
    val chosen by store.edge.collectAsState()
    val moment = remember(shown) { Moment.of(context, shown, null) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).safeDrawingPadding().padding(vertical = 12.dp).selectableGroup(), Arrangement.spacedBy(18.dp), Alignment.CenterHorizontally) {
        for (edge in Edge.entries) Choice(moment, edge, edge == chosen, size) { onChoose(edge) }
    }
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
    val back = Color(if (chosen) state.palette.light else state.palette.ink)
    val ink = Color(if (chosen) state.palette.ink else state.palette.light)
    Box(Modifier.selectable(chosen, role = Role.RadioButton, onClick = onChoose)) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.size(size).clearAndSetSemantics {}) {
                val shape = if (edge == Edge.Plain) Modifier.clip(RoundedCornerShape((round / density).dp)) else Modifier
                Image(picture, null, Modifier.fillMaxSize().then(shape), contentScale = ContentScale.FillBounds, filterQuality = FilterQuality.None)
                // The same views as on the home screen.
                AndroidView({ FrameLayout(it) }, Modifier.fillMaxSize()) { it.removeAllViews(); it.addView(ClockViews.build(context, painter, spot, state.palette, m.alarm).apply(context, it)) }
            }
            BasicText(
                stringResource(when (edge) { Edge.Line -> R.string.edge_line; Edge.Fade -> R.string.edge_fade; Edge.Plain -> R.string.edge_plain }),
                Modifier.padding(top = 8.dp).clip(PixelCorners(4, painter.scale)).background(back).padding(horizontal = 18.dp, vertical = 8.dp),
                TextStyle(ink, 16.sp, fontFamily = Sans),
            )
        }
        // Over the clock, which would open the clock app.
        Box(Modifier.matchParentSize().selectable(chosen, role = Role.RadioButton, onClick = onChoose).clearAndSetSemantics {})
    }
}
