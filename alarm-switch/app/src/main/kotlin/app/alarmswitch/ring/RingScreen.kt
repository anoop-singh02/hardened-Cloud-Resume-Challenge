package app.alarmswitch.ring

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.alarmswitch.Alarms
import app.alarmswitch.Time
import app.alarmswitch.core.Occurrence
import app.alarmswitch.core.Stretch
import app.alarmswitch.core.Where
import app.alarmswitch.core.Wording
import app.alarmswitch.core.restAfter
import app.alarmswitch.core.ringAgain
import app.alarmswitch.core.ringing
import app.alarmswitch.core.startAt
import app.alarmswitch.core.starts
import app.alarmswitch.core.underWay
import app.alarmswitch.ui.OneLine
import app.alarmswitch.ui.Times
import app.alarmswitch.ui.Type
import app.alarmswitch.ui.rememberNow
import app.alarmswitch.ui.shades
import app.alarmswitch.wording
import java.time.Instant
import java.time.ZoneId
import kotlin.math.min
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private const val AGAIN_MINUTES = 5

/** What this screen shows once nothing rings any more. */
internal sealed interface After {
    data class Stopped(val alarm: Occurrence) : After

    /** Somebody wants to sleep longer, and is asked until when. */
    data class Longer(val alarm: Occurrence) : After
    data class Moved(val to: Instant) : After
    data object Again : After
    data object Finished : After
    data object Kept : After
}

/** Somebody said "I'm up", and is asked whether to switch off the rest. Each time is a new question. */
internal class Asked(val where: Where) : After

/** [asked] is a question that was brought here from outside. */
@Composable
internal fun RingScreen(asked: Asked? = null, onClose: () -> Unit) {
    val alarms = Alarms.of(LocalContext.current)
    val book by alarms.book.collectAsStateWithLifecycle()
    val ringing by RingService.ringing.collectAsStateWithLifecycle()
    var after by remember(asked) { mutableStateOf<After?>(asked) }
    val words = LocalContext.current.wording()
    val zone = ZoneId.systemDefault()

    val stop = { then: After ->
        after = then
        RingService.stop(Where.ALARM_SCREEN)
    }
    val again = { alarm: Occurrence ->
        stop(After.Again)
        alarms.later { change(Where.ALARM_SCREEN) { now, _ -> ringAgain(alarm, AGAIN_MINUTES, now) } }
    }

    val alarm = ringing
    LaunchedEffect(alarm?.at) {
        // What was on the screen before belongs to an earlier alarm.
        if (alarm != null) after = null
    }
    if (alarm != null) {
        Ringing(
            alarm = alarm,
            rest = book.restAfter(alarm, zone),
            words = words,
            onStop = { stop(After.Stopped(alarm)) },
            onUp = { stop(Asked(Where.ALARM_SCREEN)) },
            onAgain = { again(alarm) },
        )
        return
    }

    val shown = after
    LaunchedEffect(shown) {
        when (shown) {
            is Asked, is After.Longer -> delay(30_000)
            is After.Stopped -> delay(12_000)
            // Stopped from the notification or the widget: nothing more to say here.
            null -> Unit
            else -> delay(5_000)
        }
        onClose()
    }
    val now = rememberNow()
    val rest = remember(book, now, shown) { book.underWay(Time.now(), zone) }
    when (shown) {
        is After.Stopped -> Stopped(
            rest = rest, words = words, onLonger = { after = After.Longer(shown.alarm) },
            onUp = { after = Asked(Where.ALARM_SCREEN) }, onAgain = { again(shown.alarm) }, onClose = onClose,
        )
        is After.Longer -> SleepUntil(
            times = remember(book, now) { book.starts(now, zone, 6) }, words = words,
            onPick = { at ->
                after = After.Moved(at)
                alarms.later { change(Where.ALARM_SCREEN) { moment, z -> startAt(at, moment, z) } }
            },
            onCancel = { after = After.Stopped(shown.alarm) },
        )
        is After.Moved -> Farewell("Rings again at ${words.clock(shown.to)}", "Until then it stays quiet.", onClose)
        is Asked -> if (rest == null) {
            Farewell("Nothing is left this morning", next(book.ringing(now, zone).firstOrNull()?.at, now, words), onClose)
        } else {
            Question(
                rest, words,
                onYes = {
                    after = After.Finished
                    alarms.later { finish(shown.where) }
                },
                onNo = { after = After.Kept },
            )
        }
        After.Kept -> Farewell("They stay on", rest?.let { "Next one at ${words.clock(it.first.at)}." }.orEmpty(), onClose)
        After.Finished -> Farewell("The rest are off", next(book.ringing(now, zone).firstOrNull()?.at, now, words), onClose)
        After.Again -> Farewell("Rings again in $AGAIN_MINUTES minutes", "", onClose)
        null -> Box(Modifier.fillMaxSize().background(shades.night))
    }
}

private fun next(at: Instant?, now: Instant, words: Wording) =
    if (at == null) "Nothing else is set." else "Next alarm: ${words.dayInSentence(at, now)} at ${words.clock(at)}."

@Composable
private fun Ringing(alarm: Occurrence, rest: Stretch?, words: Wording, onStop: () -> Unit, onUp: () -> Unit, onAgain: () -> Unit) {
    val now = rememberNow()
    val title = listOf(alarm.set.name.trim(), "${words.clock(alarm.at)} alarm").filter { it.isNotEmpty() }.joinToString(", ")
    val note = when {
        rest == null -> "Nothing else is set after this one."
        rest.count == 1 -> "One more at ${words.clock(rest.first.at)}."
        else -> "Next one at ${words.clock(rest.first.at)}, ${rest.count} left."
    }
    WordsAndButtons(
        words = {
            Text(title, color = shades.moonSoft, style = Type.strong)
            BigTime(words.digits(now))
            Text(note, color = shades.moon, style = Type.heading)
        },
        buttons = {
            BigButton("Stop", onStop)
            if (rest == null) {
                QuietButton("Ring again in $AGAIN_MINUTES minutes", onClick = onAgain)
            } else {
                QuietButton("I'm up", note = "Asks about ${words.others(rest)}", onClick = onUp)
            }
        },
    )
}

/** Words over buttons, or next to them on a phone that lies on its side. */
@Composable
private fun WordsAndButtons(words: @Composable ColumnScope.() -> Unit, buttons: @Composable ColumnScope.() -> Unit) {
    BoxWithConstraints(Modifier.fillMaxSize().background(shades.night).safeDrawingPadding().padding(EDGE)) {
        val stacked = Arrangement.spacedBy(GAP, Alignment.Bottom)
        if (maxHeight < 480.dp) {
            // Smaller by as much whatever they say, so that each stays where it was.
            val smaller = LocalDensity.current.let { Density(it.density * min(1f, maxHeight / MOST_HEIGHT), it.fontScale) }
            Row(Modifier.fillMaxSize(), Arrangement.spacedBy(24.dp)) {
                Words(Modifier.weight(1.2f).fillMaxHeight(), words)
                CompositionLocalProvider(LocalDensity provides smaller) {
                    Column(Modifier.weight(1f).fillMaxHeight(), stacked, content = buttons)
                }
            }
        } else {
            Column(Modifier.fillMaxSize()) {
                Words(Modifier.weight(1f).fillMaxWidth().padding(bottom = GAP), words)
                Column(Modifier.fillMaxWidth(), stacked, content = buttons)
            }
        }
    }
}

@Composable
private fun Words(modifier: Modifier, words: @Composable ColumnScope.() -> Unit) =
    Box(modifier, Alignment.CenterStart) { Column(Modifier.shrinking(), content = words) }

/** What needs more height than there is becomes smaller as a whole, so nothing is cut off. */
private fun Modifier.shrinking() = layout { measurable, room ->
    val whole = measurable.measure(room.copy(maxHeight = Constraints.Infinity))
    val scale = min(1f, room.maxHeight / whole.height.toFloat())
    layout((whole.width * scale).toInt(), (whole.height * scale).toInt()) {
        whole.placeWithLayer(0, 0) {
            scaleX = scale
            scaleY = scale
            transformOrigin = TransformOrigin(0f, 0f)
        }
    }
}

private val EDGE = 24.dp
private val GAP = 14.dp
private val STOP_HEIGHT = 116.dp
private val UP_HEIGHT = 84.dp

/** What the question takes. */
private val MOST_HEIGHT = UP_HEIGHT + GAP * 4 + STOP_HEIGHT + UP_HEIGHT

/** As large as fits, whatever the phone's text size. */
@Composable
private fun BigTime(text: String, largest: Int = 148) {
    BasicText(
        text, Modifier.fillMaxWidth(), Type.clock.copy(color = shades.moon), maxLines = 1,
        autoSize = TextAutoSize.StepBased(minFontSize = 48.sp, maxFontSize = largest.sp, stepSize = 2.sp),
    )
}

@Composable
private fun BigButton(text: String, onClick: () -> Unit) {
    Box(
        Modifier.fillMaxWidth().height(STOP_HEIGHT).clip(CircleShape).background(shades.dusk).clickable(role = Role.Button, onClick = onClick),
        Alignment.Center,
    ) { OneLine(text, shades.moon, Type.title.copy(fontSize = 34.sp), Modifier.padding(horizontal = EDGE)) }
}

/** What everything but Stop is drawn on. */
private val quiet: Color @Composable get() = shades.moon.copy(alpha = 0.12f)

@Composable
private fun QuietButton(text: String, modifier: Modifier = Modifier, note: String = "", onClick: () -> Unit) {
    Box(
        modifier.fillMaxWidth().height(UP_HEIGHT).clip(CircleShape).background(quiet).clickable(role = Role.Button, onClick = onClick),
        Alignment.Center,
    ) { ButtonWords(text, note) }
}

@Composable
private fun ButtonWords(text: String, note: String) =
    Column(Modifier.padding(horizontal = 20.dp, vertical = 8.dp).shrinking(), horizontalAlignment = Alignment.CenterHorizontally) {
        OneLine(text, shades.moon, Type.heading)
        if (note.isNotEmpty()) OneLine(note, shades.moon, Type.small)
    }

/**
 * Switching off a whole morning should not happen by accident, so it takes a second's press. With a
 * screen reader a double tap is already deliberate, and is enough.
 */
@Composable
private fun HoldButton(text: String, note: String, onDone: () -> Unit) {
    val moon = shades.moon
    val held = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    Box(
        Modifier.fillMaxWidth().height(UP_HEIGHT).clip(CircleShape).background(moon.copy(alpha = 0.12f))
            .drawBehind {
                drawRect(moon.copy(alpha = 0.22f), size = Size(size.width * held.value, size.height))
            }
            .pointerInput(onDone) {
                detectTapGestures(
                    onPress = {
                        val filling = scope.launch {
                            held.animateTo(1f, tween(900, easing = LinearEasing))
                            haptics.performHapticFeedback(HapticFeedbackType.Confirm)
                            onDone()
                        }
                        tryAwaitRelease()
                        filling.cancel()
                        scope.launch { held.animateTo(0f, tween(220)) }
                    },
                )
            }
            .semantics(mergeDescendants = true) {
                role = Role.Button
                onClick { onDone(); true }
            },
        Alignment.Center,
    ) { ButtonWords(text, note) }
}

/**
 * One alarm was stopped here. Says what comes next. A thumb may still be resting where Stop was, or
 * come down there once more, so nothing is there any longer.
 */
@Composable
private fun Stopped(rest: Stretch?, words: Wording, onLonger: () -> Unit, onUp: () -> Unit, onAgain: () -> Unit, onClose: () -> Unit) {
    WordsAndButtons(
        words = {
            if (rest == null) {
                Text("That was the last one", color = shades.moon, style = LARGE)
            } else {
                Text("Next one at", color = shades.moonSoft, style = Type.heading)
                BigTime(words.digits(rest.first.at), largest = 112)
                val left = if (rest.count == 1) "It is the last one." else "${rest.count} left until ${words.clock(rest.last.at)}."
                Text(left, color = shades.moon, style = Type.heading)
            }
            Spacer(Modifier.height(STOP_HEIGHT / 2))
        },
        buttons = {
            if (rest != null) QuietButton("Sleep longer", onClick = onLonger)
            Spacer(Modifier.height(STOP_HEIGHT))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                QuietButton("Close", Modifier.weight(1f), onClick = onClose)
                if (rest == null) {
                    QuietButton("Ring again", Modifier.weight(1f), "In $AGAIN_MINUTES minutes", onAgain)
                } else {
                    QuietButton("I'm up", Modifier.weight(1f), onClick = onUp)
                }
            }
        },
    )
}

/**
 * A few times to sleep until. Nothing is where "Sleep longer" and Stop were, so touching either again
 * picks none of them.
 */
@Composable
private fun SleepUntil(times: List<Instant>, words: Wording, onPick: (Instant) -> Unit, onCancel: () -> Unit) {
    WordsAndButtons(
        words = {
            Text("Sleep until", color = shades.moon, style = LARGE)
            Times(times.map(words::clock), -1, { onPick(times[it]) }, Modifier.padding(top = 20.dp), height = 72.dp, colour = quiet)
        },
        buttons = {
            Spacer(Modifier.height(UP_HEIGHT + GAP + STOP_HEIGHT))
            QuietButton("Cancel", onClick = onCancel)
        },
    )
}

/**
 * The only thing outside the app's own pages that can switch off a morning under way. "Keep them on"
 * is where Stop was and nothing is where "I'm up" was, so touching either again changes nothing.
 */
@Composable
private fun Question(rest: Stretch, words: Wording, onYes: () -> Unit, onNo: () -> Unit) {
    val one = rest.count == 1
    WordsAndButtons(
        words = {
            Text("Switch off ${words.others(rest)}?", color = shades.moon, style = LARGE)
            Spacer(Modifier.height(12.dp))
            Text(words.times(rest), color = shades.moonSoft, style = Type.heading)
        },
        buttons = {
            HoldButton("Yes, I'm up", if (one) "Hold to switch it off" else "Hold to switch them off", onYes)
            Spacer(Modifier.height(GAP))
            BigButton(if (one) "Keep it on" else "Keep them on", onNo)
            Box(Modifier.fillMaxWidth().height(UP_HEIGHT), Alignment.Center) {
                OneLine(if (one) "Without an answer it stays on." else "Without an answer they stay on.", shades.moonSoft, Type.strong)
            }
        },
    )
}

/** With lines of like length, so that no "AM" stands alone on the second one. */
private val LARGE = Type.title.copy(fontSize = 40.sp, lineHeight = 46.sp, lineBreak = LineBreak.Heading)

@Composable
private fun Farewell(title: String, note: String, onClose: () -> Unit) {
    Words(
        Modifier.fillMaxSize().background(shades.night).clickable(onClickLabel = "Close", onClick = onClose)
            .safeDrawingPadding().padding(EDGE),
    ) {
        Text(title, color = shades.moon, style = LARGE)
        if (note.isNotEmpty()) {
            Spacer(Modifier.height(12.dp))
            Text(note, color = shades.moonSoft, style = Type.heading)
        }
    }
}
