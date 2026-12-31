package app.alarmswitch.ui

import androidx.activity.compose.BackHandler
import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.Crossfade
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toAndroidRectF
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.toSize
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.alarmswitch.Alarms
import app.alarmswitch.R
import app.alarmswitch.Sky
import app.alarmswitch.core.AlarmSet
import app.alarmswitch.core.Book
import app.alarmswitch.core.Face
import app.alarmswitch.core.Palette
import app.alarmswitch.core.Where
import app.alarmswitch.core.Why
import app.alarmswitch.core.Wording
import app.alarmswitch.core.asks
import app.alarmswitch.core.asksAt
import app.alarmswitch.core.face
import app.alarmswitch.core.guarded
import app.alarmswitch.core.lastMorning
import app.alarmswitch.core.look
import app.alarmswitch.core.momentNear
import app.alarmswitch.core.startAt
import app.alarmswitch.core.starts
import app.alarmswitch.core.underWay
import app.alarmswitch.core.wouldAsk
import app.alarmswitch.ring.RingService
import app.alarmswitch.sky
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
    val switchOff = rememberSwitchOff(alarms, book, now, words)
    val left = look.left
    var asked by rememberSaveable { mutableStateOf(false) }
    val choosing = asked && left != null
    BackHandler(choosing) { asked = false }

    val scroll = rememberScrollState()
    val statusBar = WindowInsets.statusBars.getTop(LocalDensity.current)
    var horizon by remember { mutableFloatStateOf(0f) }
    var written by remember { mutableStateOf(Rect.Zero) }
    val light by rememberLight(face.on)

    BoxWithConstraints(Modifier.fillMaxSize().background(shades.night)) {
        // On a phone that lies on its side.
        val low = maxHeight < 480.dp
        // Below the horizon there is always as much room as for the largest thing that can be there, so it stays where it is.
        val ground = Modifier.fillMaxWidth().heightIn(min = maxHeight * 0.395f).padding(20.dp).navigationBarsPadding()
        // As high as the screen, or higher if it has to be. Then it scrolls.
        Column(
            Modifier.fillMaxSize().verticalScroll(scroll).sky(shades.palette, { horizon }, { written }, { light }).fadesUnder(statusBar) { scroll.value }
                .statusBarsPadding(),
        ) {
            NextAlarms(
                face, onTime = { asked = true }, largest = if (low) 72 else 128,
                Modifier.padding(top = this@BoxWithConstraints.maxHeight * 0.075f, bottom = 12.dp).padding(horizontal = 24.dp)
                    .onPlaced { written = Rect(it.positionInParent() + Offset(0f, statusBar.toFloat()), it.size.toSize()) },
            )
            Spacer(Modifier.weight(1f))
            AnimatedContent(
                choosing, Modifier.onPlaced { horizon = statusBar + it.positionInParent().y },
                transitionSpec = {
                    // It has its new size at once, so that it can be scrolled to where that is needed.
                    fadeIn(tween(220)) + slideInVertically(tween(280)) { it / 8 } togetherWith fadeOut(tween(120)) using
                        SizeTransform(clip = false) { _, _ -> snap() }
                },
                contentAlignment = Alignment.BottomCenter, label = "choices",
            ) { open ->
                Column(ground, horizontalAlignment = Alignment.CenterHorizontally) {
                    if (open && left != null) {
                        Spacer(Modifier.weight(1f))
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
                        val switch = @Composable { modifier: Modifier ->
                            LampSwitch(
                                face.on, { on -> if (on) alarms.later { switch(true) } else switchOff { switch(false) } },
                                face.spoken, modifier, height = 82.dp,
                            )
                        }
                        val time = @Composable { modifier: Modifier ->
                            if (left != null) PillButton("Change time", { asked = true }, modifier, height = 60.dp, colour = shades.card)
                        }
                        val more = @Composable { modifier: Modifier ->
                            PillButton("More", onMore, modifier, height = 60.dp, colour = shades.card, dot = rememberHint(alarms) != null)
                        }
                        val urgent = @Composable { Urgent(alarms, now.atZone(zone).toLocalDate(), words, onRecord) }
                        if (low) {
                            Row(Modifier.padding(vertical = 12.dp), Arrangement.spacedBy(24.dp), Alignment.CenterVertically) {
                                Box(Modifier.weight(1f)) { time(Modifier.fillMaxWidth()) }
                                switch(Modifier)
                                Box(Modifier.weight(1f)) { more(Modifier.fillMaxWidth()) }
                            }
                            urgent()
                        } else {
                            switch(Modifier.padding(top = 44.dp, bottom = 28.dp))
                            urgent()
                            Spacer(Modifier.weight(1f))
                            SideBySide {
                                val same = Modifier.weight(1f).fillMaxRowHeight()
                                time(same)
                                more(same)
                            }
                        }
                    }
                }
            }
        }
    }
}

/** The same sky as on the widgets. The [light] comes up behind the [horizon], which is right above the switch. */
private fun Modifier.sky(palette: Palette, horizon: () -> Float, words: () -> Rect, light: () -> Float) = drawWithCache {
    val (w, h) = size.width to size.height
    val sky = Sky(
        w, h, density, x = w / 2, rim = horizon(), planet = (if (w > h) 3f else 1.5f) * w, reach = 330 * density, sun = 40 * density,
        stars = 70, clear = listOf(words().inflate(14 * density).toAndroidRectF()),
    )
    onDrawBehind { paper { sky(sky, palette, light()) } }
}

/** Buttons that share a row as long as their words fit. */
@Composable
private fun SideBySide(buttons: @Composable FlowRowScope.() -> Unit) =
    FlowRow(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp), Arrangement.spacedBy(10.dp), content = buttons)

/** Lets go of whatever scrolls up to the status [bar], so the big time does not get mixed up with the small one there. */
private fun Modifier.fadesUnder(bar: Int, scrolled: () -> Int) =
    graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }.drawWithContent {
        drawContent()
        val by = scrolled().toFloat()
        // Nothing fades as long as nothing has moved.
        val soft = min(by, 20.dp.toPx())
        if (by > 0) drawRect(Brush.verticalGradient(listOf(Color.Transparent, Color.Black), by + bar, by + bar + soft), blendMode = BlendMode.DstIn)
    }

/** When they ring, or would. A tap on the time leads to other ones. */
@Composable
private fun NextAlarms(face: Face, onTime: () -> Unit, largest: Int, modifier: Modifier = Modifier) {
    fun <T> change() = tween<T>(600)
    // A time at which nothing rings is not the first thing to see.
    val time by animateColorAsState(if (face.on) Color.White else shades.moonSoft, change(), label = "time")
    val soft by animateColorAsState(if (face.on) Color.White.copy(alpha = 0.82f) else shades.moonSoft, change(), label = "soft")
    val heading = Type.strong.copy(fontSize = 20.sp, lineHeight = 26.sp)

    Column(modifier) {
        if (face.digits.isEmpty()) {
            Text(face.day, color = shades.moon, style = Type.title.copy(fontSize = 40.sp, lineHeight = 46.sp))
        } else {
            Text(face.day, color = soft, style = heading)
            Row(Modifier.clip(RoundedCornerShape(24.dp)).clickable(onClickLabel = "Change time", role = Role.Button, onClick = onTime)) {
                BasicText(
                    face.digits, Modifier.weight(1f, fill = false).alignByBaseline(), Type.clock.copy(color = time), maxLines = 1,
                    autoSize = TextAutoSize.StepBased(minFontSize = 40.sp, maxFontSize = largest.sp, stepSize = 2.sp),
                )
                Text(face.half, Modifier.padding(start = 6.dp).alignByBaseline(), color = time, style = Type.title.copy(fontWeight = FontWeight(560)))
            }
            if (face.until.isNotEmpty()) Text(face.until, color = time, style = heading)
        }
        val note = when {
            face.why == Why.SKIPPED -> "Off. ${face.back}"
            !face.on -> face.back
            face.asks -> "At ${face.digits} it asks if you're really up."
            face.usual.isNotEmpty() -> "Only ${face.dayInSentence}. Usually ${face.usual}"
            else -> ""
        }
        Crossfade(note, Modifier.padding(top = 6.dp), change(), label = "note") { if (it.isNotEmpty()) Text(it, color = shades.moon, style = Type.strong) }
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

    Box(Modifier.padding(bottom = 20.dp)) {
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
 * Switches something off, but asks first if a morning would fall silent that has begun, or is about to. People are
 * asleep then, or half asleep.
 */
@Composable
internal fun rememberCaution(alarms: Alarms, book: Book, now: Instant, words: Wording): (Alarms.() -> Unit) -> Unit {
    val zone = ZoneId.systemDefault()
    val rest = remember(book, now) { book.guarded(now, zone) }
    val begun = remember(book, now) { book.underWay(now, zone) != null }
    // Once the first alarm has gone off, a question from before that is out of date.
    var asking by remember(begun) { mutableStateOf<(Alarms.() -> Unit)?>(null) }
    asking?.let { work ->
        if (rest == null) asking = null else Caution(
            "Switch off ${if (begun) words.others(rest) else words.all(rest)}?",
            (if (begun) "This morning isn't over. " else "") + words.times(rest),
            no = if (rest.count == 1) "Keep it on" else "Keep them on", yes = if (begun) "Yes, I'm up" else "Switch off",
            onYes = { alarms.later(work) }, onClose = { asking = null },
        )
    }
    return { work -> if (rest != null) asking = work else alarms.later(work) }
}

/**
 * The same for what the big switch does. In a morning that has begun, the first yes only makes it quiet for a while.
 * Whoever says so again before an alarm has asked, or while it does, has touched the switch twice and is awake.
 */
@Composable
internal fun rememberSwitchOff(alarms: Alarms, book: Book, now: Instant, words: Wording): (Alarms.() -> Unit) -> Unit {
    val zone = ZoneId.systemDefault()
    val caution = rememberCaution(alarms, book, now, words)
    val ringing by RingService.ringing.collectAsStateWithLifecycle()
    val saidSo = book.asksAt(now) != null || ringing?.let(book::asks) == true
    // With only one left, there is nothing that could be quiet before it.
    val rest = remember(book, now) { book.underWay(now, zone)?.takeIf { it.count > 1 } }
    var asking by remember { mutableStateOf(false) }
    if (asking) {
        if (rest == null) asking = false else book.wouldAsk(now, zone)!!.let { until ->
            Caution(
                "Are you up?", "It stays quiet until ${words.clock(until)}. ${words.afterUp(last = until == rest.last.at)}",
                no = "Not yet", yes = "Yes, I'm up", onYes = { alarms.later { up(Where.APP) } }, onClose = { asking = false },
            )
        }
    }
    return { work ->
        when {
            rest != null && !saidSo -> asking = true
            book.guarded(now, zone) != null -> caution { end(Where.APP) }
            else -> alarms.later(work)
        }
    }
}

/** The answer that changes nothing is the one that is easier to reach. */
@Composable
private fun Caution(title: String, text: String, no: String, yes: String, onYes: () -> Unit, onClose: () -> Unit) {
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(title, style = Type.title.copy(fontSize = 24.sp)) },
        text = { Text(text, style = Type.body) },
        confirmButton = { TextButton(onClose) { Text(no, style = Type.button) } },
        dismissButton = { TextButton({ onYes(); onClose() }) { Text(yes, style = Type.button) } },
    )
}
