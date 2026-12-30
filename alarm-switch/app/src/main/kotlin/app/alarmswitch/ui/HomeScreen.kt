package app.alarmswitch.ui

import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.FlowRowScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.windowInsetsTopHeight
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.alarmswitch.Alarms
import app.alarmswitch.R
import app.alarmswitch.core.AlarmSet
import app.alarmswitch.core.Book
import app.alarmswitch.core.Face
import app.alarmswitch.core.Stretch
import app.alarmswitch.core.Where
import app.alarmswitch.core.Why
import app.alarmswitch.core.Wording
import app.alarmswitch.core.face
import app.alarmswitch.core.lastMorning
import app.alarmswitch.core.look
import app.alarmswitch.core.momentNear
import app.alarmswitch.core.startAt
import app.alarmswitch.core.starts
import app.alarmswitch.core.underWay
import app.alarmswitch.update.Progress
import app.alarmswitch.update.Updates
import app.alarmswitch.wording
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.min

/** When the next alarms ring, the switch, and a way to another time. All the rest is behind "More". */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun HomeScreen(alarms: Alarms, book: Book, onEdit: (Int) -> Unit, onRecord: () -> Unit, onMore: () -> Unit) {
    val now = rememberNow()
    val zone = ZoneId.systemDefault()
    val words = LocalContext.current.wording()
    val face = remember(book, now) { book.face(now, zone, words) }
    val look = remember(book, now) { book.look(now, zone) }
    val silence = rememberCaution(alarms, book, now, words)
    val left = look.left
    var asked by rememberSaveable { mutableStateOf(false) }
    val choosing = asked && left != null
    BackHandler(choosing) { asked = false }

    val scroll = rememberScrollState()
    var panelHeight by remember { mutableIntStateOf(Int.MAX_VALUE) }
    val pastPanel by remember { derivedStateOf { scroll.value > panelHeight - 120 } }
    DarkStatusIcons(face.on && !pastPanel)

    BoxWithConstraints(Modifier.fillMaxSize().background(shades.night)) {
        val least = maxHeight * 0.6f
        // As high as the screen, or higher if it has to be. Then it scrolls.
        Column(Modifier.fillMaxSize().verticalScroll(scroll)) {
            SwitchPanel(
                face = face,
                onSwitch = { on ->
                    if (on) alarms.later { switch(true) } else silence(face.begun) { if (underWay() != null) finish(Where.APP) else switch(false) }
                },
                onTime = { asked = true },
                scrolled = { scroll.value },
                least = least,
                modifier = Modifier.onSizeChanged { panelHeight = it.height },
            )
            if (!choosing) Urgent(alarms, now.atZone(zone).toLocalDate(), words, onRecord)
            Spacer(Modifier.weight(1f))
            AnimatedContent(
                choosing, Modifier.padding(20.dp).navigationBarsPadding(),
                transitionSpec = {
                    // It has its new size at once, so that it can be scrolled to where that is needed.
                    fadeIn(tween(220)) + slideInVertically(tween(280)) { it / 6 } togetherWith fadeOut(tween(120)) using
                        SizeTransform(clip = false) { _, _ -> snap() }
                },
                contentAlignment = Alignment.BottomCenter, label = "choices",
            ) { open ->
                if (open && left != null) {
                    OtherStart(
                        first = left.first.at, on = look.on, times = remember(book, now) { book.starts(now, zone, 6) },
                        set = left.runs.singleOrNull()?.let { book.set(it.setId) }, now = now, words = words,
                        onPick = { at ->
                            asked = false
                            alarms.later { change { moment, z -> startAt(at, moment, z) } }
                        },
                        onEdit = { if (it != null) onEdit(it) else onMore() },
                        onClose = { asked = false },
                    )
                } else {
                    SideBySide {
                        val same = Modifier.weight(1f).fillMaxRowHeight()
                        if (left != null) PillButton("Change time", { asked = true }, same, height = 60.dp, colour = shades.card)
                        PillButton("More", onMore, same, height = 60.dp, colour = shades.card, dot = rememberHint(alarms) != null)
                    }
                }
            }
        }
        if (pastPanel) {
            Box(Modifier.fillMaxWidth().windowInsetsTopHeight(WindowInsets.statusBars).background(shades.night.copy(alpha = 0.92f)))
        }
    }
}

/** Buttons that share a row as long as their words fit. */
@Composable
private fun SideBySide(buttons: @Composable FlowRowScope.() -> Unit) =
    FlowRow(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp), Arrangement.spacedBy(10.dp), content = buttons)

/** The status bar sits on the lit panel, where white icons would vanish. On every other page dark ones would. */
@Composable
private fun DarkStatusIcons(dark: Boolean) {
    val view = LocalView.current
    val window = LocalActivity.current?.window ?: return
    DisposableEffect(window, view, dark) {
        val bars = WindowCompat.getInsetsController(window, view)
        bars.isAppearanceLightStatusBars = dark
        onDispose { bars.isAppearanceLightStatusBars = false }
    }
}

/** Lets go of whatever scrolls up to the status bar, so the big time does not get mixed up with the small one there. */
@Composable
private fun Modifier.fadesUnderStatusBar(scrolled: () -> Int): Modifier {
    val bar = WindowInsets.statusBars.getTop(LocalDensity.current)
    return graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }.drawWithContent {
        drawContent()
        val by = scrolled().toFloat()
        // Nothing fades as long as nothing has moved.
        val soft = min(by, 20.dp.toPx())
        if (by > 0) drawRect(Brush.verticalGradient(listOf(Color.Transparent, Color.Black), by + bar, by + bar + soft), blendMode = BlendMode.DstIn)
    }
}

/** The widget, grown to half a screen: same words, same staircase, same switch. It is no smaller than [least]. */
@Composable
private fun SwitchPanel(
    face: Face,
    onSwitch: (Boolean) -> Unit,
    onTime: () -> Unit,
    scrolled: () -> Int,
    least: Dp,
    modifier: Modifier = Modifier,
) {
    val change = tween<Color>(420)
    val ground by animateColorAsState(if (face.on) shades.lit else shades.off, change, label = "ground")
    val step by animateColorAsState(if (face.on) shades.litStep else shades.offStep, change, label = "step")
    val strong by animateColorAsState(if (face.on) shades.ink else shades.moon, change, label = "strong")
    val soft by animateColorAsState(if (face.on) shades.inkSoft else shades.moonSoft, change, label = "soft")
    val time by animateColorAsState(if (face.on) shades.ink else shades.offDim, change, label = "time")

    Box(modifier.fillMaxWidth().clip(RoundedCornerShape(bottomStart = 40.dp, bottomEnd = 40.dp)).background(ground)) {
        Staircase(face.steps, step, Modifier.matchParentSize(), reach = 0.52f)
        Column(
            Modifier.fillMaxWidth().heightIn(min = least).fadesUnderStatusBar(scrolled).statusBarsPadding()
                .padding(start = 24.dp, top = 16.dp, end = 24.dp, bottom = 24.dp),
        ) {
            if (face.digits.isEmpty()) {
                Text(face.day, color = strong, style = Type.title.copy(fontSize = 40.sp, lineHeight = 46.sp))
            } else {
                Text(face.day, color = soft, style = Type.heading)
                Row(Modifier.clip(RoundedCornerShape(24.dp)).clickable(onClickLabel = "Change time", role = Role.Button, onClick = onTime)) {
                    BasicText(
                        face.digits, Modifier.weight(1f, fill = false).alignByBaseline(), Type.clock.copy(color = time), maxLines = 1,
                        autoSize = TextAutoSize.StepBased(minFontSize = 40.sp, maxFontSize = 112.sp, stepSize = 2.sp),
                    )
                    Text(face.half, Modifier.padding(start = 8.dp).alignByBaseline(), color = time, style = Type.title)
                }
                if (face.until.isNotEmpty()) Text(face.until, color = time, style = Type.heading)
            }
            val note = when {
                face.why == Why.SKIPPED -> "Off. ${face.back}"
                !face.on -> face.back
                face.usual.isNotEmpty() -> "Only ${face.dayInSentence}. Usually ${face.usual}"
                else -> ""
            }
            if (note.isNotEmpty()) Text(note, Modifier.padding(top = 4.dp), color = strong, style = Type.strong)
            Spacer(Modifier.height(32.dp))
            Spacer(Modifier.weight(1f))
            LampSwitch(face.on, onSwitch, face.spoken, Modifier.align(Alignment.End), height = 72.dp, bright = true)
        }
    }
}

/** Has the alarms of one day begin at another time. That takes two taps, and no other day changes. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun OtherStart(
    first: Instant,
    on: Boolean,
    times: List<Instant>,
    set: AlarmSet?,
    now: Instant,
    words: Wording,
    onPick: (Instant) -> Unit,
    onEdit: (Int?) -> Unit,
    onClose: () -> Unit,
) {
    val zone = ZoneId.systemDefault()
    val title = "First alarm ${words.onDay(first, now)}"
    var other by rememberSaveable { mutableStateOf(false) }
    val seen = remember { BringIntoViewRequester() }
    LaunchedEffect(Unit) { seen.bringIntoView() }
    Column(Modifier.bringIntoViewRequester(seen)) {
        Row {
            Column(Modifier.weight(1f).padding(start = 4.dp)) {
                Text(title, color = shades.moon, style = Type.heading)
                if (set?.repeats != false) Text("The other days stay as they are.", color = shades.moonSoft, style = Type.small)
            }
            RoundButton(R.drawable.ic_close, "Close", onClose, tint = shades.moonSoft)
        }
        Times(times.map(words::clock), if (on) times.indexOf(first) else -1, { onPick(times[it]) }, Modifier.padding(vertical = 14.dp), colour = shades.card)
        SideBySide {
            val same = Modifier.weight(1f).fillMaxRowHeight()
            PillButton("Another time", { other = true }, same, colour = shades.card)
            PillButton(if (set?.repeats == false) "Change alarms" else "Change all days", { onEdit(set?.id) }, same, colour = shades.card)
        }
    }
    if (other) {
        val from = first.atZone(zone).run { hour * 60 + minute }
        PickTime(
            title, from, onPick = { onPick(momentNear(first, it, zone)) }, onClose = { other = false },
            wrong = { if (momentNear(first, it, zone) <= now) "That time has passed." else null },
        )
    }
}

/** The one thing that should not wait, if there is one. */
@Composable
private fun Urgent(alarms: Alarms, today: LocalDate, words: Wording, onRecord: () -> Unit) {
    val context = LocalContext.current
    val problem = rememberOnReturn { problems() }.firstOrNull()
    val askToNotify = rememberNotificationRequest()
    val record by alarms.diary.events.collectAsStateWithLifecycle()
    val morning = remember(record, today) { record.lastMorning(words, ZoneId.systemDefault()) }
    val updates = Updates.of(context)
    val update by updates.progress.collectAsStateWithLifecycle()
    val ready = (update as? Progress.Ready)?.release

    Box(Modifier.padding(start = 20.dp, top = 20.dp, end = 20.dp)) {
        when {
            problem != null -> Prompt(R.drawable.ic_warning, problem.title, problem.why, problem.fix) {
                if (problem == Problem.NOTIFICATIONS) askToNotify() else context.fix(problem)
            }
            morning != null && morning.bad && morning.date >= today.minusDays(1) -> Prompt(
                R.drawable.ic_warning, "Not every alarm rang", "${words.day(morning.date, today)}: ${morning.text}", "See what happened", onAction = onRecord,
            )
            ready != null -> Prompt(R.drawable.ic_update, "Version ${ready.name} is ready", "", "Install now") { updates.installNow(ready) }
        }
    }
}

/** Something to do, and the button for it. */
@Composable
internal fun Prompt(
    @DrawableRes icon: Int,
    title: String,
    text: String,
    action: String,
    second: String? = null,
    onSecond: () -> Unit = {},
    onAction: () -> Unit,
) {
    Card {
        Row(Modifier.padding(20.dp), Arrangement.spacedBy(16.dp)) {
            Icon(painterResource(icon), null, Modifier.size(24.dp), tint = shades.lit)
            Column {
                Text(title, color = shades.moon, style = Type.strong)
                if (text.isNotEmpty()) Text(text, Modifier.padding(top = 2.dp), color = shades.moonSoft, style = Type.small)
                FlowRow(Modifier.padding(top = 14.dp), Arrangement.spacedBy(8.dp), Arrangement.spacedBy(8.dp)) {
                    PillButton(action, onAction, strong = true)
                    if (second != null) PillButton(second, onSecond, colour = Color.Transparent)
                }
            }
        }
    }
}

/**
 * Switches something off, but asks first if a morning is under way and the rest of it would fall silent. People are
 * half asleep then.
 */
@Composable
internal fun rememberCaution(alarms: Alarms, book: Book, now: Instant, words: Wording): (Boolean, Alarms.() -> Unit) -> Unit {
    var asking by remember { mutableStateOf<(Alarms.() -> Unit)?>(null) }
    asking?.let { work ->
        val rest = remember(book, now) { book.underWay(now, ZoneId.systemDefault()) }
        if (rest == null) asking = null else AreYouUp(rest, words, onYes = { alarms.later(work) }, onClose = { asking = null })
    }
    return { begun, work -> if (begun) asking = work else alarms.later(work) }
}

@Composable
private fun AreYouUp(rest: Stretch, words: Wording, onYes: () -> Unit, onClose: () -> Unit) {
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("Switch off ${words.others(rest)}?", style = Type.title.copy(fontSize = 24.sp)) },
        text = { Text("This morning isn't over. ${words.times(rest)}", style = Type.body) },
        confirmButton = { TextButton(onClose) { Text(if (rest.count == 1) "Keep it on" else "Keep them on", style = Type.button) } },
        dismissButton = { TextButton({ onYes(); onClose() }) { Text("Yes, I'm up", style = Type.button) } },
    )
}
