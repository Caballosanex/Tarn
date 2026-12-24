package dev.asanchezbl.tarn.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateIntAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.asanchezbl.tarn.Lettering
import dev.asanchezbl.tarn.R
import dev.asanchezbl.tarn.forecast.Found
import dev.asanchezbl.tarn.scene.Director
import dev.asanchezbl.tarn.scene.Icon
import dev.asanchezbl.tarn.scene.SceneDay
import dev.asanchezbl.tarn.scene.SunClock

/** The steps of the first start. [hour] is where the light stands while a step is on screen. */
enum class Step(val hour: Int) { Place(7), Search(9), Always(13), Follow(17), Widget(19) }

/**
 * The first start, as one day at the lake: it begins at dawn, and every answer moves the sun along the same
 * timeline that later holds the hours.
 */
@Composable
fun Welcome(
    step: Step, count: Int, denied: Boolean, known: String?, always: String,
    onLive: () -> Unit, onKeep: () -> Unit, onStep: (Step) -> Unit, onPick: (Found) -> Unit, onAlways: (Boolean) -> Unit, onFollow: (Boolean) -> Unit, onWidget: (Boolean) -> Unit,
) {
    val context = LocalContext.current
    val director = remember { Director(SceneDay.blank(SunClock.Reference), Step.Place.hour) }
    LaunchedEffect(step) { director.select(step.hour) }
    BackHandler(step != Step.Place) { onStep(if (step == Step.Follow) Step.Always else Step.Place) }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val density = LocalDensity.current
        val scale = Theatre.scaleFor(constraints.maxWidth)
        val bottom = WindowInsets.navigationBars.getBottom(density)
        val need = with(density) { 356.dp.roundToPx() }
        val above = Theatre.skyFor(constraints.maxHeight - bottom - need + 14 * scale, 0, scale)
        val theatre = remember(constraints.maxWidth, above) { Theatre(constraints.maxWidth, scale, above) }
        val show = remember(theatre) { Show(theatre, director) }
        val lettering = remember(scale) { Lettering(context, scale.toFloat()) }
        Running(show)
        val tint = tints(show.inks)
        val rise by animateIntAsState(if (step == Step.Search) (theatre.height * 0.56f).toInt() else 0, tween(520), label = "rise")
        Spacer(Modifier.fillMaxSize().background(tint.ink).drawBehind { scene(show, lettering, null, rise, tint.ink) })

        val edge = with(density) { (20 * scale + theatre.left).toDp() }
        val number = when (step) { Step.Place, Step.Search -> 1; Step.Always, Step.Follow -> 2; Step.Widget -> 3 }
        val progress = stringResource(R.string.welcome_step, number, count)
        AnimatedContent(
            step, Modifier.fillMaxSize(),
            transitionSpec = { fadeIn(tween(320, 160)) togetherWith fadeOut(tween(160)) }, label = "step",
        ) { now ->
            if (now == Step.Search) Column(
                Modifier.fillMaxSize().padding(top = with(density) { (theatre.height * 0.44f).toInt().toDp() }).imePadding().navigationBarsPadding().verticalScroll(rememberScrollState()).padding(horizontal = edge),
            ) { PlaceSearch(tint, scale, true) { onPick(it) } }
            else Column(Modifier.fillMaxSize().padding(top = with(density) { (theatre.height - 4 * scale).toDp() }).navigationBarsPadding().padding(horizontal = edge).padding(bottom = 18.dp), Arrangement.SpaceBetween) {
                Column(Modifier.fillMaxWidth()) {
                    BasicText(progress, style = TextStyle(tint.mist, 14.sp, fontFamily = Sans))
                    BasicText(
                        stringResource(when (now) { Step.Always -> R.string.welcome_always; Step.Follow -> R.string.welcome_follow; Step.Widget -> R.string.welcome_widget; else -> R.string.welcome_place }),
                        Modifier.padding(top = 4.dp).semantics { heading() }, TextStyle(tint.light, 26.sp, fontFamily = Sans, lineHeight = 31.sp),
                    )
                    BasicText(
                        when (now) {
                            Step.Always -> stringResource(R.string.welcome_always_text)
                            Step.Follow -> stringResource(R.string.welcome_follow_text, always)
                            Step.Widget -> stringResource(R.string.welcome_widget_text)
                            else -> stringResource(if (denied) R.string.welcome_denied else R.string.welcome_place_text)
                        },
                        Modifier.padding(top = 8.dp), TextStyle(tint.mist, 16.sp, fontFamily = Sans, lineHeight = 21.sp),
                    )
                }
                Column(Modifier.fillMaxWidth().padding(top = 14.dp), Arrangement.spacedBy(10.dp), Alignment.Start) {
                    @Composable fun main(label: Int, icon: Icon? = null, onClick: () -> Unit) = PixelButton(stringResource(label), tint.light, tint.ink, scale, Modifier.fillMaxWidth(), icon, onClick)
                    @Composable fun other(label: String, icon: Icon? = null, onClick: () -> Unit) = PixelButton(label, tint.deep, tint.light, scale, Modifier.fillMaxWidth(), icon, onClick)
                    when (now) {
                        Step.Always -> { main(R.string.welcome_yes) { onAlways(true) }; other(stringResource(R.string.welcome_no)) { onAlways(false) } }
                        Step.Follow -> { main(R.string.welcome_continue) { onFollow(true) }; other(stringResource(R.string.welcome_later)) { onFollow(false) } }
                        Step.Widget -> { main(R.string.welcome_widget_add) { onWidget(true) }; other(stringResource(R.string.welcome_finish)) { onWidget(false) } }
                        else -> {
                            main(R.string.welcome_live, Icon.Here, onLive)
                            other(stringResource(R.string.welcome_pick), Icon.Search) { onStep(Step.Search) }
                            if (known != null) other(stringResource(R.string.welcome_keep, known), Icon.Pin, onKeep)
                        }
                    }
                }
            }
        }
    }
}
