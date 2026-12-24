package dev.asanchezbl.tarn.watch

import android.Manifest
import android.app.RemoteInput
import android.content.Context
import android.os.Bundle
import android.os.SystemClock
import android.view.inputmethod.EditorInfo
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.wear.input.RemoteInputIntentHelper
import androidx.wear.input.wearableExtender
import dev.asanchezbl.tarn.Keeper
import dev.asanchezbl.tarn.Link
import dev.asanchezbl.tarn.Store
import dev.asanchezbl.tarn.forecast.Atlas
import dev.asanchezbl.tarn.forecast.Found
import dev.asanchezbl.tarn.place.Places
import dev.asanchezbl.tarn.scene.Painter
import dev.asanchezbl.tarn.scene.Palette
import dev.asanchezbl.tarn.shared.R as Shared
import java.time.LocalDateTime
import java.time.temporal.ChronoUnit
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class WatchActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { Watch() }
    }
}

private enum class Where { Lake, Places, Search }

@Composable
private fun Watch() {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val store = remember { Store.of(context) }
    val shown by store.shown.collectAsStateWithLifecycle()

    var where by rememberSaveable { mutableStateOf(Where.Lake) }
    var query by rememberSaveable { mutableStateOf("") }
    // Null follows the default place, which is the phone's as well.
    var viewing by rememberSaveable { mutableStateOf<String?>(null) }
    val id = viewing?.takeIf { it == Atlas.LIVE || shown.atlas.find(it) != null } ?: shown.home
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
    val blank = remember(place, now.toLocalDate()) { place.empty(now.toLocalDate()) }

    var busy by remember { mutableStateOf(false) }
    var asked by remember { mutableStateOf(false) }
    var looked by remember { mutableStateOf(false) }

    /** [pulled] is for when somebody asked for it, so only new data will do. */
    suspend fun freshen(id: String, pulled: Boolean) {
        if (pulled) asked = true
        busy = true
        if (WatchKeeper.freshen(context, id, pulled) && id == store.shown.value.home) WatchKeeper.redraw(context)
        busy = false
        if (pulled) asked = false
    }

    fun prefer(id: String) {
        store.change { a, at -> a.prefer(id, at) }
        scope.launch { WatchKeeper.placesChanged(context) }
    }

    val choose = ::prefer

    fun add(found: Found) {
        scope.launch {
            val first = store.shown.value.home == null
            val new = Keeper.add(context, found)
            // The phone has to know the place before it can be asked about it.
            if (first) prefer(new) else { WatchKeeper.placesChanged(context); viewing = new }
            where = Where.Lake
        }
    }

    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        if (it) {
            where = Where.Lake
            if (shown.home == null) prefer(Atlas.LIVE) else { viewing = Atlas.LIVE.takeIf { l -> l != shown.home }; scope.launch { freshen(Atlas.LIVE, true) } }
        }
    }
    // Speech, the keyboard or the phone's keyboard, whichever the watch offers.
    val listen = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        val said = r.data?.let(RemoteInput::getResultsFromIntent)?.getCharSequence(SAID)?.toString()?.trim()
        if (!said.isNullOrEmpty()) { query = said; where = Where.Search }
    }
    fun type() = listen.launch(typing(context))

    // Each time the wrist comes up: take in what the phone has left, and look at the sky again when it is due.
    LaunchedEffect(id) {
        owner.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            Link.collect(context)
            if (id == null) {
                // The phone may have been set up already. Then there is nothing to ask here.
                val there = Link.ask(context, "")
                delay(if (there) 4_000 else 300)
                looked = true
            } else freshen(id, false)
        }
    }
    var left by remember { mutableLongStateOf(0L) }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { left = SystemClock.elapsedRealtime() }
    LifecycleEventEffect(Lifecycle.Event.ON_START) {
        // Later on it is about the default place again.
        if (left > 0L && SystemClock.elapsedRealtime() - left > 3 * 60_000L) { viewing = null; where = Where.Lake }
    }

    val inks = remember(days, blank, now.hour) {
        val scene = days.firstOrNull()?.toScene() ?: blank
        Painter.palette(scene.clock.reference(now.hour.toFloat()), scene.airs[now.hour])
    }

    BoxWithConstraints(Modifier.fillMaxSize().background(Color.Black)) {
        val size = minOf(constraints.maxWidth, constraints.maxHeight)
        when (where) {
            Where.Lake -> {
                val note = when {
                    days.isNotEmpty() -> ""
                    id == null -> stringResource(R.string.looking_phone)
                    busy -> stringResource(R.string.loading)
                    else -> stringResource(R.string.no_forecast)
                }
                Face(
                    Sight(
                        place.name ?: stringResource(if (id == null) Shared.string.app_name else R.string.here_now), note, days, blank, now,
                        asked, { id?.let { scope.launch { freshen(it, true) } } }, { where = Where.Places }, veiled = id == null && looked,
                    ), size,
                )
                if (id == null && looked) Question(inks, { if (Places.granted(context)) { prefer(Atlas.LIVE) } else ask.launch(Manifest.permission.ACCESS_COARSE_LOCATION) }, ::type)
            }

            Where.Places -> {
                BackHandler { where = Where.Lake }
                PlacesList(
                    shown, inks,
                    object : WristActions {
                        override fun view(id: String) {
                            // Without a position of its own the watch can still show what the phone sends about where it is.
                            if (id == Atlas.LIVE && shown.forecasts[id] == null && !Places.granted(context)) ask.launch(Manifest.permission.ACCESS_COARSE_LOCATION)
                            else { viewing = id.takeIf { it != shown.home }; where = Where.Lake }
                        }
                        override fun prefer(id: String) { viewing = null; choose(id) }
                        override fun remove(id: String) { store.change { a, at -> a.minus(id, at) }; scope.launch { WatchKeeper.placesChanged(context) } }
                        override fun add() { type() }
                        override fun refresh() { where = Where.Lake; id?.let { scope.launch { freshen(it, true) } } }
                    },
                )
            }

            Where.Search -> {
                BackHandler { where = if (shown.home == null) Where.Lake else Where.Places }
                SearchList(query, inks, ::type, ::add)
            }
        }
    }
}

private const val SAID = "place"

private fun typing(context: Context) = RemoteInputIntentHelper.createActionRemoteInputIntent().also {
    val input = RemoteInput.Builder(SAID).setLabel(context.getString(R.string.search_hint)).wearableExtender {
        setEmojisAllowed(false)
        setInputActionType(EditorInfo.IME_ACTION_SEARCH)
    }.build()
    RemoteInputIntentHelper.putRemoteInputsExtra(it, listOf(input))
}

/** The one thing to choose when there is no phone to take it from. */
@Composable
private fun Question(inks: Palette, onLive: () -> Unit, onPick: () -> Unit) {
    Box(Modifier.fillMaxSize(), Alignment.TopCenter) {
        Column(Modifier.offset(y = 110.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            BasicText(
                stringResource(R.string.welcome_place), Modifier.widthIn(max = 180.dp),
                TextStyle(Color(inks.light), 16.sp, fontFamily = Sans, textAlign = TextAlign.Center, lineHeight = 19.sp),
            )
            Row(Modifier.padding(top = 9.dp), Arrangement.spacedBy(6.dp)) {
                WristButton(stringResource(R.string.welcome_live), Color(inks.light), Color(inks.ink), onClick = onLive)
                WristButton(stringResource(R.string.welcome_pick), Color(inks.deep), Color(inks.light), onClick = onPick)
            }
        }
    }
}
