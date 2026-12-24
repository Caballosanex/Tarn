package dev.asanchezbl.tarn.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.asanchezbl.tarn.Hands
import dev.asanchezbl.tarn.Keeper
import dev.asanchezbl.tarn.PlaceView
import dev.asanchezbl.tarn.R
import dev.asanchezbl.tarn.Shown
import dev.asanchezbl.tarn.Words
import dev.asanchezbl.tarn.forecast.Atlas
import dev.asanchezbl.tarn.forecast.Found
import dev.asanchezbl.tarn.scene.Icon
import dev.asanchezbl.tarn.scene.Painter
import dev.asanchezbl.tarn.scene.Palette
import dev.asanchezbl.tarn.scene.Sheet
import java.time.LocalDateTime
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** What the list of places can ask for. */
interface PlaceActions {
    fun view(id: String)
    fun prefer(id: String)
    fun remove(id: String)
    fun add(found: Found)
    fun askForLocation()
}

/** Every place on one page, each under its own sky. The star marks the default one. */
@Composable
fun PlacesPage(shown: Shown, inks: Palette, allowed: Boolean, act: PlaceActions, onBack: () -> Unit) {
    val tint = tints(inks)
    var searching by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf(false) }
    val focus = LocalFocusManager.current
    BackHandler { if (searching) { focus.clearFocus(); searching = false } else if (editing) editing = false else onBack() }

    BoxWithConstraints(Modifier.fillMaxSize().background(tint.ink)) {
        val scale = Theatre.scaleFor(constraints.maxWidth)
        val density = LocalDensity.current
        val side = with(density) { (12 * scale).toDp() }
        Column(
            Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing.union(WindowInsets.ime)).verticalScroll(rememberScrollState()).padding(horizontal = side),
        ) {
            Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                val back = stringResource(R.string.back)
                Box(Modifier.size(48.dp).clickable(role = Role.Button) { if (searching) { focus.clearFocus(); searching = false } else onBack() }.semantics { contentDescription = back }, Alignment.Center) {
                    PixelIcon(Icon.Back, scale, tint.light)
                }
                BasicText(stringResource(R.string.places), Modifier.weight(1f).padding(start = 4.dp).semantics { heading() }, TextStyle(tint.light, 24.sp, fontFamily = Sans))
                if (!searching && shown.atlas.places.isNotEmpty()) BasicText(
                    stringResource(if (editing) R.string.done else R.string.edit),
                    Modifier.clickable(role = Role.Button) { editing = !editing }.heightIn(min = 48.dp).padding(horizontal = 12.dp, vertical = 13.dp), TextStyle(tint.mist, 16.sp, fontFamily = Sans),
                )
            }
            PlaceSearch(tint, scale, false, Modifier.padding(top = 6.dp), { searching = it }) { act.add(it) }
            if (!searching) Column(Modifier.padding(top = 14.dp), Arrangement.spacedBy(with(density) { (6 * scale).toDp() })) {
                PlaceCard(shown.place(Atlas.LIVE), shown.home == Atlas.LIVE, allowed, false, tint, scale, act)
                for (p in shown.atlas.places) PlaceCard(shown.place(p.id), shown.home == p.id, true, editing, tint, scale, act)
                BasicText(stringResource(R.string.places_note), Modifier.padding(start = 6.dp, end = 6.dp, top = 6.dp, bottom = 28.dp), TextStyle(tint.mist, 14.sp, fontFamily = Sans, lineHeight = 19.sp))
            }
        }
    }
}

private val postcards by lazy { Postcards() }

@Composable
private fun PlaceCard(p: PlaceView, home: Boolean, allowed: Boolean, editing: Boolean, page: Tints, scale: Int, act: PlaceActions) {
    val context = LocalContext.current
    val words = remember { Words(context) }
    val id = p.id!!
    val now by produceState(LocalDateTime.now(p.zone), p.zone) { while (true) { value = LocalDateTime.now(p.zone); delay(60_000 - System.currentTimeMillis() % 60_000 + 50) } }
    val today = remember(p, now.toLocalDate()) { p.days(now.toLocalDate()).firstOrNull() }
    val scene = remember(today) { today?.toScene() ?: p.empty() }
    val asleep = p.live && !allowed
    val state = remember(scene, now.hour) { scene.still(now.hour).copy(time = 2.3f) }
    val inks = remember(state) { Painter.palette(state.reference, state.air) }
    val light = Color(inks.light)
    val shade = Color(inks.ink)

    val title = if (asleep) stringResource(R.string.here_now) else p.name ?: stringResource(R.string.here_now)
    val under = when {
        asleep -> stringResource(R.string.here_ask)
        today == null -> if (p.live) "" else p.region
        else -> words.clock(now.hour + now.minute / 60f) + ", " + words.sky(scene, now.hour).replaceFirstChar { it.lowercase(words.locale) }
    }
    val spoken = listOf(title, if (p.live) stringResource(R.string.here_now) else "", under, if (today == null) "" else "${scene.degrees(now.hour)}\u00b0").filter { it.isNotEmpty() }.joinToString(", ")
    val starSays = if (editing) stringResource(R.string.remove, title) else if (home) stringResource(R.string.home_is) else stringResource(R.string.home_make, title)

    BoxWithConstraints(
        Modifier.fillMaxWidth().height(with(LocalDensity.current) { (CARD * scale).toDp() }).clip(PixelCorners(8, scale)).background(shade)
            .clickable(role = Role.Button) { if (asleep) act.askForLocation() else act.view(id) }.semantics { contentDescription = spoken },
    ) {
        val wide = constraints.maxWidth / scale + 1
        val picture by produceState<ImageBitmap?>(null, state, wide) { value = withContext(Hands.brush) { postcards.paint(state, wide, CARD) } }
        // The lettering stands on ink, and the shore comes out of it through the same dither as everything else.
        val curtain = remember(wide) { Sheet(wide, CARD).run { clear(); shade(0, CARD) { x, _ -> ((wide * 0.66f - x) / 70f).coerceIn(0f, 1.01f) }; mask(0) } }
        val number = remember(today, now.hour) {
            if (today == null) null else {
                val text = "${scene.degrees(now.hour)}\u00b0"
                val s = Sheet(100, Sheet.NUMERAL + 5)
                s.clear()
                s.numerals(text, 0, 0)
                Triple(s.mask(0), s.mask(3), s.numeralsWidth(text))
            }
        }
        Spacer(
            Modifier.fillMaxSize().drawBehind {
                picture?.let { pixels(it, 0, 0, scale) }
                pixels(curtain, 0, 0, scale, shade)
                number?.let { (dark, bright, w) ->
                    val x = (wide - 48 - w) * scale
                    val y = (CARD - Sheet.NUMERAL) / 2 * scale
                    pixels(dark, x, y, scale, shade)
                    pixels(bright, x, y, scale, light)
                }
            },
        )
        Column(Modifier.fillMaxSize().padding(start = with(LocalDensity.current) { (12 * scale).toDp() }, end = 150.dp), Arrangement.Center) {
            val drop = Shadow(shade, Offset(scale.toFloat(), scale.toFloat()), 0f)
            Row(verticalAlignment = Alignment.CenterVertically) {
                BasicText(title, Modifier.weight(1f, fill = false), TextStyle(light, 19.sp, fontFamily = Sans, shadow = drop), maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (p.live) PixelIcon(Icon.Here, maxOf(1, scale - 1), light, Modifier.padding(start = 7.dp))
            }
            if (under.isNotEmpty()) BasicText(under, Modifier.padding(top = 2.dp), TextStyle(Color(inks.mist), 13.5.sp, fontFamily = Sans, lineHeight = 17.sp, shadow = drop), maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        if (!asleep) Box(
            Modifier.align(Alignment.CenterEnd).size(60.dp).clickable(role = Role.Button) { if (editing) act.remove(id) else act.prefer(id) }
                .semantics { contentDescription = starSays; selected = home && !editing },
            Alignment.Center,
        ) {
            val on = home && !editing
            val plate = remember(on, editing) {
                Sheet(31, 31).run {
                    clear()
                    plate(15, 15, 12.5f, if (on) 3 else 1)
                    icon(if (editing) Icon.Cross else Icon.Star, 9, 9, if (on || editing) 3 else 1, shadow = false)
                    listOf(mask(0) to 0, mask(1) to 1, mask(3) to 3)
                }
            }
            Spacer(Modifier.size(with(LocalDensity.current) { (31 * scale).toDp() }).drawBehind { for ((m, t) in plate) pixels(m, 0, 0, scale, Color(inks[t])) })
        }
    }
}

private const val CARD = 68

/** Finds a place by name while it is being typed. */
@Composable
fun PlaceSearch(tint: Tints, scale: Int, focused: Boolean, modifier: Modifier = Modifier, onOpen: (Boolean) -> Unit = {}, onPick: (Found) -> Unit) {
    val context = LocalContext.current
    val words = remember { Words(context) }
    val focus = remember { FocusRequester() }
    val keys = LocalFocusManager.current
    val field = rememberTextFieldState()
    val query = field.text.toString()
    var pressed by remember { mutableIntStateOf(0) }
    var found by remember { mutableStateOf<List<Found>?>(null) }
    var failed by remember { mutableStateOf(false) }

    LaunchedEffect(focused) { if (focused) focus.requestFocus() }
    LaunchedEffect(query) { pressed = 0; onOpen(query.isNotBlank()) }
    LaunchedEffect(query, pressed) {
        if (query.trim().length < 2) { found = null; failed = false; return@LaunchedEffect }
        if (pressed == 0) delay(280)
        try {
            found = if (pressed > 0) Keeper.finder.search(query, words.locale) else Keeper.finder.suggest(query, words.locale)
            failed = false
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            failed = true
        }
    }

    Column(modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 52.dp).clip(PixelCorners(5, scale)).background(tint.deep.copy(alpha = 0.55f)).padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            PixelIcon(Icon.Search, maxOf(1, scale - 1), tint.mist)
            Box(Modifier.weight(1f).padding(start = 12.dp), Alignment.CenterStart) {
                if (query.isEmpty()) BasicText(stringResource(R.string.search_hint), style = TextStyle(tint.mist, 17.sp, fontFamily = Sans))
                BasicTextField(
                    field, Modifier.fillMaxWidth().focusRequester(focus).padding(vertical = 14.dp),
                    textStyle = TextStyle(tint.light, 17.sp, fontFamily = Sans), lineLimits = TextFieldLineLimits.SingleLine, cursorBrush = SolidColor(tint.light),
                    keyboardOptions = KeyboardOptions(KeyboardCapitalization.Words, imeAction = ImeAction.Search), onKeyboardAction = { pressed++ },
                )
            }
        }
        val list = found
        if (query.isNotBlank() && (failed || list != null)) {
            val say = if (failed) R.string.search_failed else if (list!!.isEmpty()) R.string.search_none else null
            if (say != null) BasicText(stringResource(say), Modifier.padding(horizontal = 6.dp, vertical = 16.dp), TextStyle(tint.mist, 16.sp, fontFamily = Sans))
            else for (f in list!!) Column(
                Modifier.fillMaxWidth().clickable(role = Role.Button) { keys.clearFocus(); field.clearText(); onPick(f) }.heightIn(min = 56.dp).padding(horizontal = 6.dp, vertical = 9.dp),
                Arrangement.Center,
            ) {
                BasicText(f.name, style = TextStyle(tint.light, 18.sp, fontFamily = Sans))
                if (f.region.isNotEmpty()) BasicText(f.region, style = TextStyle(tint.mist, 14.sp, fontFamily = Sans))
            }
        }
    }
}
