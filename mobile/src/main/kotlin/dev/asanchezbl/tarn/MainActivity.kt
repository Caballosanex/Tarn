package dev.asanchezbl.tarn

import android.Manifest
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import dev.asanchezbl.tarn.forecast.Atlas
import dev.asanchezbl.tarn.forecast.Found
import dev.asanchezbl.tarn.nano.Nano
import dev.asanchezbl.tarn.place.Places
import dev.asanchezbl.tarn.scene.Painter
import dev.asanchezbl.tarn.ui.Action
import dev.asanchezbl.tarn.ui.Home
import dev.asanchezbl.tarn.ui.Page
import dev.asanchezbl.tarn.ui.PlaceActions
import dev.asanchezbl.tarn.ui.PlacesPage
import dev.asanchezbl.tarn.ui.Step
import dev.asanchezbl.tarn.ui.Welcome
import dev.asanchezbl.tarn.widget.EdgeActivity
import dev.asanchezbl.tarn.widget.TarnWidgetReceiver
import java.time.Instant
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // The sky is always darker than the lettering on it, so the system's icons are light too.
        enableEdgeToEdge(SystemBarStyle.dark(Color.TRANSPARENT), SystemBarStyle.dark(Color.TRANSPARENT))
        setContent { Tarn() }
    }
}

private enum class Where { Welcome, Lake, Places }

@Composable
private fun Tarn() {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val store = remember { Store.of(context) }
    val shown by store.shown.collectAsStateWithLifecycle()

    var welcomed by remember { mutableStateOf(store.welcomed) }
    var listing by rememberSaveable { mutableStateOf(false) }
    // Null follows the default place, also when it changes on the watch.
    var viewing by rememberSaveable { mutableStateOf<String?>(null) }
    val id = viewing?.takeIf { it == Atlas.LIVE || shown.atlas.find(it) != null } ?: shown.home

    var allowed by remember { mutableStateOf(Places.granted(context)) }
    var follows by remember { mutableStateOf(Places.background(context)) }
    val background = shown.atlas.background
    var restricted by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf<Set<String>>(emptySet()) }
    var trouble by remember { mutableStateOf<Map<String, Int>>(emptyMap()) }
    var afterAsking by remember { mutableStateOf<(Boolean) -> Unit>({}) }

    suspend fun refresh(id: String) {
        if (id in busy) return
        busy += id
        val answer = Refresh.now(context, id)
        trouble = when (answer) {
            Keeper.Result.Done -> trouble - id
            Keeper.Result.NoPosition -> trouble + (id to R.string.no_location)
            Keeper.Result.NoForecast -> trouble + (id to R.string.no_network)
        }
        busy -= id
    }

    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed = it; afterAsking(it) }
    val askAlways = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { follows = it; afterAsking(it) }

    fun changed() { scope.launch { Refresh.placesChanged(context) } }
    fun allow(on: Boolean) {
        store.change { a, now -> a.allow(on, now) }
        Background.schedule(context)
        restricted = on && Background.restricted(context)
        changed()
    }
    fun prefer(id: String) { store.change { a, now -> a.prefer(id, now) }; changed() }

    // Each time the app comes to the front: see what the watch has left, and look at the sky again when it is due.
    LaunchedEffect(id, allowed) {
        owner.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            allowed = Places.granted(context)
            follows = Places.background(context)
            restricted = store.background && Background.restricted(context)
            Link.collect(context)
            if (id != null && (id != Atlas.LIVE || allowed) && Keeper.age(context, id) > 30 * 60_000) refresh(id)
        }
    }

    val where = if (!welcomed || shown.home == null) Where.Welcome else if (listing) Where.Places else Where.Lake
    Crossfade(where, animationSpec = tween(420), label = "where") { page ->
        when (page) {
            Where.Welcome -> Start(
                known = shown.home?.takeIf { it != Atlas.LIVE }?.let { shown.place(it).name },
                live = shown.home == Atlas.LIVE, allowed = allowed, follows = follows,
                askLocation = { then -> afterAsking = then; ask.launch(Manifest.permission.ACCESS_COARSE_LOCATION) },
                askAlways = { then -> afterAsking = then; askAlways.launch(Manifest.permission.ACCESS_BACKGROUND_LOCATION) },
                onLive = { prefer(Atlas.LIVE); scope.launch { refresh(Atlas.LIVE) } },
                onPick = { f -> scope.launch { val new = Keeper.add(context, f); prefer(new); refresh(new) } },
                onAlways = { allow(it) },
                onDone = { store.welcomed = true; welcomed = true; Background.schedule(context) },
            )

            Where.Places -> {
                val at = shown.place(id)
                val hour = LocalTime.now(at.zone).hour
                val scene = remember(at, hour) { at.days().firstOrNull()?.toScene() ?: at.empty() }
                PlacesPage(
                    shown, Painter.palette(scene.clock.reference(hour.toFloat()), scene.airs[hour]), allowed,
                    object : PlaceActions {
                        override fun view(id: String) { viewing = id.takeIf { it != shown.home }; listing = false }
                        override fun prefer(id: String) { store.change { a, now -> a.prefer(id, now) }; changed(); if (Keeper.age(context, id) > 30 * 60_000) scope.launch { refresh(id) } }
                        override fun remove(id: String) { store.change { a, now -> a.minus(id, now) }; scope.launch { Link.forget(context, id) }; changed() }
                        override fun add(found: Found) { scope.launch { val new = Keeper.add(context, found); viewing = new.takeIf { it != shown.home }; listing = false; changed(); refresh(new) } }
                        override fun askForLocation() {
                            afterAsking = { if (it) { viewing = Atlas.LIVE.takeIf { l -> l != shown.home }; listing = false } }
                            ask.launch(Manifest.permission.ACCESS_COARSE_LOCATION)
                        }
                    },
                ) { listing = false }
            }

            Where.Lake -> Lake(
                shown, id ?: Atlas.LIVE, busy.contains(id), trouble[id], background, restricted, allowed, follows,
                refresh = { id?.let { refresh(it) } }, onPlaces = { listing = true },
                onBackground = { allow(it) },
                onFollow = { afterAsking = {}; askAlways.launch(Manifest.permission.ACCESS_BACKGROUND_LOCATION) },
                onAsk = { afterAsking = {}; ask.launch(Manifest.permission.ACCESS_COARSE_LOCATION) },
            )
        }
    }
}

/** Walks through the first start. */
@Composable
private fun Start(
    known: String?, live: Boolean, allowed: Boolean, follows: Boolean, askLocation: ((Boolean) -> Unit) -> Unit, askAlways: ((Boolean) -> Unit) -> Unit,
    onLive: () -> Unit, onPick: (Found) -> Unit, onAlways: (Boolean) -> Unit, onDone: () -> Unit,
) {
    val context = LocalContext.current
    var step by rememberSaveable { mutableStateOf(Step.Place) }
    var denied by rememberSaveable { mutableStateOf(false) }
    val widgets = AppWidgetManager.getInstance(context)
    val offer = remember { widgets.isRequestPinAppWidgetSupported && !Background.hasWidget(context) }
    val always = remember { context.packageManager.backgroundPermissionOptionLabel.toString() }.ifBlank { stringResource(R.string.always_label) }

    fun last() { if (offer) step = Step.Widget else onDone() }
    Welcome(
        step, if (offer) 3 else 2, denied, known, always,
        onLive = {
            val go = { onLive(); denied = false; step = Step.Always }
            if (allowed) go() else askLocation { if (it) go() else denied = true }
        },
        onKeep = { step = Step.Always },
        onStep = { step = it },
        onPick = { onPick(it); step = Step.Always },
        onAlways = { onAlways(it); if (it && live && !follows) step = Step.Follow else last() },
        onFollow = { if (it) askAlways { last() } else last() },
        onWidget = {
            if (it) widgets.requestPinAppWidget(ComponentName(context, TarnWidgetReceiver::class.java), null, null)
            onDone()
        },
    )
}

/** Puts together what the main page says about one place. */
@Composable
private fun Lake(
    shown: Shown, id: String, busy: Boolean, trouble: Int?, background: Boolean, restricted: Boolean, allowed: Boolean, follows: Boolean,
    refresh: suspend () -> Unit, onPlaces: () -> Unit, onBackground: (Boolean) -> Unit, onFollow: () -> Unit, onAsk: () -> Unit,
) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val store = remember { Store.of(context) }
    val words = remember { Words(context) }
    val place = remember(shown, id) { shown.place(id) }
    val now by produceState(LocalDateTime.now(place.zone).truncatedTo(ChronoUnit.MINUTES), place.zone) {
        owner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                value = LocalDateTime.now(place.zone).truncatedTo(ChronoUnit.MINUTES)
                delay(60_000 - System.currentTimeMillis() % 60_000 + 50)
            }
        }
    }
    val days = remember(place, now.toLocalDate()) { place.days(now.toLocalDate()) }
    val snapshot = place.snapshot

    var nano by remember { mutableStateOf(Nano.State.Missing) }
    var writes by remember { mutableStateOf(store.nano) }
    LaunchedEffect(Unit) { owner.repeatOnLifecycle(Lifecycle.State.RESUMED) { nano = Nano.state() } }

    // Gemini Nano only works while the app is in front, so the sentence is written here and kept with the forecast.
    val spanish = words.locale.language == "es"
    LaunchedEffect(id, snapshot?.fetchedAt, nano, writes, spanish) {
        if (snapshot == null || snapshot.brief != null || !writes || nano != Nano.State.Ready) return@LaunchedEffect
        val facts = Brief.facts(snapshot.place, days.first(), now.hour, days.getOrNull(1), words)
        Nano.write(facts, spanish)?.let {
            store.brief(id, it, snapshot.fetchedAt)
            val written = store.shown.value
            if (id == written.home) written.forecasts[id]?.let { s -> Link.share(context, s, soon = false) }
        }
    }

    val plain = remember(days, now.hour, spanish) { days.firstOrNull()?.let { Brief(context, words).of(it, now.hour, days.getOrNull(1)) } }
    val brief = when {
        plain == null && trouble != null && !busy -> stringResource(trouble)
        plain == null -> if (place.name != null) stringResource(R.string.loading_place, place.name!!) else stringResource(R.string.loading_here)
        writes && snapshot?.brief != null && Keeper.age(context, id) < 3 * 3_600_000 -> snapshot.brief!!
        else -> plain
    }

    fun clock(at: Long, zone: ZoneId) = LocalDateTime.ofInstant(Instant.ofEpochMilli(at), zone).let { words.clock(it.hour + (it.minute + 0.5f) / 60f) }
    val actions = buildList {
        if (snapshot != null) add(
            Action(if (busy) stringResource(R.string.refreshing) else stringResource(R.string.refresh, clock(snapshot.fetchedAt, ZoneId.systemDefault()), snapshot.source)) { scope.launch { refresh() } },
        ) else if (trouble != null) {
            if (id == Atlas.LIVE && !allowed) add(Action(stringResource(R.string.here_ask), onAsk))
            add(Action(stringResource(R.string.retry)) { scope.launch { refresh() } })
        }
        add(Action(stringResource(R.string.places), onPlaces))
        val quiet = store.quietAt
        add(
            Action(
                if (!background) stringResource(R.string.background_off) else if (quiet > 0) stringResource(R.string.background_last, clock(quiet, ZoneId.systemDefault())) else stringResource(R.string.background_on),
            ) { onBackground(!background) },
        )
        if (background && allowed && !follows && shown.home == Atlas.LIVE) add(Action(stringResource(R.string.follow_closed), onFollow))
        if (restricted) add(Action(stringResource(R.string.restricted_open)) { context.startActivity(Background.settings(context)) })
        add(Action(stringResource(R.string.add_widget)) {
            AppWidgetManager.getInstance(context).requestPinAppWidget(ComponentName(context, TarnWidgetReceiver::class.java), null, null)
        })
        if (Background.hasWidget(context)) add(Action(stringResource(R.string.widget_edge)) { context.startActivity(Intent(context, EdgeActivity::class.java)) })
        when (nano) {
            Nano.State.Ready -> add(Action(stringResource(if (writes) R.string.nano_on else R.string.nano_off)) { writes = !writes; store.nano = writes })
            Nano.State.Offered -> add(Action(stringResource(R.string.nano_get)) { scope.launch { nano = Nano.State.Coming; nano = Nano.fetch() } })
            Nano.State.Coming -> add(Action(stringResource(R.string.nano_getting)) {})
            Nano.State.Missing -> Unit
        }
    }
    val note = when {
        trouble != null && snapshot != null && !busy -> stringResource(trouble)
        restricted -> stringResource(R.string.restricted)
        else -> null
    }
    Home(Page(place, days, now, brief, note, actions, stringResource(R.string.attribution)), refresh, onPlaces)
}
