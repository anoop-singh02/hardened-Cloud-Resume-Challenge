package app.alarmswitch.ring

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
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
import app.alarmswitch.core.underWay
import app.alarmswitch.ui.Shades
import app.alarmswitch.ui.Type
import app.alarmswitch.ui.rememberNow
import app.alarmswitch.ui.shades
import app.alarmswitch.wording
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private const val AGAIN_MINUTES = 5

/** What this screen shows once nothing rings any more. */
internal sealed interface After {
    data class Stopped(val alarm: Occurrence) : After
    data object Again : After
    data object Finished : After
    data object Kept : After
}

/** Somebody said "I'm up", and is asked whether to switch off the rest. Each time is a new question. */
internal class Asked(val where: Where) : After

/** [asked] is a question that was brought here from outside. [onLevel] gets the loudness as it climbs, and null once it is quiet. */
@Composable
internal fun RingScreen(asked: Asked? = null, onClose: () -> Unit, onLevel: (Float?) -> Unit = {}) {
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
            onLevel = onLevel,
            onStop = { stop(After.Stopped(alarm)) },
            onUp = { stop(Asked(Where.ALARM_SCREEN)) },
            onAgain = { again(alarm) },
        )
        return
    }

    val shown = after
    LaunchedEffect(shown) {
        onLevel(null)
        when (shown) {
            is Asked -> delay(30_000)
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
            rest = rest, words = words,
            onUp = { after = Asked(Where.ALARM_SCREEN) }, onAgain = { again(shown.alarm) }, onClose = onClose,
        )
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

/** The screen is painted twice, in the dark and in the light, and the light rises with the sound. */
private class Paint(val text: Color, val soft: Color, val button: Color, val onButton: Color)

private fun Shades.unlit() = Paint(text = moon, soft = moonSoft, button = lit, onButton = ink)
private fun Shades.lit() = Paint(text = ink, soft = inkSoft, button = ink, onButton = lit)

@Composable
private fun Ringing(
    alarm: Occurrence,
    rest: Stretch?,
    words: Wording,
    onLevel: (Float?) -> Unit,
    onStop: () -> Unit,
    onUp: () -> Unit,
    onAgain: () -> Unit,
) {
    val level by RingService.level.collectAsStateWithLifecycle()
    val light by animateFloatAsState(level / 100, tween(140, easing = LinearEasing), label = "light")
    LaunchedEffect(Unit) {
        // Twice a second is as smooth as the eye needs, and spares the window manager.
        snapshotFlow { (level / 2).toInt() * 2f }.collect {
            onLevel(it)
            delay(500)
        }
    }

    val shades = shades
    val face = @Composable { paint: Paint, live: Boolean -> Face(alarm, rest, words, paint, live, onStop, onUp, onAgain) }
    Box(Modifier.fillMaxSize().background(shades.night)) {
        face(shades.unlit(), true)
        Box(
            Modifier.matchParentSize().clearAndSetSemantics {}.drawWithContent {
                clipRect(top = size.height * (1 - light)) {
                    drawRect(shades.lit)
                    this@drawWithContent.drawContent()
                }
            },
        ) { face(shades.lit(), false) }
    }
}

@Composable
private fun Face(
    alarm: Occurrence,
    rest: Stretch?,
    words: Wording,
    paint: Paint,
    live: Boolean,
    onStop: () -> Unit,
    onUp: () -> Unit,
    onAgain: () -> Unit,
) {
    val now = rememberNow()
    val title = listOf(alarm.set.name.trim(), "${words.clock(alarm.at)} alarm").filter { it.isNotEmpty() }.joinToString(", ")
    val note = when {
        rest == null -> "Nothing else is set after this one."
        rest.count == 1 -> "One more at ${words.clock(rest.first.at)}."
        else -> "Next one at ${words.clock(rest.first.at)}, ${rest.count} left."
    }
    WordsAndButtons(
        words = {
            Text(title, color = paint.soft, style = Type.strong)
            BigTime(words.digits(now), paint.text)
            Text(note, color = paint.text, style = Type.heading)
        },
        buttons = {
            BigButton("Stop", paint, live, onStop)
            if (rest == null) {
                QuietButton("Ring again in $AGAIN_MINUTES minutes", paint, live, onClick = onAgain)
            } else {
                QuietButton("I'm up", paint, live, note = "Asks about ${words.others(rest)}", onClick = onUp)
            }
        },
    )
}

/** Words over buttons, or next to them on a phone that lies on its side. */
@Composable
private fun WordsAndButtons(
    modifier: Modifier = Modifier,
    words: @Composable ColumnScope.() -> Unit,
    buttons: @Composable ColumnScope.() -> Unit,
) {
    BoxWithConstraints(modifier.fillMaxSize().safeDrawingPadding().padding(EDGE)) {
        val stacked = Arrangement.spacedBy(GAP, Alignment.Bottom)
        if (maxHeight < 480.dp) {
            Row(Modifier.fillMaxSize(), Arrangement.spacedBy(24.dp)) {
                Column(Modifier.weight(1.2f).fillMaxHeight(), Arrangement.Center, content = words)
                Column(Modifier.weight(1f).fillMaxHeight(), stacked, content = buttons)
            }
        } else {
            Column(Modifier.fillMaxSize()) {
                Column(Modifier.weight(1f).fillMaxWidth(), Arrangement.Center, content = words)
                Column(Modifier.fillMaxWidth(), stacked, content = buttons)
            }
        }
    }
}

private val EDGE = 24.dp
private val GAP = 14.dp
private val STOP_HEIGHT = 116.dp
private val UP_HEIGHT = 84.dp

/** As large as fits, whatever the phone's text size. */
@Composable
private fun BigTime(text: String, colour: Color, largest: Int = 148) {
    BasicText(
        text, Modifier.fillMaxWidth(), Type.clock.copy(color = colour), maxLines = 1,
        autoSize = TextAutoSize.StepBased(minFontSize = 48.sp, maxFontSize = largest.sp, stepSize = 2.sp),
    )
}

@Composable
private fun BigButton(text: String, paint: Paint, live: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.fillMaxWidth().height(STOP_HEIGHT).clip(CircleShape).background(paint.button)
            .then(if (live) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier),
        Alignment.Center,
    ) { Text(text, color = paint.onButton, style = Type.title.copy(fontSize = 34.sp), textAlign = TextAlign.Center) }
}

@Composable
private fun QuietButton(text: String, paint: Paint, live: Boolean, modifier: Modifier = Modifier, note: String = "", onClick: () -> Unit) {
    Column(
        modifier.fillMaxWidth().height(UP_HEIGHT).clip(CircleShape).background(paint.text.copy(alpha = 0.12f))
            .then(if (live) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier),
        Arrangement.Center, Alignment.CenterHorizontally,
    ) {
        Text(text, color = paint.text, style = Type.heading, textAlign = TextAlign.Center)
        if (note.isNotEmpty()) Text(note, color = paint.text, style = Type.small)
    }
}

/**
 * Switching off a whole morning should not happen by accident, so it takes a second's press. With a
 * screen reader a double tap is already deliberate, and is enough.
 */
@Composable
private fun HoldButton(text: String, note: String, paint: Paint, onDone: () -> Unit) {
    val held = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    Column(
        Modifier.fillMaxWidth().height(UP_HEIGHT).clip(CircleShape).background(paint.text.copy(alpha = 0.12f))
            .drawBehind {
                drawRect(paint.text.copy(alpha = 0.22f), size = Size(size.width * held.value, size.height))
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
        Arrangement.Center, Alignment.CenterHorizontally,
    ) {
        Text(text, color = paint.text, style = Type.heading)
        Text(note, color = paint.text, style = Type.small)
    }
}

/**
 * One alarm was stopped here. Says what comes next. A thumb may still be resting where Stop was, or
 * come down there once more, so nothing is there any longer.
 */
@Composable
private fun Stopped(rest: Stretch?, words: Wording, onUp: () -> Unit, onAgain: () -> Unit, onClose: () -> Unit) {
    val paint = shades.unlit()
    WordsAndButtons(
        Modifier.background(shades.night),
        words = {
            if (rest == null) {
                Text("That was the last one", color = paint.text, style = LARGE)
            } else {
                Text("Next one at", color = paint.soft, style = Type.heading)
                BigTime(words.digits(rest.first.at), paint.text, largest = 112)
                val left = if (rest.count == 1) "It is the last one." else "${rest.count} left until ${words.clock(rest.last.at)}."
                Text(left, color = paint.text, style = Type.heading)
            }
            Spacer(Modifier.height(STOP_HEIGHT / 2))
        },
        buttons = {
            Spacer(Modifier.height(STOP_HEIGHT))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                QuietButton("Close", paint, true, Modifier.weight(1f), onClick = onClose)
                if (rest == null) {
                    QuietButton("Ring again", paint, true, Modifier.weight(1f), "In $AGAIN_MINUTES minutes", onAgain)
                } else {
                    QuietButton("I'm up", paint, true, Modifier.weight(1f), onClick = onUp)
                }
            }
        },
    )
}

/**
 * The only thing outside the app's own pages that can switch off a morning under way. "Keep them on"
 * is where Stop was and nothing is where "I'm up" was, so touching either again changes nothing.
 */
@Composable
private fun Question(rest: Stretch, words: Wording, onYes: () -> Unit, onNo: () -> Unit) {
    val paint = shades.unlit()
    val one = rest.count == 1
    WordsAndButtons(
        Modifier.background(shades.night),
        words = {
            Text("Switch off ${words.others(rest)}?", color = paint.text, style = LARGE)
            Spacer(Modifier.height(12.dp))
            Text(words.times(rest), color = paint.soft, style = Type.heading)
        },
        buttons = {
            HoldButton("Yes, I'm up", if (one) "Hold to switch it off" else "Hold to switch them off", paint, onYes)
            Spacer(Modifier.height(GAP))
            BigButton(if (one) "Keep it on" else "Keep them on", paint, true, onNo)
            Box(Modifier.fillMaxWidth().height(UP_HEIGHT), Alignment.Center) {
                Text(if (one) "Without an answer it stays on." else "Without an answer they stay on.", color = paint.soft, style = Type.strong)
            }
        },
    )
}

private val LARGE = Type.title.copy(fontSize = 40.sp, lineHeight = 46.sp)

@Composable
private fun Farewell(title: String, note: String, onClose: () -> Unit) {
    Column(
        Modifier.fillMaxSize().background(shades.night).clickable(onClickLabel = "Close", onClick = onClose)
            .safeDrawingPadding().padding(24.dp),
        Arrangement.Center,
    ) {
        Text(title, color = shades.moon, style = LARGE)
        if (note.isNotEmpty()) {
            Spacer(Modifier.height(12.dp))
            Text(note, color = shades.moonSoft, style = Type.heading)
        }
    }
}
