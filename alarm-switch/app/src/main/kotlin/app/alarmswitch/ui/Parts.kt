package app.alarmswitch.ui

import androidx.annotation.DrawableRes
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asComposePath
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import app.alarmswitch.Stairs
import app.alarmswitch.Time
import app.alarmswitch.core.Step
import java.time.Instant
import kotlin.math.roundToInt
import kotlinx.coroutines.delay

/** The current minute, kept up to date while the screen is showing. */
@Composable
fun rememberNow(): Instant {
    var now by remember { mutableStateOf(Time.now()) }
    val owner = LocalLifecycleOwner.current
    LaunchedEffect(owner) {
        owner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                now = Time.now()
                delay(60_000 - now.toEpochMilli() % 60_000 + 5)
            }
        }
    }
    return now
}

/**
 * The run of alarms, one step each, as tall as it is loud. When the alarms come on the steps
 * rise from left to right, and when they go off they sink again.
 */
@Composable
fun Staircase(
    steps: List<Step>,
    colour: Color,
    modifier: Modifier = Modifier,
    reach: Float = 1f,
    picked: Int = -1,
    pickedColour: Color = colour,
) {
    val on = steps.any { it.state != Step.State.OFF }
    val rise = remember { Animatable(0f) }
    LaunchedEffect(on) { rise.animateTo(if (on) 1f else 0f, tween(if (on) 900 else 450, easing = FastOutSlowInEasing)) }
    // While they sink, the steps still need the heights they had when they were on.
    val tall = Stairs.heights(steps.map { it.copy(state = Step.State.RINGS) }, reach)

    Canvas(modifier) {
        if (steps.isEmpty()) return@Canvas
        val heights = tall.mapIndexed { i, height ->
            val turn = 0.5f * i / steps.size
            val share = ((rise.value * 1.5f) - turn).coerceIn(0f, 1f)
            Stairs.FLAT + (height - Stairs.FLAT) * share
        }
        fun draw(colour: Color, which: (Int) -> Boolean) =
            drawPath(Stairs.path(heights, size.width, size.height, which).asComposePath(), colour)
        draw(colour) { steps[it].state != Step.State.PASSED && it != picked }
        draw(colour.copy(alpha = colour.alpha * PASSED)) { steps[it].state == Step.State.PASSED && it != picked }
        if (picked in steps.indices) draw(pickedColour) { it == picked }
    }
}

/** How strongly alarms that have already gone off this morning are drawn. */
const val PASSED = 0.4f

/** The switch, the same shape as on the widget. [bright] is whether it sits on a lit surface. */
@Composable
fun LampSwitch(
    on: Boolean,
    onChange: (Boolean) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    height: Dp = 48.dp,
    bright: Boolean = false,
) {
    val shades = shades
    val track by animateColorAsState(if (!on) shades.offTrack else if (bright) shades.ink else shades.lit, label = "track")
    val knob by animateColorAsState(if (!on) shades.moonSoft else if (bright) shades.lit else shades.ink, label = "knob")
    val slide by animateFloatAsState(if (on) 1f else 0f, spring(dampingRatio = 0.72f, stiffness = 480f), label = "slide")
    val haptics = LocalHapticFeedback.current
    val style = Type.button.copy(fontSize = Type.button.fontSize * (height / 54.dp).coerceIn(0.85f, 1.2f))
    Box(
        modifier
            .size(height * 2, height)
            .clip(CircleShape)
            .background(track)
            .toggleable(on, role = Role.Switch) {
                haptics.performHapticFeedback(if (it) HapticFeedbackType.ToggleOn else HapticFeedbackType.ToggleOff)
                onChange(it)
            }
            .semantics { contentDescription = label },
    ) {
        // Screen readers already hear the state from the switch itself.
        val word = Modifier.size(height).padding(horizontal = height * 0.05f).clearAndSetSemantics {}
        Box(word.align(Alignment.CenterStart).alpha(slide.coerceIn(0f, 1f)), Alignment.Center) {
            Text("On", color = knob, style = style, maxLines = 1, softWrap = false)
        }
        Box(word.align(Alignment.CenterEnd).alpha((1 - slide).coerceIn(0f, 1f)), Alignment.Center) {
            Text("Off", color = shades.moon, style = style, maxLines = 1, softWrap = false)
        }
        Box(
            Modifier
                .offset { IntOffset((height.toPx() * slide).roundToInt(), 0) }
                .size(height)
                .padding(height * 0.095f)
                .background(knob, CircleShape),
        )
    }
}

/** Words that stay on one line. Where there is not enough room, the letters become smaller, so nothing is cut off. */
@Composable
fun OneLine(text: String, colour: Color, style: TextStyle, modifier: Modifier = Modifier) = BasicText(
    text, modifier, style.copy(color = colour), maxLines = 1,
    autoSize = TextAutoSize.StepBased(minFontSize = 6.sp, maxFontSize = style.fontSize, stepSize = 0.5.sp),
)

/** A pill with a word in it. Quiet unless [strong]. */
@Composable
fun PillButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    strong: Boolean = false,
    enabled: Boolean = true,
    height: Dp = 48.dp,
    colour: Color = if (strong) shades.lit else shades.control,
    ink: Color = if (strong) shades.ink else shades.moon,
    @DrawableRes icon: Int? = null,
) {
    Row(
        modifier
            .alpha(if (enabled) 1f else 0.4f)
            .heightIn(min = height)
            .clip(CircleShape)
            .background(colour)
            .clickable(enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) Icon(painterResource(icon), null, Modifier.size(20.dp), tint = ink)
        Text(text, color = ink, style = Type.button, textAlign = TextAlign.Center)
    }
}

@Composable
fun RoundButton(@DrawableRes icon: Int, label: String, onClick: () -> Unit, modifier: Modifier = Modifier, tint: Color = shades.moon) {
    IconButton(onClick, modifier.size(48.dp)) {
        Icon(painterResource(icon), label, Modifier.size(24.dp), tint = tint)
    }
}

/** Pick one of a few. The picked one is lit and round, the others lean against it. */
@Composable
fun <T> Choice(
    options: List<T>,
    picked: T?,
    label: (T) -> String,
    onPick: (T) -> Unit,
    modifier: Modifier = Modifier,
    describe: (T) -> String = label,
) {
    Row(modifier.fillMaxWidth().selectableGroup(), Arrangement.spacedBy(3.dp)) {
        options.forEachIndexed { i, option ->
            val selected = option == picked
            val start by animateDpAsState(if (selected || i == 0) 24.dp else 8.dp, label = "corner")
            val end by animateDpAsState(if (selected || i == options.lastIndex) 24.dp else 8.dp, label = "corner")
            val fill by animateColorAsState(if (selected) shades.lit else shades.control, label = "fill")
            Segment(
                Modifier
                    .clip(RoundedCornerShape(topStart = start, bottomStart = start, topEnd = end, bottomEnd = end))
                    .background(fill)
                    .selectable(selected, role = Role.RadioButton) { onPick(option) }
                    .semantics { contentDescription = describe(option) },
            ) {
                OneLine(
                    label(option), if (selected) shades.ink else shades.moon,
                    Type.strong.copy(fontSize = Type.body.fontSize),
                    Modifier.padding(horizontal = 4.dp).clearAndSetSemantics {},
                )
            }
        }
    }
}

@Composable
private fun RowScope.Segment(modifier: Modifier, content: @Composable () -> Unit) {
    Box(Modifier.weight(1f).height(48.dp).then(modifier), Alignment.Center) { content() }
}

/** A dark plate that groups what belongs together. */
@Composable
fun Card(modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) {
    Box(modifier.fillMaxWidth().clip(RoundedCornerShape(28.dp)).background(shades.card), content = content)
}

@Composable
fun SectionTitle(text: String, above: Dp = 32.dp) {
    Text(text, Modifier.padding(top = above, bottom = 12.dp), color = shades.moon, style = Type.heading)
}
