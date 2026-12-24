package dev.asanchezbl.tarn.ui

import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import dev.asanchezbl.tarn.Brief
import dev.asanchezbl.tarn.Lettering
import dev.asanchezbl.tarn.Panels
import dev.asanchezbl.tarn.PlaceView
import dev.asanchezbl.tarn.R
import dev.asanchezbl.tarn.Words
import dev.asanchezbl.tarn.forecast.DayForecast
import dev.asanchezbl.tarn.scene.Align
import dev.asanchezbl.tarn.scene.CardLayout
import dev.asanchezbl.tarn.scene.Director
import dev.asanchezbl.tarn.scene.Knob
import dev.asanchezbl.tarn.scene.Line
import dev.asanchezbl.tarn.scene.Palette
import dev.asanchezbl.tarn.scene.Panel
import dev.asanchezbl.tarn.scene.Sheet
import dev.asanchezbl.tarn.scene.Spot
import dev.asanchezbl.tarn.scene.World
import dev.asanchezbl.tarn.shared.R as Shared
import java.time.LocalDateTime
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

/** Everything the page shows. */
class Page(
    val place: PlaceView, val days: List<DayForecast>, val now: LocalDateTime,
    /** The sentence about this moment. */
    val brief: String,
    val note: String?, val actions: List<Action>, val credit: String,
)

class Action(val label: String, val onClick: () -> Unit)

/**
 * One page. The lake fills the top, the week sits in the dark bank under the reeds, and further down each number
 * lives in the part of the painting it belongs to.
 */
@Composable
fun Home(page: Page, refresh: suspend () -> Unit, onPlaces: () -> Unit) {
    val context = LocalContext.current
    val words = remember { Words(context) }
    val panels = remember { Panels(context, words) }
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val days = page.days
    val now = page.now
    val today0 = now.toLocalDate()
    // Without a forecast there is still the light over the place at this hour.
    val scenes = remember(days, page.place.id, today0) { days.map { it.toScene() }.ifEmpty { listOf(page.place.empty(today0)) } }

    var date by remember { mutableStateOf(today0) }
    val index = days.indexOfFirst { it.localDate == date }.coerceAtLeast(0)
    val today = index == 0
    val director = remember { Director(scenes[index], now.hour) }
    var clock by remember { mutableIntStateOf(now.hour) }
    var place by remember { mutableStateOf(page.place.id) }

    LaunchedEffect(scenes, date) {
        if (place != page.place.id) {
            // Another place starts at its own present.
            place = page.place.id
            date = today0
            clock = now.hour
            director.show(scenes[0], now.hour)
        } else director.show(scenes[index])
    }
    LaunchedEffect(now.hour) {
        // Move along with the day, unless another hour or day is being looked at.
        if (today && director.hour == clock) director.select(now.hour)
        clock = now.hour
    }

    fun pick(i: Int) {
        date = days.getOrNull(i)?.localDate ?: today0
        director.show(scenes[i], if (i == 0) now.hour else director.hour)
    }

    val scroll = rememberScrollState()

    // Coming back after a while means asking about now, not about the hour that was left open.
    var left by remember { mutableLongStateOf(0L) }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { left = SystemClock.elapsedRealtime() }
    LifecycleEventEffect(Lifecycle.Event.ON_START) {
        if (left > 0L && SystemClock.elapsedRealtime() - left > 3 * 60_000L) {
            pick(0)
            scope.launch { scroll.scrollTo(0) }
        }
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val density = LocalDensity.current
        val width = constraints.maxWidth
        val screen = constraints.maxHeight
        val scale = Theatre.scaleFor(width)
        val top = WindowInsets.safeDrawing.getTop(density)
        val bottom = WindowInsets.navigationBars.getBottom(density)
        val row = with(density) { 44.dp.roundToPx() }
        val words2 = with(density) { 62.dp.roundToPx() }
        val above = Theatre.skyFor(screen - bottom - row * 7 - words2, top, scale)
        val theatre = remember(width, scale, above) { Theatre(width, scale, above) }
        val show = remember(theatre) { Show(theatre, director) }
        val lettering = remember(scale) { Lettering(context, scale.toFloat()) }
        val drop = top / scale + (above - top / scale - 40).coerceIn(0, 60) / 4
        val hour = show.hour
        val tint = tints(show.inks)
        BackHandler(!today || hour != now.hour) { if (!today) pick(0) else director.select(now.hour) }

        val name = page.place.name ?: stringResource(if (page.place.live) R.string.here_now else Shared.string.app_name)
        var tilesTop by remember { mutableIntStateOf(Int.MAX_VALUE) }
        show.corner = Corner(lettering.measure(name, CardLayout.CITY_SIZE).toInt().coerceIn(24, 150), drop, 46 + drop)
        show.lakeInView = { scroll.value < theatre.height * 1.5f }
        show.closeUps = { days.isNotEmpty() && tilesTop < screen }
        Running(show)

        val scene = scenes[index]
        val sky = if (scene.blank) "" else words.sky(scene, hour)
        val caption = if (today || scene.blank) sky else stringResource(Shared.string.on_day, words.day(date, today0), sky.replaceFirstChar { it.lowercase(words.locale) })
        val hourText = words.hour(hour)
        val ticks = remember { List(4) { words.hour(it * 6) } }
        val script = remember(name, caption, hourText) { Script(name, caption, hourText, ticks) }
        Spacer(Modifier.fillMaxSize().background(tint.ink).drawBehind { scene(show, lettering, script, scroll.value, tint.ink) })

        val pull = remember(density) { Pull(with(density) { 74.dp.toPx() }, haptics) }
        pull.onRefresh = { scope.launch { refresh(); pull.finish() } }

        Column(Modifier.fillMaxSize().nestedScroll(pull).verticalScroll(scroll, overscrollEffect = null)) {
            val spoken = if (scene.blank) hourText else stringResource(Shared.string.hour_description, hourText, sky, scene.degrees(hour))
            val refreshing = stringResource(R.string.refreshing)
            Box(Modifier.fillMaxWidth().height(with(density) { theatre.height.toDp() })) {
                // the name of the place, which opens the list
                val change = stringResource(R.string.change_place, name)
                Spacer(
                    Modifier.offset { IntOffset(theatre.left + 10 * scale, (theatre.layout.cityBaseline.toInt() + drop - 20) * scale) }
                        .size(with(density) { ((show.corner.width + 34) * scale).toDp() }, with(density) { (42 * scale).toDp() })
                        .clickable(remember { MutableInteractionSource() }, null, role = Role.Button, onClick = onPlaces).semantics { contentDescription = change },
                )
                Spacer(
                    Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(with(density) { (74 * scale).toDp() })
                        .pointerInput(theatre) {
                            detectTapGestures {
                                director.select(theatre.layout.hourAt((it.x - theatre.left) / scale).roundToInt())
                                haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                            }
                        }
                        .pointerInput(theatre) {
                            awaitEachGesture {
                                val down = awaitFirstDown(requireUnconsumed = false)
                                var felt = director.hour
                                fun go(x: Float) {
                                    director.scrub(theatre.layout.hourAt((x - theatre.left) / scale))
                                    if (director.hour != felt) { felt = director.hour; haptics.performHapticFeedback(HapticFeedbackType.SegmentTick) }
                                }
                                val start = awaitHorizontalTouchSlopOrCancellation(down.id) { c, _ -> c.consume(); go(c.position.x) } ?: return@awaitEachGesture
                                horizontalDrag(start.id) { go(it.position.x); it.consume() }
                                director.settle()
                            }
                        }
                        .semantics {
                            contentDescription = spoken
                            progressBarRangeInfo = ProgressBarRangeInfo(hour.toFloat(), 0f..23f, 22)
                            setProgress { director.select(it.roundToInt()); true }
                            // pulling is a gesture, so there is another way to ask
                            customActions = listOf(CustomAccessibilityAction(refreshing) { pull.onRefresh(); true })
                        },
                )
            }

            val edge = with(density) { (20 * scale + theatre.left).toDp() }
            Box(Modifier.fillMaxWidth().heightIn(min = 62.dp).padding(horizontal = edge).padding(top = 2.dp, bottom = 12.dp), Alignment.CenterStart) {
                // The written sentence is about now. Any other moment gets one put together from its own numbers.
                val moment = remember(days, index, hour) { days.getOrNull(index)?.let { Brief(context, words).of(it, hour, days.getOrNull(index + 1)) } }
                Crossfade(if (today && hour == now.hour || moment == null) page.brief else moment, animationSpec = tween(300), label = "brief") {
                    BasicText(it, style = TextStyle(tint.light, 16.sp, fontFamily = Sans, lineHeight = 21.sp))
                }
            }

            if (days.isNotEmpty()) {
                Week(days, index, now, words, edge.value, scale, tint) { pick(it); haptics.performHapticFeedback(HapticFeedbackType.ContextClick) }

                val all = remember(days, index, hour, now) { panels.all(days[index], scene, hour, now.takeIf { today }) }
                val gap = with(density) { (8 * scale).toDp() }
                val side = with(density) { (12 * scale + theatre.left).toDp() }
                Column(
                    Modifier.fillMaxWidth().padding(horizontal = side).padding(top = 28.dp).onGloballyPositioned { tilesTop = it.positionInRoot().y.toInt() },
                    Arrangement.spacedBy(gap),
                ) {
                    for (pair in listOf(Spot.Lake, Spot.Cottage, Spot.Summit, Spot.Sky, Spot.Woods, Spot.Jetty).chunked(2)) {
                        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(gap)) {
                            for (spot in pair) Tile(all.getValue(spot), { show.view }, scale, lettering, show.inks, tint, Modifier.weight(1f))
                        }
                    }
                }
            }

            Column(Modifier.fillMaxWidth().padding(horizontal = edge).padding(top = if (days.isEmpty()) 0.dp else 30.dp), Arrangement.spacedBy(2.dp)) {
                page.note?.let { BasicText(it, Modifier.padding(bottom = 8.dp), TextStyle(tint.light, 15.sp, fontFamily = Sans, lineHeight = 20.sp)) }
                for (a in page.actions) ActionRow(a.label, tint.light, a.onClick)
                BasicText(page.credit, Modifier.padding(top = 10.dp, bottom = 28.dp), TextStyle(tint.mist, 13.sp, fontFamily = Sans, lineHeight = 18.sp))
                Spacer(Modifier.height(with(density) { bottom.toDp() }))
            }
        }
        PullArrow(pull, top, scale, show.inks, stringResource(R.string.refreshing), Modifier.align(Alignment.TopCenter))
    }
}

@Composable
private fun Week(days: List<DayForecast>, picked: Int, now: LocalDateTime, words: Words, edge: Float, scale: Int, tint: Tints, onPick: (Int) -> Unit) {
    val low = days.minOf { it.low }
    val high = maxOf(days.maxOf { it.high }, low + 1f)
    val density = LocalDensity.current
    val badges = remember { Knob.entries.associateWith { k -> Sheet(Sheet.ICON, Sheet.ICON).run { clear(); badge(k, 0, 0); mask(3) } } }
    val first = days.first().localDate
    for ((i, d) in days.withIndex()) {
        val on = i == picked
        val name = words.day(d.localDate, first)
        val sky = d.sky
        val spoken = stringResource(R.string.day_description, name, words.sky(sky), d.high.roundToInt(), d.low.roundToInt())
        val ink = if (on) tint.light else tint.mist
        Row(
            Modifier.fillMaxWidth().selectable(on, role = Role.Tab) { onPick(i) }.clearAndSetSemantics { contentDescription = spoken }
                .height(44.dp).padding(horizontal = edge.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BasicText(name, Modifier.width(98.dp), TextStyle(ink, 16.sp, fontFamily = Sans), maxLines = 1)
            Spacer(Modifier.size(with(density) { (Sheet.ICON * scale).toDp() }).drawBehind { pixels(badges.getValue(Panels.badge(sky)), 0, 0, scale, ink) })
            val chance = d.hours.maxOf { it.chance ?: 0 }
            BasicText(if (chance >= 20) "$chance%" else "", Modifier.width(48.dp).padding(start = 7.dp), TextStyle(tint.mist, 13.sp, fontFamily = Sans), maxLines = 1)
            BasicText("${d.low.roundToInt()}\u00b0", Modifier.width(34.dp), TextStyle(tint.mist, 16.sp, fontFamily = Sans, textAlign = TextAlign.End), maxLines = 1)
            Spacer(
                Modifier.weight(1f).height(20.dp).padding(horizontal = 10.dp)
                    .drawBehind { range(d, low, high, scale, tint, on, if (i == 0) d.hours[now.hour].temperature else null) },
            )
            BasicText("${d.high.roundToInt()}\u00b0", Modifier.width(34.dp), TextStyle(ink, 16.sp, fontFamily = Sans, textAlign = TextAlign.End), maxLines = 1)
        }
    }
}

/** The day's span of temperature inside the week's, in the same blocks as the timeline. */
private fun DrawScope.range(d: DayForecast, low: Float, high: Float, s: Int, tint: Tints, on: Boolean, now: Float?) {
    val cell = 5 * s
    val step = 7 * s
    val n = ((size.width + step - cell) / step).toInt().coerceAtLeast(2)
    val y = ((size.height - cell) / 2 / s).toInt() * s.toFloat()
    fun at(t: Float) = ((t - low) / (high - low) * (n - 1)).roundToInt().coerceIn(0, n - 1)
    for (k in 0 until n) {
        val here = now != null && k == at(now)
        val inside = k in at(d.low)..at(d.high)
        val c = if (here) tint.light else if (inside) (if (on) tint.mist else tint.deep) else tint.deep.copy(alpha = 0.35f)
        val pad = if (inside || here) 0 else 2 * s
        drawRect(c, Offset(k * step + pad.toFloat(), y + pad), Size((cell - 2 * pad).toFloat(), (cell - 2 * pad).toFloat()))
    }
}

/** A close look at one place in the painting, sinking into the page where its number stands. */
@Composable
private fun Tile(
    p: Panel, view: () -> Frame?, scale: Int, lettering: Lettering, inks: Palette, tint: Tints, modifier: Modifier,
) {
    val spoken = listOf(p.title, p.value + p.unit, *p.notes.toTypedArray()).joinToString(", ")
    BoxWithConstraints(modifier.height(with(LocalDensity.current) { (TILE * scale).toDp() }).clip(PixelCorners(7, scale)).semantics { contentDescription = spoken }) {
        val wide = constraints.maxWidth / scale + 1
        val curtain = remember(wide) {
            Sheet(wide, TILE).run {
                clear()
                shade(0, TILE) { x, y -> ((y - 36f + ((x * 37 + 11) % 23) * 0.12f) / 35f).coerceIn(0f, 1.01f) }
                mask(0)
            }
        }
        val icon = remember(p.icon) { Sheet(Sheet.ICON, Sheet.ICON).run { clear(); icon(p.icon, 0, 0, shadow = false); mask(3) } }
        val value = remember(p.value) {
            val w = Sheet(200, Sheet.NUMERAL + 5)
            w.clear()
            w.numerals(p.value, 0, 0)
            w.mask(3) to w.numeralsWidth(p.value)
        }
        Spacer(
            Modifier.fillMaxSize().drawBehind {
                val art = 2 * scale
                view()?.let { f ->
                    val picture = f.picture
                    val s = f.state
                    val at = World.at(p.spot, s.reference, s.moonPhase)
                    val x = (size.width / 2 / art - at.x - World.LEFT).roundToInt() * art
                    val y = (23 - at.y.roundToInt() - World.ABOVE) * art
                    drawImage(
                        picture, IntOffset.Zero, IntSize(picture.width, picture.height), IntOffset(x, y),
                        IntSize(picture.width * art, picture.height * art), filterQuality = FilterQuality.None,
                    )
                }
                pixels(curtain, 0, 0, scale, tint.ink)
                pixels(icon, 12 * scale, 77 * scale, scale, tint.mist)
                pixels(value.first, 12 * scale, 96 * scale, scale, tint.light)
                val room = size.width / scale - 18f
                drawIntoCanvas {
                    lettering.draw(
                        it.nativeCanvas, buildList {
                            add(Line(p.title, 30f, 87.5f, 11f, 2, Align.Start, room = room - 18f))
                            if (p.unit.isNotEmpty()) add(Line(p.unit, 12f + value.second + 5f, 126.5f, 12.4f, 3, Align.Start))
                            for ((i, n) in p.notes.withIndex()) add(Line(n, 12f, 142f + i * 13.5f, 10.4f, if (i == 0) 3 else 2, Align.Start, room = room))
                        }, inks, 0f,
                    )
                }
            },
        )
    }
}

private const val TILE = 164
