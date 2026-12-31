package app.alarmswitch.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.alarmswitch.Alarms
import app.alarmswitch.R
import app.alarmswitch.Sky
import app.alarmswitch.core.AlarmSet
import app.alarmswitch.core.Book
import app.alarmswitch.core.DayLook
import app.alarmswitch.core.DayState
import app.alarmswitch.core.Palette
import app.alarmswitch.core.Why
import app.alarmswitch.core.Wording
import app.alarmswitch.core.asksFirst
import app.alarmswitch.core.face
import app.alarmswitch.core.isOn
import app.alarmswitch.core.keepOff
import app.alarmswitch.core.lastMorning
import app.alarmswitch.core.pauseUntil
import app.alarmswitch.core.setEnabled
import app.alarmswitch.core.toggleDay
import app.alarmswitch.core.week
import app.alarmswitch.sky
import app.alarmswitch.update.Updates
import app.alarmswitch.widget.Widgets
import app.alarmswitch.window
import app.alarmswitch.wording
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset

/** What most mornings can do without: single days, the sets, and the ways to everything else. */
@Composable
internal fun MoreScreen(
    alarms: Alarms,
    book: Book,
    onEdit: (Int?) -> Unit,
    onRecord: () -> Unit,
    onWidgets: () -> Unit,
    onSettings: () -> Unit,
    onClose: () -> Unit,
) {
    val now = rememberNow()
    val zone = ZoneId.systemDefault()
    val today = now.atZone(zone).toLocalDate()
    val words = LocalContext.current.wording()
    val face = remember(book, now) { book.face(now, zone, words) }
    val week = remember(book, now) { book.week(now, zone) }
    val record by alarms.diary.events.collectAsStateWithLifecycle()
    val morning = remember(record, today) { record.lastMorning(words, zone) }
    val silence = rememberCaution(alarms, book, now, words)
    val switchOff = rememberSwitchOff(alarms, book, now, words)
    val opened = rememberSaveable { mutableStateOf("") }
    var choosingDate by rememberSaveable { mutableStateOf(false) }

    Column(Modifier.fillMaxSize().background(shades.night).statusBarsPadding()) {
        PageTitle("More", onClose)
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp)) {
            NextHint(alarms, onWidgets)
            Week(week, today, words) { day ->
                val toggle: Alarms.() -> Unit = { change { at, z -> toggleDay(day.date, at, z) } }
                if (book.asksFirst(day.date, now, zone)) switchOff(toggle) else alarms.later(toggle)
            }
            Row(Modifier.padding(top = 20.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Your alarms", Modifier.weight(1f), color = shades.moon, style = Type.heading)
                RoundButton(R.drawable.ic_add, "Add more alarms", { onEdit(null) })
            }
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                book.sets.forEach { set ->
                    SetCard(
                        set, set.isOn(now, zone), words, now,
                        onSwitch = { on ->
                            val switch: Alarms.() -> Unit = { change { at, z -> setEnabled(set.id, on, at, z) } }
                            if (on) alarms.later(switch) else silence(switch)
                        },
                        onClick = { onEdit(set.id) },
                    )
                }
            }
            Stack(Modifier.padding(top = 28.dp)) {
                Fold("Switch off for longer", if (face.why == Why.PAUSED) face.back else "", opened) {
                    FlowRow(Modifier.padding(horizontal = 20.dp), Arrangement.spacedBy(8.dp), Arrangement.spacedBy(8.dp)) {
                        PillButton("Until a date", { choosingDate = true })
                        PillButton("Until I switch on", { silence { change { at, _ -> keepOff(at) } } })
                    }
                }
                if (morning != null) Way("What happened", "${words.day(morning.date, today)}: ${morning.text}", onRecord)
                Way("Widgets", onClick = onWidgets)
                Way("Settings", onClick = onSettings)
            }
            Spacer(Modifier.height(24.dp).navigationBarsPadding())
        }
    }
    if (choosingDate) {
        ChooseReturn(
            today,
            onPick = { date -> alarms.later { change { at, _ -> pauseUntil(date, at) } } },
            onClose = { choosingDate = false },
        )
    }
}

/** What is still to be done on a new phone, or new in this version, one thing after the other. */
internal enum class Hint(val key: String) { OLD_ALARMS("old alarms"), PLACE("place"), UPDATES("updates"), WIDGETS("widgets of 1.4") }

/** The first one that is neither done nor waved away. */
@Composable
internal fun rememberHint(alarms: Alarms, settled: Set<String> = alarms.memory.settled): Hint? {
    val placed = rememberOnReturn { Widgets.placed(this) > 0 }
    val updates = Updates.of(LocalContext.current)
    val mayUpdate = rememberOnReturn { updates.allowed }
    return Hint.entries.firstOrNull { hint ->
        hint.key !in settled && when (hint) {
            Hint.OLD_ALARMS -> true
            Hint.PLACE -> !placed
            Hint.UPDATES -> !mayUpdate
            Hint.WIDGETS -> placed
        }
    }
}

@Composable
private fun NextHint(alarms: Alarms, onWidgets: () -> Unit) {
    val context = LocalContext.current
    var settled by remember { mutableStateOf(alarms.memory.settled) }
    val hint = rememberHint(alarms, settled) ?: return
    val settle = {
        settled = settled + hint.key
        alarms.memory.settled = settled
    }
    Box(Modifier.padding(bottom = 24.dp)) {
        when (hint) {
            Hint.OLD_ALARMS -> Prompt(
                R.drawable.ic_alarm_off, "Switch off your old alarms",
                "Android doesn't let one app switch off another's. Do it once in your Clock app, or both will ring.",
                "Open Clock", second = "Done", onSecond = settle,
            ) { context.openClockApp() }
            Hint.PLACE -> Prompt(
                R.drawable.ic_widgets, "Put the switch on your home screen",
                "Then one tap turns everything on or off, without opening the app.",
                "Choose a widget", second = "Not now", onSecond = settle, onAction = onWidgets,
            )
            Hint.UPDATES -> Prompt(
                R.drawable.ic_update, "Let the app update itself",
                "New versions then install on their own, never close to an alarm. Android wants your OK for this once.",
                "Allow", second = "Not now", onSecond = settle,
            ) { context.open(Updates.of(context).askToBeAllowed()) }
            Hint.WIDGETS -> Prompt(
                R.drawable.ic_widgets, "Six new widgets",
                "Among them a sunrise, a clock, and a dial with a mark for every alarm. The colors are new too: pick yours in Settings.",
                "See them", second = "Not now", onSecond = settle,
            ) {
                settle()
                onWidgets()
            }
        }
    }
}

/** Seven windows, one per day. A lit one means someone is getting up. */
@Composable
private fun Week(days: List<DayLook>, today: LocalDate, words: Wording, onTap: (DayLook) -> Unit) {
    SectionTitle("Next 7 days", above = 4.dp)
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        days.forEach { day -> DayWindow(day, day.date == today, words, Modifier.weight(1f)) { onTap(day) } }
    }
    Text("Tap a day to switch it off or on.", Modifier.padding(top = 10.dp), color = shades.moonSoft, style = Type.small)
}

@Composable
private fun DayWindow(day: DayLook, isToday: Boolean, words: Wording, modifier: Modifier, onTap: () -> Unit) {
    val rings = day.state == DayState.RINGS
    val palette = shades.palette
    val light by rememberLight(rings)
    val frame by animateColorAsState(if (rings) Color.Transparent else shades.edge.copy(alpha = 0.13f), label = "frame")
    val shape = RoundedCornerShape(18.dp)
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
            .clip(shape)
            .toggleable(rings, enabled = day.state != DayState.DONE && first != null, role = Role.Switch) { onTap() }
            .semantics { contentDescription = spoken },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        val label = if (isToday) "Today" else words.shortDay(day.date)
        OneLine(label, if (rings) shades.moon else shades.moonSoft, Type.small, Modifier.padding(bottom = 6.dp).clearAndSetSemantics {})
        Box(
            Modifier.fillMaxWidth().height(64.dp).clip(shape).background(if (day.state == DayState.OFF) shades.card else Color.Transparent)
                .drawBehind { paper { window(size.width, size.height, words = 0.55f * size.height, palette, light) } }
                .border(1.dp, frame, shape).padding(start = 3.dp, end = 3.dp, bottom = 10.dp).clearAndSetSemantics {},
            Alignment.Center,
        ) {
            when (day.state) {
                DayState.RINGS -> OneLine(first!!, Color.White, Type.strong.copy(fontSize = 14.5.sp))
                DayState.OFF -> OneLine(first!!, shades.moonSoft, Type.small.copy(textDecoration = TextDecoration.LineThrough))
                DayState.NONE -> if (first != null) Icon(painterResource(R.drawable.ic_add), null, Modifier.size(16.dp), tint = shades.moonSoft)
                DayState.DONE -> Icon(painterResource(R.drawable.ic_check), null, Modifier.size(18.dp), tint = shades.moonSoft)
            }
        }
    }
}

/** Like the widget with the switch, for only one of the sets. */
@Composable
private fun SetCard(set: AlarmSet, on: Boolean, words: Wording, now: Instant, onSwitch: (Boolean) -> Unit, onClick: () -> Unit) {
    val ringing = set.slots().filter { it.rings }
    val times = if (ringing.isEmpty()) "No times left" else words.range(ringing.first().minute, ringing.last().minute)
    val palette = shades.palette
    val light by rememberLight(on)
    val strength = if (on) 1f else 0.72f
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(28.dp)).strip(palette) { light }.border(1.dp, shades.edge, RoundedCornerShape(28.dp))
            .clickable(onClickLabel = "Change", onClick = onClick).padding(start = 20.dp, top = 18.dp, end = 20.dp, bottom = 18.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            val soft = Color.White.copy(alpha = 0.78f * strength)
            if (set.name.isNotBlank()) Text(set.name, color = soft, style = Type.small)
            Text(times, color = Color.White.copy(alpha = strength), style = Type.heading)
            val gap = if (ringing.size > 1) ", ${words.gap(set.every)}" else ""
            Text("${words.days(set, now)}$gap", color = soft, style = Type.small)
        }
        LampSwitch(on, onSwitch, set.name.ifBlank { times })
    }
}

/** The sky of that widget, with the sun where the knob of the switch is. */
private fun Modifier.strip(palette: Palette, light: () -> Float) = drawWithCache {
    val (w, h) = size.width to size.height
    val sky = Sky(w, h, density, x = w - 43 * density, rim = 0.82f * h, planet = 760 * density, reach = 150 * density)
    onDrawBehind { paper { sky(sky, palette, light()) } }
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
