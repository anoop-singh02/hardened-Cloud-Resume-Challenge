package app.alarmswitch.ui

import androidx.activity.compose.LocalActivity
import androidx.annotation.DrawableRes
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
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
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.alarmswitch.Alarms
import app.alarmswitch.R
import app.alarmswitch.core.AlarmSet
import app.alarmswitch.core.Book
import app.alarmswitch.core.DayLook
import app.alarmswitch.core.DayState
import app.alarmswitch.core.Face
import app.alarmswitch.core.Step
import app.alarmswitch.core.Stretch
import app.alarmswitch.core.Where
import app.alarmswitch.core.Why
import app.alarmswitch.core.Wording
import app.alarmswitch.core.face
import app.alarmswitch.core.isOn
import app.alarmswitch.core.isUnderWay
import app.alarmswitch.core.keepOff
import app.alarmswitch.core.lastMorning
import app.alarmswitch.core.pauseUntil
import app.alarmswitch.core.setEnabled
import app.alarmswitch.core.toggleDay
import app.alarmswitch.core.underWay
import app.alarmswitch.core.week
import app.alarmswitch.update.Progress
import app.alarmswitch.update.Updates
import app.alarmswitch.widget.Widgets
import app.alarmswitch.wording
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import kotlin.math.min

@Composable
internal fun HomeScreen(
    alarms: Alarms,
    book: Book,
    onEdit: (Int?) -> Unit,
    onSettings: () -> Unit,
    onRecord: () -> Unit,
    onWidgets: () -> Unit,
) {
    val now = rememberNow()
    val zone = ZoneId.systemDefault()
    val today = now.atZone(zone).toLocalDate()
    val words = LocalContext.current.wording()
    val face = remember(book, now) { book.face(now, zone, words) }
    val week = remember(book, now) { book.week(now, zone) }
    val record by alarms.diary.events.collectAsStateWithLifecycle()
    val morning = remember(record, today) { record.lastMorning(words, zone) }
    var choosingDate by remember { mutableStateOf(false) }
    var asking by remember { mutableStateOf<(Alarms.() -> Unit)?>(null) }
    // While a morning is under way, people are half asleep. What would silence the rest of it asks first.
    val silence = { work: Alarms.() -> Unit -> if (face.begun) asking = work else alarms.later(work) }

    val scroll = rememberScrollState()
    var panelHeight by remember { mutableIntStateOf(Int.MAX_VALUE) }
    val pastPanel by remember { derivedStateOf { scroll.value > panelHeight - 120 } }
    DarkStatusIcons(face.on && !pastPanel)

    Box(Modifier.fillMaxSize().background(shades.night)) {
        Column(Modifier.fillMaxSize().verticalScroll(scroll)) {
            SwitchPanel(
                face = face,
                onSwitch = { on ->
                    if (on) alarms.later { switch(true) } else silence { if (underWay() != null) finish(Where.APP) else switch(false) }
                },
                onKeepOff = { alarms.later { change { at, _ -> keepOff(at) } } },
                onChooseDate = { choosingDate = true },
                onSettings = onSettings,
                scrolled = { scroll.value },
                modifier = Modifier.onSizeChanged { panelHeight = it.height },
            )
            Column(Modifier.padding(horizontal = 20.dp)) {
                if (morning != null && morning.bad && morning.date >= today.minusDays(1)) {
                    Column(Modifier.padding(top = 20.dp)) {
                        val text = "${words.day(morning.date, today)}: ${morning.text}"
                        Prompt(R.drawable.ic_warning, "Not every alarm rang", text, "See what happened", strong = true, onAction = onRecord)
                    }
                }
                Setup(alarms, onWidgets)
                Week(week, today, words) { day ->
                    val toggle: Alarms.() -> Unit = { change { at, z -> toggleDay(day.date, at, z) } }
                    if (book.isUnderWay(day.date, now, zone)) asking = toggle else alarms.later(toggle)
                }
                PillButton(
                    "Switch off until a date", { choosingDate = true }, Modifier.fillMaxWidth().padding(top = 12.dp),
                    icon = R.drawable.ic_calendar,
                )
                SectionTitle("Your alarms")
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    book.sets.forEach { set ->
                        SetCard(
                            set, set.isOn(now, zone), words, now,
                            onSwitch = { on ->
                                val turn: Alarms.() -> Unit = { change { at, z -> setEnabled(set.id, on, at, z) } }
                                if (on) alarms.later(turn) else silence(turn)
                            },
                            onClick = { onEdit(set.id) },
                        )
                    }
                    PillButton("Add more alarms", { onEdit(null) }, Modifier.fillMaxWidth(), icon = R.drawable.ic_add)
                }
                if (morning != null) LastMorning(words.day(morning.date, today), morning.text, onRecord)
                Spacer(Modifier.height(24.dp).navigationBarsPadding())
            }
        }
        if (pastPanel) {
            Box(Modifier.fillMaxWidth().windowInsetsTopHeight(WindowInsets.statusBars).background(shades.night.copy(alpha = 0.92f)))
        }
    }
    asking?.let { work ->
        val rest = remember(book, now) { book.underWay(now, zone) }
        if (rest == null) asking = null else AreYouUp(rest, words, onYes = { alarms.later(work) }, onClose = { asking = null })
    }
    if (choosingDate) {
        ChooseReturn(
            today,
            onPick = { date -> alarms.later { change { at, _ -> pauseUntil(date, at) } } },
            onClose = { choosingDate = false },
        )
    }
}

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

/** The widget, grown to half a screen: same words, same staircase, same switch. */
@Composable
private fun SwitchPanel(
    face: Face,
    onSwitch: (Boolean) -> Unit,
    onKeepOff: () -> Unit,
    onChooseDate: () -> Unit,
    onSettings: () -> Unit,
    scrolled: () -> Int,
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
        Column(Modifier.fillMaxWidth().fadesUnderStatusBar(scrolled).statusBarsPadding().padding(start = 24.dp, top = 8.dp, end = 12.dp, bottom = 24.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(if (face.digits.isEmpty()) "" else face.day, Modifier.weight(1f), color = soft, style = Type.heading)
                RoundButton(R.drawable.ic_settings, "Settings", onSettings, tint = soft)
            }
            Column(Modifier.padding(end = 12.dp)) {
                if (face.digits.isEmpty()) {
                    Text(face.day, color = strong, style = Type.title.copy(fontSize = 40.sp, lineHeight = 46.sp))
                } else {
                    Row {
                        BasicText(
                            face.digits, Modifier.weight(1f, fill = false).alignByBaseline(), Type.clock.copy(color = time), maxLines = 1,
                            autoSize = TextAutoSize.StepBased(minFontSize = 40.sp, maxFontSize = 112.sp, stepSize = 2.sp),
                        )
                        Text(face.half, Modifier.padding(start = 8.dp).alignByBaseline(), color = time, style = Type.title)
                    }
                    Text(
                        if (face.until.isEmpty()) face.count else "${face.until}, ${face.count}",
                        color = if (face.on) strong else time, style = Type.heading,
                    )
                }
                Text(
                    when {
                        face.on -> "${if (face.begun) "Next" else "First"} one in ${face.wait}"
                        face.why == Why.SKIPPED -> "Off. ${face.back}"
                        else -> face.back
                    },
                    Modifier.padding(top = 4.dp), color = if (face.on) soft else strong, style = Type.strong,
                )
                Spacer(Modifier.height(72.dp))
                Row(verticalAlignment = Alignment.Bottom) {
                    Row(Modifier.weight(1f), Arrangement.spacedBy(8.dp)) {
                        if (face.why == Why.SKIPPED) PillButton("Keep off", onKeepOff, colour = shades.offTrack)
                        if (face.why == Why.PAUSED) PillButton("Set a date", onChooseDate, colour = shades.offTrack)
                    }
                    LampSwitch(face.on, onSwitch, face.spoken, height = 68.dp, bright = true)
                }
            }
        }
    }
}

/** What still has to be done on this phone. Gone once it is done. */
@Composable
private fun Setup(alarms: Alarms, onWidgets: () -> Unit) {
    val context = LocalContext.current
    val problems = rememberOnReturn { problems() }
    val placed = rememberOnReturn { Widgets.arePlaced(this) }
    val updates = Updates.of(context)
    val mayUpdate = rememberOnReturn { updates.allowed }
    val update by updates.progress.collectAsStateWithLifecycle()
    val askToNotify = rememberNotificationRequest()
    var settled by remember { mutableStateOf(alarms.memory.settled) }
    val settle = { what: String ->
        settled = settled + what
        alarms.memory.settled = settled
    }

    Column(Modifier.padding(top = 20.dp), Arrangement.spacedBy(10.dp)) {
        problems.forEach { problem ->
            Prompt(R.drawable.ic_warning, problem.title, problem.why, problem.fix, strong = true) {
                if (problem == Problem.NOTIFICATIONS) askToNotify() else context.fix(problem)
            }
        }
        (update as? Progress.Ready)?.let { ready ->
            Prompt(R.drawable.ic_update, "Version ${ready.release.name} is ready", ready.release.notes, "Install now", strong = true) {
                updates.installNow(ready.release)
            }
        }
        if (OLD_ALARMS !in settled) {
            Prompt(
                R.drawable.ic_alarm_off, "Switch off your old alarms",
                "Android doesn't let one app switch off another's. Do it once in your Clock app, or both will ring.",
                "Open Clock", second = "Done", onSecond = { settle(OLD_ALARMS) },
            ) { context.openClockApp() }
        }
        if (!placed) {
            Prompt(
                R.drawable.ic_widgets, "Put the switch on your home screen",
                "Then one tap turns everything on or off, without opening the app.", "Choose a widget",
            ) { onWidgets() }
        } else if (WIDGETS !in settled) {
            Prompt(
                R.drawable.ic_widgets, if (remember { Widgets.canMove(context) }) "New widgets that move" else "New widgets",
                "A sun with a ray for every alarm, and the next seven days to tap on and off.",
                "See them", second = "Not now", onSecond = { settle(WIDGETS) },
            ) {
                settle(WIDGETS)
                onWidgets()
            }
        }
        if (!mayUpdate && UPDATES !in settled) {
            Prompt(
                R.drawable.ic_update, "Let the app update itself",
                "New versions then install on their own, never close to an alarm. Android wants your OK for this once.",
                "Allow", second = "Not now", onSecond = { settle(UPDATES) },
            ) { context.open(updates.askToBeAllowed()) }
        }
    }
}

private const val OLD_ALARMS = "old alarms"
private const val UPDATES = "updates"
private const val WIDGETS = "widgets"

@Composable
private fun Prompt(
    @DrawableRes icon: Int,
    title: String,
    text: String,
    action: String,
    strong: Boolean = false,
    second: String? = null,
    onSecond: () -> Unit = {},
    onAction: () -> Unit,
) {
    Card {
        Row(Modifier.padding(20.dp), Arrangement.spacedBy(16.dp)) {
            Icon(painterResource(icon), null, Modifier.size(24.dp), tint = shades.lit)
            Column {
                Text(title, color = shades.moon, style = Type.strong)
                Text(text, Modifier.padding(top = 2.dp), color = shades.moonSoft, style = Type.small)
                FlowRow(Modifier.padding(top = 14.dp), Arrangement.spacedBy(8.dp), Arrangement.spacedBy(8.dp)) {
                    PillButton(action, onAction, strong = strong)
                    if (second != null) PillButton(second, onSecond, colour = Color.Transparent)
                }
            }
        }
    }
}

/** Seven windows, one per day. A lit one means someone is getting up. */
@Composable
private fun Week(days: List<DayLook>, today: LocalDate, words: Wording, onTap: (DayLook) -> Unit) {
    SectionTitle("Next 7 days")
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        days.forEach { day -> DayWindow(day, day.date == today, words, Modifier.weight(1f)) { onTap(day) } }
    }
    Text("Tap a day to switch it off or on.", Modifier.padding(top = 10.dp), color = shades.moonSoft, style = Type.small)
}

@Composable
private fun DayWindow(day: DayLook, isToday: Boolean, words: Wording, modifier: Modifier, onTap: () -> Unit) {
    val rings = day.state == DayState.RINGS
    val fill by animateColorAsState(if (rings) shades.lit else shades.card.copy(alpha = if (day.state == DayState.OFF) 1f else 0f), label = "fill")
    val frame = if (day.state == DayState.OFF || rings) Color.Transparent else shades.control
    val first = day.first?.let { words.digits(it.at) }
    val spoken = buildString {
        append(if (isToday) "Today" else words.day(day.date, day.date.minusDays(3)))
        append(
            when (day.state) {
                DayState.RINGS, DayState.OFF -> ", ${words.alarms(day.count)} from ${words.clock(day.first!!.at)}"
                DayState.NONE -> ", no alarms"
                DayState.DONE -> ", all alarms have gone off"
            },
        )
    }
    Column(
        modifier
            .clip(RoundedCornerShape(18.dp))
            .toggleable(rings, enabled = day.state != DayState.DONE && first != null, role = Role.Switch) { onTap() }
            .semantics { contentDescription = spoken },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        val label = if (isToday) "Today" else words.shortDay(day.date)
        OneLine(label, if (rings) shades.moon else shades.moonSoft, Type.small, Modifier.padding(bottom = 6.dp).clearAndSetSemantics {})
        Box(
            Modifier.fillMaxWidth().height(64.dp).clip(RoundedCornerShape(18.dp)).background(fill)
                .border(1.5.dp, frame, RoundedCornerShape(18.dp)).padding(horizontal = 3.dp).clearAndSetSemantics {},
            Alignment.Center,
        ) {
            when (day.state) {
                DayState.RINGS -> OneLine(first!!, shades.ink, Type.strong.copy(fontSize = 14.sp))
                DayState.OFF -> OneLine(first!!, shades.moonSoft, Type.small.copy(textDecoration = TextDecoration.LineThrough))
                DayState.NONE -> if (first != null) Icon(painterResource(R.drawable.ic_add), null, Modifier.size(16.dp), tint = shades.offDim)
                DayState.DONE -> Icon(painterResource(R.drawable.ic_check), null, Modifier.size(18.dp), tint = shades.offDim)
            }
        }
    }
}

@Composable
private fun SetCard(set: AlarmSet, on: Boolean, words: Wording, now: Instant, onSwitch: (Boolean) -> Unit, onClick: () -> Unit) {
    val ringing = set.slots().filter { it.rings }
    val steps = ringing.map { Step(it.loudness, if (on) Step.State.RINGS else Step.State.OFF) }
    val times = if (ringing.isEmpty()) "No times left" else words.range(ringing.first().minute, ringing.last().minute)
    Card {
        Staircase(steps, shades.control.copy(alpha = 0.55f), Modifier.matchParentSize(), reach = 0.6f)
        Row(
            Modifier.clickable(onClickLabel = "Change", onClick = onClick).padding(start = 20.dp, top = 18.dp, end = 16.dp, bottom = 18.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f).padding(end = 12.dp)) {
                if (set.name.isNotBlank()) Text(set.name, color = shades.moonSoft, style = Type.small)
                Text(times, color = if (on) shades.moon else shades.moonSoft, style = Type.heading)
                val gap = if (ringing.size > 1) ", ${words.gap(set.every)}" else ""
                Text("${words.days(set, now)}$gap", color = shades.moonSoft, style = Type.small)
            }
            LampSwitch(on, onSwitch, set.name.ifBlank { times })
        }
    }
}

/** What became of the last alarms, in a sentence or two. */
@Composable
private fun LastMorning(day: String, text: String, onClick: () -> Unit) {
    SectionTitle("What happened")
    Card {
        Row(
            Modifier.clickable(onClickLabel = "Show everything", onClick = onClick).padding(start = 20.dp, top = 16.dp, end = 12.dp, bottom = 16.dp),
            Arrangement.spacedBy(8.dp), Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(day, color = shades.moonSoft, style = Type.small)
                Text(text, color = shades.moon, style = Type.body)
            }
            Icon(painterResource(R.drawable.ic_chevron), null, Modifier.size(24.dp), tint = shades.moonSoft)
        }
    }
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

/** Everything stays off up to the day picked here, and that day's alarms ring again. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ChooseReturn(today: LocalDate, onPick: (LocalDate) -> Unit, onClose: () -> Unit) {
    fun date(millis: Long) = Instant.ofEpochMilli(millis).atZone(ZoneOffset.UTC).toLocalDate()
    val state = rememberDatePickerState(
        yearRange = today.year..today.year + 1,
        selectableDates = object : SelectableDates {
            override fun isSelectableDate(utcTimeMillis: Long) = date(utcTimeMillis) > today
        },
    )
    DatePickerDialog(
        onDismissRequest = onClose,
        confirmButton = {
            TextButton({ state.selectedDateMillis?.let { onPick(date(it)) }; onClose() }, enabled = state.selectedDateMillis != null) {
                Text("Switch off until then", style = Type.button)
            }
        },
        dismissButton = { TextButton(onClose) { Text("Cancel", style = Type.button) } },
    ) {
        DatePicker(
            state,
            // On a phone that lies on its side, a month is higher than the screen.
            Modifier.verticalScroll(rememberScrollState()),
            title = {
                Text(
                    "First day your alarms should ring again", Modifier.padding(start = 24.dp, top = 20.dp, end = 24.dp),
                    style = Type.strong,
                )
            },
            showModeToggle = false,
        )
    }
}
