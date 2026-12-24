package dev.asanchezbl.tarn.watch

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.wear.compose.foundation.lazy.ScalingLazyColumn
import androidx.wear.compose.foundation.lazy.ScalingLazyColumnDefaults
import androidx.wear.compose.foundation.lazy.ScalingLazyListScope
import androidx.wear.compose.foundation.lazy.items
import androidx.wear.compose.foundation.lazy.rememberScalingLazyListState
import dev.asanchezbl.tarn.Hands
import dev.asanchezbl.tarn.Keeper
import dev.asanchezbl.tarn.PlaceView
import dev.asanchezbl.tarn.Shown
import dev.asanchezbl.tarn.Words
import dev.asanchezbl.tarn.forecast.Atlas
import dev.asanchezbl.tarn.forecast.Found
import dev.asanchezbl.tarn.scene.Icon
import dev.asanchezbl.tarn.scene.Painter
import dev.asanchezbl.tarn.scene.Palette
import dev.asanchezbl.tarn.scene.Sheet
import dev.asanchezbl.tarn.shared.R as Shared
import dev.asanchezbl.tarn.ui.PixelCorners
import dev.asanchezbl.tarn.ui.Postcards
import dev.asanchezbl.tarn.ui.mask
import dev.asanchezbl.tarn.ui.pixels
import java.time.LocalDateTime
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withContext

val Sans = FontFamily(Font(Shared.font.tarn_sans))

/** What the list of places can ask for. */
interface WristActions {
    fun view(id: String)
    fun prefer(id: String)
    fun remove(id: String)
    fun add()
    fun refresh()
}

/** Screen pixels to one art pixel, as in the lake. */
@Composable
private fun unit(): Int = maxOf(1, (LocalDensity.current.density + 0.5f).toInt())

/** A list the crown scrolls. Nothing in it shrinks towards the edge, because the pixels have to stay square. */
@Composable
private fun Roll(inks: Palette, content: ScalingLazyListScope.() -> Unit) = ScalingLazyColumn(
    Modifier.fillMaxSize().background(Color(inks.ink)), rememberScalingLazyListState(),
    contentPadding = PaddingValues(horizontal = 9.dp), verticalArrangement = Arrangement.spacedBy(5.dp),
    scalingParams = ScalingLazyColumnDefaults.scalingParams(edgeScale = 1f, edgeAlpha = 0.45f), content = content,
)

@Composable
private fun Title(text: String, inks: Palette) = BasicText(
    text, Modifier.padding(top = 4.dp, bottom = 2.dp).semantics { heading() }, TextStyle(Color(inks.light), 17.sp, fontFamily = Sans, textAlign = TextAlign.Center),
    maxLines = 1, overflow = TextOverflow.Ellipsis,
)

/** Every place, each under its own sky. The star marks the default one, here and on the phone. */
@Composable
fun PlacesList(shown: Shown, inks: Palette, act: WristActions) {
    var leaving by remember { mutableStateOf<String?>(null) }
    Roll(inks) {
        item { Title(stringResource(R.string.places), inks) }
        item(key = Atlas.LIVE) { WristCard(shown.place(Atlas.LIVE), shown.home == Atlas.LIVE, false, act, {}) }
        items(shown.atlas.places, key = { it.id }) { p ->
            WristCard(shown.place(p.id), shown.home == p.id, leaving == p.id, act) { leaving = if (it) p.id else null }
        }
        item { WristButton(stringResource(R.string.add_place), Color(inks.light), Color(inks.ink), Modifier.padding(top = 4.dp), Icon.Plus) { act.add() } }
        item { WristButton(stringResource(R.string.refresh), Color(inks.deep), Color(inks.light)) { act.refresh() } }
    }
}

private val postcards by lazy { Postcards() }

/** Holding a finger on a card offers to take it off the list. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun WristCard(p: PlaceView, home: Boolean, leaving: Boolean, act: WristActions, onLeaving: (Boolean) -> Unit) {
    val context = LocalContext.current
    val words = remember { Words(context) }
    val unit = unit()
    val id = p.id!!
    val now = remember(p) { LocalDateTime.now(p.zone) }
    val today = remember(p) { p.days(now.toLocalDate()).firstOrNull() }
    val scene = remember(today) { today?.toScene() ?: p.empty() }
    val state = remember(scene) { scene.still(now.hour).copy(time = 2.3f) }
    val inks = remember(state) { Painter.palette(state.reference, state.air) }
    val light = Color(inks.light)
    val shade = Color(inks.ink)
    val title = p.name ?: stringResource(R.string.here_now)
    val degrees = today?.let { "${scene.degrees(now.hour)}\u00b0" }
    val under = if (today != null) words.sky(scene, now.hour) else p.region
    val spoken = listOfNotNull(title, if (p.live && p.name != null) stringResource(R.string.here_now) else null, degrees, under.ifEmpty { null }).joinToString(", ")
    val starSays = if (leaving) stringResource(R.string.remove, title) else if (home) stringResource(R.string.home_is) else stringResource(R.string.home_make, title)
    val removable = !p.live
    val removeSays = stringResource(R.string.remove, title)

    BoxWithConstraints(
        Modifier.fillMaxWidth().height(with(LocalDensity.current) { (CARD * unit).toDp() }).clip(PixelCorners(8, unit)).background(shade)
            .combinedClickable(role = Role.Button, onLongClickLabel = removeSays.takeIf { removable }, onLongClick = { onLeaving(true) }.takeIf { removable }) { if (leaving) onLeaving(false) else act.view(id) }
            .semantics { contentDescription = spoken },
    ) {
        val wide = constraints.maxWidth / unit + 1
        // The view out over the lake takes the right half, with the sun or the moon beside the star.
        val view = wide * 11 / 20
        val picture by produceState<ImageBitmap?>(null, state, view) { value = withContext(Hands.brush) { postcards.paint(state, view, CARD, 0.54f) } }
        val curtain = remember(view) { Sheet(view, CARD).run { clear(); shade(0, CARD) { x, _ -> ((44f - x) / 24f).coerceIn(0f, 1.01f) }; mask(0) } }
        Spacer(Modifier.fillMaxSize().drawBehind { val x = (wide - view) * unit; picture?.let { pixels(it, x, 0, unit) }; pixels(curtain, x, 0, unit, shade) })
        Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
            val drop = Shadow(shade, Offset(unit.toFloat(), unit.toFloat()), 0f)
            Column(Modifier.weight(1f).padding(start = 14.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    BasicText(title, Modifier.weight(1f, fill = false), TextStyle(light, 15.sp, fontFamily = Sans, shadow = drop), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (p.live) PixelMark(Icon.Here, light, Modifier.padding(start = 5.dp))
                }
                Row(Modifier.padding(top = 1.dp), verticalAlignment = Alignment.Bottom) {
                    if (degrees != null) BasicText(degrees, Modifier.alignByBaseline().padding(end = 6.dp), TextStyle(light, 16.sp, fontFamily = Sans, shadow = drop))
                    if (under.isNotEmpty()) BasicText(under, Modifier.alignByBaseline(), TextStyle(Color(inks.mist), 12.sp, fontFamily = Sans, shadow = drop), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            Box(
                Modifier.size(48.dp).clickable(role = Role.Button) { if (leaving) { onLeaving(false); act.remove(id) } else act.prefer(id) }
                    .semantics { contentDescription = starSays; selected = home && !leaving },
                Alignment.Center,
            ) {
                val on = home && !leaving
                val plate = remember(on, leaving) {
                    Sheet(31, 31).run {
                        clear()
                        plate(15, 15, 12.5f, if (on || leaving) 3 else 1)
                        icon(if (leaving) Icon.Cross else Icon.Star, 9, 9, if (on || leaving) 3 else 1, shadow = false)
                        listOf(mask(0) to 0, mask(1) to 1, mask(3) to 3)
                    }
                }
                Spacer(Modifier.size(with(LocalDensity.current) { (31 * unit).toDp() }).drawBehind { for ((m, t) in plate) pixels(m, 0, 0, unit, Color(inks[t])) })
            }
        }
    }
}

private const val CARD = 52

/** The places that go by the name that was said or written. */
@Composable
fun SearchList(query: String, inks: Palette, onAgain: () -> Unit, onPick: (Found) -> Unit) {
    val context = LocalContext.current
    val words = remember { Words(context) }
    var found by remember(query) { mutableStateOf<List<Found>?>(null) }
    var failed by remember(query) { mutableStateOf(false) }
    var picked by remember(query) { mutableStateOf<Found?>(null) }
    LaunchedEffect(query) {
        try {
            found = Keeper.finder.search(query, words.locale)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            failed = true
        }
    }
    val list = found
    val say = when {
        failed -> R.string.search_failed
        list == null || picked != null -> R.string.searching
        list.isEmpty() -> R.string.search_none
        else -> null
    }
    Roll(inks) {
        item { Title(picked?.name ?: query, inks) }
        if (say != null) item { BasicText(stringResource(say), Modifier.padding(vertical = 10.dp, horizontal = 16.dp), TextStyle(Color(inks.mist), 14.sp, fontFamily = Sans, textAlign = TextAlign.Center)) }
        else items(list!!, key = { it.id }) { f ->
            Column(
                Modifier.fillMaxWidth().clip(PixelCorners(6, unit())).background(Color(inks.deep).copy(alpha = 0.55f)).clickable(role = Role.Button) { picked = f; onPick(f) }
                    .heightIn(min = 48.dp).padding(horizontal = 16.dp, vertical = 7.dp), Arrangement.Center,
            ) {
                BasicText(f.name, style = TextStyle(Color(inks.light), 15.sp, fontFamily = Sans), maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (f.region.isNotEmpty()) BasicText(f.region, style = TextStyle(Color(inks.mist), 12.sp, fontFamily = Sans), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        if (picked == null) item { WristButton(stringResource(R.string.search_again), Color(inks.light), Color(inks.ink), Modifier.padding(top = 4.dp), Icon.Search, onAgain) }
    }
}

@Composable
private fun PixelMark(icon: Icon, ink: Color, modifier: Modifier = Modifier) {
    val unit = unit()
    val mask = remember(icon) { Sheet(Sheet.ICON, Sheet.ICON).run { clear(); icon(icon, 0, 0, shadow = false); mask(3) } }
    Spacer(modifier.size(with(LocalDensity.current) { (Sheet.ICON * unit).toDp() }).drawBehind { pixels(mask, 0, 0, unit, ink) })
}

/** A block of one ink, like the buttons on the phone. */
@Composable
fun WristButton(label: String, back: Color, ink: Color, modifier: Modifier = Modifier, icon: Icon? = null, onClick: () -> Unit) {
    val unit = unit()
    Row(
        modifier.clip(PixelCorners(5, unit)).background(back).clickable(role = Role.Button, onClick = onClick).heightIn(min = 44.dp).padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) PixelMark(icon, ink, Modifier.padding(end = 8.dp))
        BasicText(label, style = TextStyle(ink, 15.sp, fontFamily = Sans))
    }
}
