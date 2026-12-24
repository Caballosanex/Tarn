package dev.asanchezbl.tarn.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.asanchezbl.tarn.scene.Icon
import dev.asanchezbl.tarn.scene.Palette
import dev.asanchezbl.tarn.scene.Sheet
import dev.asanchezbl.tarn.shared.R as Shared

val Sans = FontFamily(Font(Shared.font.tarn_sans))

/** The inks as Compose colours, easing along when the light changes. */
class Tints(val ink: Color, val deep: Color, val mist: Color, val light: Color)

@Composable
fun tints(p: Palette): Tints {
    @Composable fun ease(c: Int): Color = animateColorAsState(Color(c), tween(300), label = "ink").value
    return Tints(ease(p.ink), ease(p.deep), ease(p.mist), ease(p.light))
}

@Composable
fun PixelIcon(icon: Icon, scale: Int, tint: Color, modifier: Modifier = Modifier) {
    val mask = remember(icon) { Sheet(Sheet.ICON, Sheet.ICON).run { clear(); icon(icon, 0, 0, shadow = false); mask(3) } }
    Spacer(modifier.size(with(LocalDensity.current) { (Sheet.ICON * scale).toDp() }).drawBehind { pixels(mask, 0, 0, scale, tint) })
}

/** A block of one ink. The main choice is [back]ed by the lightest one. */
@Composable
fun PixelButton(label: String, back: Color, ink: Color, scale: Int, modifier: Modifier = Modifier, icon: Icon? = null, onClick: () -> Unit) {
    Box(
        modifier.clip(PixelCorners(5, scale)).background(back).clickable(role = Role.Button, onClick = onClick).heightIn(min = 52.dp).padding(horizontal = 20.dp, vertical = 10.dp),
        Alignment.Center,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (icon != null) PixelIcon(icon, maxOf(1, scale - 1), ink, Modifier.padding(end = 0.dp))
            BasicText(label, if (icon != null) Modifier.padding(start = 10.dp) else Modifier, TextStyle(ink, 17.sp, fontFamily = Sans))
        }
    }
}

/** A line of text that does something, across the whole width. */
@Composable
fun ActionRow(label: String, ink: Color, onClick: () -> Unit) = BasicText(
    label, Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick).heightIn(min = 48.dp).padding(vertical = 13.dp),
    TextStyle(ink, 16.sp, fontFamily = Sans, lineHeight = 21.sp),
)

/**
 * Pulling the page down past its top fetches the forecast. The page itself stays where it is, and a turning arrow
 * comes down over the sky, in the same round plate the watch uses.
 */
class Pull(private val reach: Float, private val haptics: HapticFeedback) : NestedScrollConnection {
    var amount by mutableFloatStateOf(0f)
        private set
    var busy by mutableStateOf(false)
    var onRefresh: () -> Unit = {}
    private var felt = false

    /** 0 is out of sight, 1 is far enough to let go. */
    val share: Float get() = amount / reach

    override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
        if (source != NestedScrollSource.UserInput || available.y >= 0f || amount <= 0f || busy) return Offset.Zero
        val back = maxOf(available.y, -amount * 2f)
        amount += back / 2f
        feel()
        return Offset(0f, back)
    }

    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
        if (source != NestedScrollSource.UserInput || available.y <= 0f || busy) return Offset.Zero
        // It gets heavier the further it goes.
        amount += available.y / 2f * (1f - (amount / (reach * 1.7f)).coerceIn(0f, 1f))
        feel()
        return Offset(0f, available.y)
    }

    private fun feel() {
        val far = share >= 1f
        if (far && !felt) haptics.performHapticFeedback(HapticFeedbackType.GestureThresholdActivate)
        felt = far
    }

    override suspend fun onPreFling(available: Velocity): Velocity {
        if (amount <= 0f || busy) return Velocity.Zero
        if (share >= 1f) { busy = true; onRefresh() }
        glide(if (busy) reach * 0.8f else 0f)
        return available
    }

    /** Puts the arrow away once the answer is in. */
    suspend fun finish() { busy = false; felt = false; glide(0f) }

    private suspend fun glide(to: Float) { Animatable(amount).animateTo(to, tween(220)) { amount = value } }
}

/** The turning arrow for [pull], under a status bar [top] pixels high. */
@Composable
fun PullArrow(pull: Pull, top: Int, scale: Int, inks: Palette, spoken: String, modifier: Modifier = Modifier) {
    val spin = remember { Animatable(0f) }
    LaunchedEffect(pull.busy) {
        if (pull.busy) spin.animateTo(spin.value + 1f, infiniteRepeatable(tween(1100, easing = LinearEasing))) else spin.snapTo(0f)
    }
    if (pull.amount <= 0f) return
    val frames = remember { HashMap<Int, Triple<ImageBitmap, ImageBitmap, ImageBitmap>>() }
    val size = 36
    Spacer(
        modifier.size(with(LocalDensity.current) { (size * scale).toDp() })
            .semantics { if (pull.busy) { contentDescription = spoken; liveRegion = LiveRegionMode.Polite } }
            .drawBehind {
                val turn = if (pull.busy) spin.value else pull.share * 0.75f
                val step = ((turn % 1f + 1f) % 1f * 12f).toInt()
                val ready = pull.busy || pull.share >= 1f
                val (ink, rim, light) = frames.getOrPut(step * 2 + if (ready) 1 else 0) {
                    val sheet = Sheet(size, size)
                    sheet.clear()
                    sheet.plate(size / 2, size / 2, 14.5f, if (ready) 3 else 1)
                    sheet.arrow(size / 2, size / 2, step / 12f, if (ready) 3 else 2)
                    Triple(sheet.mask(0), sheet.mask(1), sheet.mask(if (ready) 3 else 2))
                }
                val y = (-size * scale + (top + size * scale + 6 * scale) * pull.share.coerceAtMost(1.25f)).toInt() / scale * scale
                pixels(ink, 0, y, scale, Color(inks.ink))
                pixels(rim, 0, y, scale, Color(inks.deep))
                pixels(light, 0, y, scale, Color(if (ready) inks.light else inks.mist))
            },
    )
}
