package dev.asanchezbl.tarn.watch

import android.content.Context
import android.graphics.Bitmap
import android.os.PowerManager
import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.rotary.onRotaryScrollEvent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.wear.compose.foundation.requestFocusOnHierarchyActive
import dev.asanchezbl.tarn.Hands
import dev.asanchezbl.tarn.Pace
import dev.asanchezbl.tarn.Panels
import dev.asanchezbl.tarn.Words
import dev.asanchezbl.tarn.forecast.DayForecast
import dev.asanchezbl.tarn.scene.CardState
import dev.asanchezbl.tarn.scene.DayCell
import dev.asanchezbl.tarn.scene.DialText
import dev.asanchezbl.tarn.scene.Director
import dev.asanchezbl.tarn.scene.Lens
import dev.asanchezbl.tarn.scene.SceneDay
import dev.asanchezbl.tarn.scene.Spot
import dev.asanchezbl.tarn.shared.R as Shared
import java.time.LocalDateTime
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** Collects the words for the round screen. */
class DialWords(context: Context) {
    val words = Words(context)
    private val panels = Panels(context, words)

    /** [note] stands where the sky is described while there is no forecast. */
    fun of(place: String, days: List<DayForecast>, index: Int, scene: SceneDay, hour: Int, now: LocalDateTime, note: String = ""): DialText {
        val day = days.getOrNull(index) ?: return DialText(place, note, "", emptyMap(), emptyList(), 0)
        return DialText(
            place,
            if (index == 0) words.sky(scene, hour) else words.day(day.localDate, days.first().localDate),
            words.hour(hour),
            panels.all(day, scene, hour, now.takeIf { index == 0 }),
            days.map { DayCell(words.shortDay(it.localDate), Panels.badge(it.sky), it.high.roundToInt(), it.low.roundToInt()) },
            index,
        )
    }
}

/** The view being pulled down to refresh. */
private class Tug {
    /** 0 is out of sight, 1 is far enough to let go. */
    var amount = 0f
    var held = false
    var spin = 0f
    var busy = false

    fun step(dt: Float) {
        if (busy) spin += dt / 1.1f else if (amount > 0f) spin = amount * 0.75f
        if (held) return
        val goal = if (busy) 1f else 0f
        amount += (goal - amount) * (1f - exp(-dt * 12f))
        if (abs(goal - amount) < 0.01f) amount = goal
    }
}

/** What the lake shows, and what can be asked of it. */
class Sight(
    val name: String, val note: String, val days: List<DayForecast>, val blank: SceneDay, val now: LocalDateTime,
    /** Somebody asked for new data and it is on its way. */
    val refreshing: Boolean, val onRefresh: () -> Unit, val onPlaces: () -> Unit,
    /** Leaves the shore dark below, for a question. */
    val veiled: Boolean = false,
)

/**
 * The lake on the wrist. The crown moves a camera into it: first a marker rises on every place that has something to
 * say, then one place fills the screen with its numbers. Along the rim the hours follow a finger at any depth.
 */
@Composable
fun Face(sight: Sight, size: Int) {
    val days = sight.days
    val now = sight.now
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current
    val owner = LocalLifecycleOwner.current
    val text = remember { DialWords(context) }
    val scenes = remember(days, sight.blank) { days.map { it.toScene() }.ifEmpty { listOf(sight.blank) } }

    var date by remember { mutableStateOf(now.toLocalDate()) }
    val index = days.indexOfFirst { it.localDate == date }.coerceAtLeast(0)
    var hour by remember { mutableIntStateOf(now.hour) }
    var clock by remember { mutableIntStateOf(now.hour) }
    val director = remember { Director(scenes[index], now.hour) }
    val painter = remember(size) { FacePainter(context, size) }
    val backdrop = remember { Backdrop() }
    val lens = painter.lens
    val wake = remember { Channel<Unit>(Channel.CONFLATED) }
    val tug = remember { Tug() }
    val asks by rememberUpdatedState(sight)
    val focus = remember { FocusRequester() }

    var frame by remember { mutableIntStateOf(0) }
    var picture by remember { mutableStateOf<Bitmap?>(null) }
    var state by remember { mutableStateOf<CardState?>(null) }
    var inside by remember { mutableStateOf(false) }

    LaunchedEffect(scenes, date) { director.show(scenes[index]); wake.trySend(Unit) }
    LaunchedEffect(now.hour, days) {
        if (index == 0 && director.hour == clock) director.select(now.hour)
        clock = now.hour
        days.firstOrNull()?.let { lens.suggest(Panels.opening(it, now.hour)) }
    }
    LaunchedEffect(sight.refreshing) { tug.busy = sight.refreshing; wake.trySend(Unit) }

    val shown by rememberUpdatedState(remember(sight.name, sight.note, days, index, hour, now) { text.of(sight.name, days, index, scenes[index], hour, now, sight.note) })

    fun pick(i: Int) {
        date = days.getOrNull(i)?.localDate ?: now.toLocalDate()
        director.show(scenes[i], if (i == 0) now.hour else director.hour)
    }

    // Raising the wrist later on means asking about now.
    var left by remember { mutableLongStateOf(0L) }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { left = SystemClock.elapsedRealtime() }
    LifecycleEventEffect(Lifecycle.Event.ON_START) {
        if (left > 0L && SystemClock.elapsedRealtime() - left > 3 * 60_000L) {
            lens.crown(-2f)
            pick(0)
        }
    }

    // The back swipe goes out one step at a time, and only leaves the app from the whole scene of today.
    BackHandler(inside || index != 0) { if (!lens.back()) pick(0); wake.trySend(Unit) }

    LaunchedEffect(painter) {
        owner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            val power = context.getSystemService(PowerManager::class.java)
            val pace = Pace(context, 12_000_000)
            var last = 0L
            var job: Job? = null
            try {
                while (true) {
                    // With everything at rest only the weather moves, and that needs fewer looks than a turning crown.
                    if (lens.atRest && director.atRest && tug.amount == 0f && picture != null) withTimeoutOrNull(if (power.isPowerSaveMode) 62 else 24) { wake.receive() }
                    val at = withFrameNanos { it }
                    val dt = if (last == 0L) 0f else (at - last) / 1e9f
                    last = at
                    // The handle, the numbers and the camera follow in every frame, the shore as fast as it can be painted.
                    val s = director.step(dt)
                    lens.step(dt, s.reference, s.moonPhase)
                    tug.step(dt.coerceAtMost(0.1f))
                    state = s
                    hour = director.hour
                    if (inside != !lens.home) inside = !lens.home
                    if (job?.isActive != true) job = launch {
                        picture = withContext(Hands.brush) {
                            val start = System.nanoTime()
                            backdrop.paint(s, Lens.lift(lens.depth)).also { pace.took(System.nanoTime() - start) }
                        }
                    }
                    frame++
                }
            } finally {
                pace.close()
            }
        }
    }

    val panel = shown.panels[lens.focus]
    val spoken = if (inside && panel != null) listOf(panel.title, panel.value + panel.unit, *panel.notes.toTypedArray()).joinToString(", ")
    else if (days.isEmpty()) "${shown.city}. ${shown.sky}"
    else "${shown.city}. " + stringResource(Shared.string.hour_description, shown.hour, shown.sky, scenes[index].degrees(hour))
    val placesLabel = stringResource(R.string.places)
    val refreshLabel = stringResource(R.string.refresh)

    Spacer(
        Modifier.fillMaxSize()
            // Dragging across the scene is for looking around. The left edge stays with the system's back swipe.
            .then(if (inside) Modifier.systemGestureExclusion { Rect(it.size.width * 0.14f, 0f, it.size.width.toFloat(), it.size.height.toFloat()) } else Modifier)
            .onRotaryScrollEvent {
                if (days.isEmpty()) return@onRotaryScrollEvent true
                val before = lens.turned
                // Scrolling up goes in, like turning the crown on a map.
                lens.crown(-it.verticalScrollPixels / (size * TURN))
                if (floor(before) != floor(lens.turned) || (before != lens.turned && lens.turned % 1f == 0f)) haptics.performHapticFeedback(HapticFeedbackType.ContextClick)
                else if (floor(before * 6f) != floor(lens.turned * 6f)) haptics.performHapticFeedback(HapticFeedbackType.SegmentFrequentTick)
                wake.trySend(Unit)
                true
            }
            .requestFocusOnHierarchyActive()
            .focusRequester(focus)
            .focusable()
            .pointerInput(painter, days) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    val dial = painter.dial
                    val x0 = down.position.x
                    val y0 = down.position.y
                    val rim = dial.onTimeline(x0, y0) && (lens.home || lens.open)
                    var felt = director.hour
                    fun scrub(x: Float) {
                        director.scrub(dial.hourAt(x))
                        if (director.hour != felt) { felt = director.hour; haptics.performHapticFeedback(HapticFeedbackType.SegmentTick) }
                        wake.trySend(Unit)
                    }
                    if (rim) { down.consume(); scrub(x0) }
                    var moved = false
                    var pulling = false
                    val reach = size * 0.30f
                    var x = x0
                    var y = y0
                    while (true) {
                        val c = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                        if (!c.pressed) break
                        if (!moved && hypot(c.position.x - x0, c.position.y - y0) > viewConfiguration.touchSlop) {
                            moved = true
                            // Pulling the whole scene down asks for the newest data.
                            pulling = !rim && lens.home && !tug.busy && !sight.veiled && c.position.y - y0 > abs(c.position.x - x0)
                        }
                        if (rim) { scrub(c.position.x); c.consume() } else if (pulling) {
                            val before = tug.amount
                            tug.held = true
                            tug.amount = ((c.position.y - y0) / reach).coerceAtLeast(0f).let { if (it > 1f) 1f + (it - 1f) * 0.3f else it }.coerceAtMost(1.15f)
                            if ((before >= 1f) != (tug.amount >= 1f)) haptics.performHapticFeedback(HapticFeedbackType.GestureThresholdActivate)
                            wake.trySend(Unit)
                            c.consume()
                        } else if (moved && !lens.home) {
                            lens.drag(c.position.x - x, c.position.y - y)
                            wake.trySend(Unit)
                            c.consume()
                        }
                        x = c.position.x
                        y = c.position.y
                    }
                    val s = state
                    if (pulling) {
                        tug.held = false
                        if (tug.amount >= 1f) { tug.busy = true; asks.onRefresh() }
                    }
                    when {
                        rim -> director.settle()
                        s == null || pulling || sight.veiled -> Unit
                        !moved && lens.home && dial.onName(x0, y0) -> asks.onPlaces()
                        days.isEmpty() -> Unit
                        moved -> lens.release(x - x0, y - y0, s.reference, s.moonPhase)
                        lens.home -> lens.go(lens.nearest(x0, y0, s.reference, s.moonPhase), inside = false)
                        !lens.open -> dial.spotAt(x0, y0)?.let { lens.go(it) } ?: lens.back()
                        else -> {
                            val day = if (lens.focus == Spot.Reeds) dial.dayAt(x0, y0, days.size) else null
                            if (day != null) { pick(day); haptics.performHapticFeedback(HapticFeedbackType.ContextClick) } else lens.back()
                        }
                    }
                    wake.trySend(Unit)
                }
            }
            .semantics {
                contentDescription = spoken
                if (!sight.veiled) customActions = listOf(CustomAccessibilityAction(placesLabel) { asks.onPlaces(); true }, CustomAccessibilityAction(refreshLabel) { asks.onRefresh(); true })
            }
            .drawBehind {
                val lake = picture ?: return@drawBehind
                val s = state ?: return@drawBehind
                if (frame < 0) return@drawBehind
                painter.dial.pull = tug.amount
                painter.dial.spin = floor(tug.spin * 12f) / 12f
                drawIntoCanvas { painter.draw(it.nativeCanvas, lake, s, if (sight.veiled) null else shown) }
            },
    )
    LaunchedEffect(Unit) { focus.requestFocus() }
}

/** How much of the screen's height the crown scrolls between one stop and the next. */
private const val TURN = 0.62f
