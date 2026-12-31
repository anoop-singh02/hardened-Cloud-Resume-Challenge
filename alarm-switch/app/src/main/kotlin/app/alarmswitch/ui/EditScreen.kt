package app.alarmswitch.ui

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.media.RingtoneManager
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.SliderState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.alarmswitch.Ink
import app.alarmswitch.Picture
import app.alarmswitch.R
import app.alarmswitch.Time
import app.alarmswitch.core.AlarmSet
import app.alarmswitch.core.Book
import app.alarmswitch.core.BookJson
import app.alarmswitch.core.Loudness
import app.alarmswitch.core.Palette
import app.alarmswitch.core.Slot
import app.alarmswitch.core.Sounds
import app.alarmswitch.core.Wording
import app.alarmswitch.core.armed
import app.alarmswitch.core.faded
import app.alarmswitch.ring.PhoneSounds
import app.alarmswitch.ring.Ringer
import app.alarmswitch.wording
import java.time.DayOfWeek
import java.time.ZoneId
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.min
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** What a new set starts from: every five minutes from six to eight, Monday to Friday. */
private val FIRST_IDEA = AlarmSet(id = 0, start = 6 * 60, end = 8 * 60, every = 5, days = Wording.WEEKDAYS)

private val Kept = Saver<AlarmSet, String>(
    save = { BookJson.write(Book(sets = listOf(it))) },
    restore = { BookJson.read(it)?.sets?.singleOrNull() },
)

/** One set of alarms. Without [onClose] this is the first screen of a new app, and there is no way back. */
@Composable
internal fun EditScreen(
    original: AlarmSet?,
    onSave: (AlarmSet) -> Unit,
    onDelete: (() -> Unit)?,
    onClose: (() -> Unit)?,
) {
    val begin = original ?: FIRST_IDEA
    var set by rememberSaveable(stateSaver = Kept) { mutableStateOf(begin) }
    var leaving by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    val words = LocalContext.current.wording()
    val slots = remember(set) { set.slots() }
    val count = slots.count { it.rings }

    val leave = onClose ?: {}
    val close = { if (set == begin) leave() else leaving = true }
    BackHandler(onClose != null, close)

    Column(Modifier.fillMaxSize().background(shades.night).statusBarsPadding().imePadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp).height(64.dp), verticalAlignment = Alignment.CenterVertically) {
            if (onClose != null) RoundButton(R.drawable.ic_close, "Close", close)
            OneLine(
                if (onClose == null) "When do you wake up?" else if (original == null) "New alarms" else "Change alarms",
                shades.moon, if (onClose == null) Type.title else Type.heading,
                Modifier.weight(1f).padding(horizontal = if (onClose == null) 12.dp else 4.dp),
            )
            if (onDelete != null) RoundButton(R.drawable.ic_delete, "Delete these alarms", { deleting = true })
        }
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp),
        ) {
            EachAlarm(slots, words) { minute ->
                set = set.copy(leftOut = if (minute in set.leftOut) set.leftOut - minute else set.leftOut + minute)
            }
            Times(set, words) { set = it }
            Days(set, words) { set = it }
            Details(set) { set = it }
            Spacer(Modifier.height(24.dp))
        }
        PillButton(
            when {
                count == 0 -> "Nothing left to ring"
                onClose == null || original == null -> "Turn on ${words.alarms(count)}"
                else -> "Save ${words.alarms(count)}"
            },
            onClick = { onSave(set.copy(enabled = true, name = set.name.trim())) },
            Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp).navigationBarsPadding(),
            strong = true, enabled = count > 0, height = 64.dp,
        )
    }

    if (leaving) {
        Question("Leave without saving?", "Your changes to these alarms will be lost.", "Leave", leave, "Keep editing") { leaving = false }
    }
    if (deleting) {
        Question("Delete these alarms?", "All ${words.alarms(count)} in this set will be gone.", "Delete", onDelete ?: {}, "Cancel") { deleting = false }
    }
}

@Composable
private fun Question(title: String, text: String, yes: String, onYes: () -> Unit, no: String, onNo: () -> Unit) {
    AlertDialog(
        onDismissRequest = onNo,
        confirmButton = { TextButton({ onNo(); onYes() }) { Text(yes, style = Type.button) } },
        dismissButton = { TextButton(onNo) { Text(no, style = Type.button) } },
        title = { Text(title, style = Type.heading) },
        text = { Text(text, style = Type.body) },
    )
}

/** A bar for each alarm, as high as it is loud. Slide across them to look at one, or to leave it out. */
@Composable
private fun EachAlarm(slots: List<Slot>, words: Wording, onLeaveOut: (Int) -> Unit) {
    var picked by rememberSaveable { mutableIntStateOf(-1) }
    val slot = slots.getOrNull(picked)
    val latest by rememberUpdatedState(slots.size)
    fun pick(x: Float, width: Int) {
        picked = (x / width * latest).toInt().coerceIn(0, latest - 1)
    }
    val headline = if (slot == null) words.range(slots.first().minute, slots.last().minute) else words.clock(slot.minute)
    val detail = when {
        slot == null && slots.size == 1 -> "One alarm"
        slot == null -> "${words.alarms(slots.count { it.rings })}. Slide across to look at one."
        slot.rings -> "Alarm ${slot.index + 1} of ${slots.size}, ${slot.loudness}% loud"
        else -> "Left out, stays silent"
    }

    Box(
        Modifier.fillMaxWidth().height(232.dp).clip(RoundedCornerShape(28.dp)).background(shades.card).border(1.dp, shades.edge, RoundedCornerShape(28.dp))
            .pointerInput(Unit) { detectTapGestures { pick(it.x, size.width) } }
            .pointerInput(Unit) {
                detectHorizontalDragGestures(onDragStart = { pick(it.x, size.width) }) { change, _ ->
                    pick(change.position.x, size.width)
                    change.consume()
                }
            }
            .semantics {
                contentDescription = "Alarms"
                stateDescription = "$headline. $detail"
                progressBarRangeInfo = ProgressBarRangeInfo(
                    picked.coerceAtLeast(0).toFloat(), 0f..(slots.size - 1).coerceAtLeast(1).toFloat(), (slots.size - 2).coerceAtLeast(0),
                )
                setProgress { picked = it.roundToInt().coerceIn(0, slots.size - 1); true }
            },
    ) {
        val palette = shades.palette
        Canvas(Modifier.matchParentSize()) { paper { bars(slots, picked, palette, size.width, size.height, density) } }
        Row(Modifier.fillMaxWidth().padding(start = 24.dp, top = 20.dp, end = 16.dp), verticalAlignment = Alignment.Top) {
            Column(Modifier.weight(1f).clearAndSetSemantics {}) {
                OneLine(headline, shades.moon, Type.title.copy(fontSize = 32.sp))
                Text(detail, Modifier.padding(top = 2.dp), color = shades.moonSoft, style = Type.small)
            }
            if (slot != null && slots.size > 1) {
                PillButton(if (slot.rings) "Leave out" else "Put back", { onLeaveOut(slot.minute) })
            }
        }
    }
}

/** In the same colours as the marks on the dial. The first one is as far to the left as the headline. */
private fun Picture.bars(slots: List<Slot>, picked: Int, palette: Palette, width: Float, height: Float, dp: Float) {
    val each = width / slots.size
    val thick = min(8 * dp, 0.6f * each)
    val floor = height - 26 * dp
    slots.forEachIndexed { i, slot ->
        val x = (i + 0.5f) * each
        // A mark for the one that is looked at, even if it is left out.
        if (i == picked) box(x - thick / 2 - 3 * dp, 0.36f * height, x + thick / 2 + 3 * dp, height - 14 * dp, Ink.Plain(shadeOf(0.10f)), round = thick / 2 + 3 * dp)
        val top = if (slot.rings) floor - 0.44f * height * slot.loudness / 100 else floor
        val colour = if (i == picked) Palette.WHITE else palette.along(i / (slots.size - 1f).coerceAtLeast(1f))
        stroke(x, floor, x, top, thick, Ink.Plain(if (slot.rings) colour else shadeOf(if (i == picked) 0.9f else 0.3f)))
    }
}

private fun shadeOf(share: Float) = Palette.WHITE.faded(share)

@Composable
private fun Times(set: AlarmSet, words: Wording, onChange: (AlarmSet) -> Unit) {
    var picking by rememberSaveable { mutableStateOf("") }
    SectionTitle("Times")
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        TimeField("First alarm", words.clock(set.start), Modifier.weight(1f)) { picking = "start" }
        TimeField("Last alarm", words.clock(set.end), Modifier.weight(1f)) { picking = "end" }
    }
    val last = set.slots().last().minute
    if (last != set.end && set.start != set.end) {
        Text(
            "With this gap the last one rings at ${words.clock(last)}.", Modifier.padding(top = 8.dp),
            color = shades.moonSoft, style = Type.small,
        )
    }
    if (set.start != set.end) {
        Label("Minutes between alarms")
        Choice(GAPS, set.every, { "$it" }, { onChange(set.copy(every = it)) }, describe = { words.gap(it) })
    }

    if (picking.isNotEmpty()) {
        val first = picking == "start"
        PickTime(
            if (first) "First alarm" else "Last alarm", if (first) set.start else set.end,
            onPick = { onChange(if (first) set.startingAt(it) else set.endingAt(it)) },
            onClose = { picking = "" },
        )
    }
}

private val GAPS = listOf(1, 2, 3, 5, 10, 15, 20, 30)

@Composable
private fun TimeField(label: String, time: String, modifier: Modifier, onClick: () -> Unit) {
    Column(
        modifier.clip(RoundedCornerShape(24.dp)).background(shades.card)
            .clickable(role = Role.Button, onClick = onClick).padding(horizontal = 18.dp, vertical = 14.dp),
    ) {
        Text(label, color = shades.moonSoft, style = Type.small)
        OneLine(time, shades.moon, Type.title)
    }
}

/** What speaks against a time is said by [wrong], and that time cannot be picked. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PickTime(title: String, minute: Int, onPick: (Int) -> Unit, wrong: (Int) -> String? = { null }, onClose: () -> Unit) {
    val use24h = android.text.format.DateFormat.is24HourFormat(LocalContext.current)
    val state = rememberTimePickerState(minute / 60, minute % 60, use24h)
    val trouble = wrong(state.hour * 60 + state.minute)
    AlertDialog(
        onDismissRequest = onClose,
        confirmButton = {
            TextButton({ onPick(state.hour * 60 + state.minute); onClose() }, enabled = trouble == null) { Text("Set", style = Type.button) }
        },
        dismissButton = { TextButton(onClose) { Text("Cancel", style = Type.button) } },
        title = { Text(trouble ?: title, style = Type.heading) },
        text = { Box(Modifier.fillMaxWidth(), Alignment.Center) { TimePicker(state) } },
    )
}

@Composable
private fun Days(set: AlarmSet, words: Wording, onChange: (AlarmSet) -> Unit) {
    SectionTitle("Days")
    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
        DayOfWeek.entries.forEach { day ->
            val on = day in set.days
            Box(
                Modifier.size(48.dp).padding(2.dp).clip(CircleShape).background(if (on) shades.lit else shades.control)
                    .toggleable(on, role = Role.Checkbox) { onChange(set.copy(days = if (it) set.days + day else set.days - day)) }
                    .semantics { contentDescription = day.getDisplayName(TextStyle.FULL, Locale.ENGLISH) },
                Alignment.Center,
            ) {
                Text(
                    day.getDisplayName(TextStyle.NARROW, Locale.ENGLISH), Modifier.clearAndSetSemantics {},
                    color = if (on) shades.ink else shades.moon, style = Type.button,
                )
            }
        }
    }
    val now = Time.now()
    val when_ = if (set.repeats) words.days(set, now) else {
        // Nothing picked means once, on the next day these times come round.
        words.days(set.copy(enabled = true, onceOn = null).armed(now, ZoneId.systemDefault()), now)
    }
    Text(when_, Modifier.padding(top = 10.dp), color = shades.moonSoft, style = Type.body)
}

/** What hardly anybody changes twice. */
@Composable
private fun Details(set: AlarmSet, onChange: (AlarmSet) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val sample = remember { Sample(context, scope) }
    DisposableEffect(Unit) { onDispose { sample.release() } }
    val opened = rememberSaveable { mutableStateOf("") }
    Stack(Modifier.padding(top = 32.dp)) {
        HowLoud(set, sample, opened, onChange)
        Sound(set, sample, opened, onChange)
        Unanswered(set, opened, onChange)
        Fold("Name", set.name.ifBlank { "None" }, opened) {
            OutlinedTextField(
                set.name, { if (it.length <= 40) onChange(set.copy(name = it)) },
                Modifier.fillMaxWidth().padding(horizontal = 20.dp).semantics { contentDescription = "Name" }, textStyle = Type.body,
                singleLine = true, placeholder = { Text("Such as Work or Gym", style = Type.body) }, shape = RoundedCornerShape(20.dp),
            )
        }
    }
}

@Composable
private fun HowLoud(set: AlarmSet, sample: Sample, opened: MutableState<String>, onChange: (AlarmSet) -> Unit) {
    val single = set.slots().size == 1
    val value = when {
        single -> "${set.lastLoudness}%"
        else -> Loudness.matching(set)?.label ?: "${set.firstLoudness}% to ${set.lastLoudness}%"
    }
    Fold("Loudness", value, opened) {
        Column(Modifier.padding(horizontal = 20.dp)) {
            if (!single) {
                Choice(
                    Loudness.entries, Loudness.matching(set), { it.label },
                    { onChange(set.copy(firstLoudness = it.first, lastLoudness = it.last)) },
                )
                LoudnessSlider("First alarm", set.firstLoudness, { onChange(set.copy(firstLoudness = it)) }) {
                    sample.play(set.sound, set.firstLoudness)
                }
            }
            LoudnessSlider(if (single) "Alarm" else "Last alarm", set.lastLoudness, { onChange(set.copy(lastLoudness = it)) }) {
                sample.play(set.sound, set.lastLoudness)
            }
            Label("Each alarm fades in over")
            Choice(FADES, set.fadeInSeconds, { if (it == 0) "No fade" else if (it == 60) "1 min" else "$it s" }, { onChange(set.copy(fadeInSeconds = it)) })
        }
    }
}

@Composable
private fun Sound(set: AlarmSet, sample: Sample, opened: MutableState<String>, onChange: (AlarmSet) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val latest by rememberUpdatedState(set)
    val picker = rememberLauncherForActivityResult(StartActivityForResult()) { result ->
        val uri = result.data?.getParcelableExtra(RingtoneManager.EXTRA_RINGTONE_PICKED_URI, Uri::class.java)
        if (result.resultCode != Activity.RESULT_OK || uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val copied = withContext(Dispatchers.IO) { PhoneSounds.copy(context, uri) }
            if (copied == null) {
                Toast.makeText(context, "That sound can't be read. Pick another one.", Toast.LENGTH_LONG).show()
            } else {
                onChange(latest.copy(sound = copied.name, soundTitle = copied.title))
            }
        }
    }
    val fromPhone = set.sound != Sounds.AUTO && set.sound !in Sounds.builtIn
    val name = if (fromPhone) set.soundTitle else SOUNDS.first { it.first == set.sound }.second
    Fold("Sound", if (set.vibrate) "$name, with vibration" else name, opened) {
        Column(Modifier.selectableGroup()) {
            SOUNDS.forEach { (id, name, note) ->
                SoundRow(name, note, set.sound == id) {
                    onChange(set.copy(sound = id, soundTitle = ""))
                    sample.play(id, 50)
                }
            }
            SoundRow(
                if (fromPhone) set.soundTitle else "From your phone",
                if (fromPhone) "From your phone. Tap to change it." else "Any alarm sound or music on it", fromPhone,
            ) { picker.launch(phoneSounds(context)) }
        }
        ToggleRow("Vibrate", null, set.vibrate, Modifier.padding(start = 20.dp, top = 12.dp, end = 20.dp)) { onChange(set.copy(vibrate = it)) }
    }
}

private val FADES = listOf(0, 10, 20, 30, 60)

private val SOUNDS = listOf(
    Triple(Sounds.AUTO, "Automatic", "Marimba while quiet, then the bell, then the horn"),
    Triple(Sounds.MARIMBA, "Marimba", "Soft and wooden"),
    Triple(Sounds.BELL, "Bell", "Clear and steady"),
    Triple(Sounds.HORN, "Horn", "Low and harsh, the hardest to sleep through"),
)

private val Loudness.label: String
    get() = when (this) {
        Loudness.SOFT -> "Soft"
        Loudness.RISING -> "Low to high"
        Loudness.LOUD -> "Loud"
    }

private fun phoneSounds(context: Context) = Intent(RingtoneManager.ACTION_RINGTONE_PICKER)
    .putExtra(RingtoneManager.EXTRA_RINGTONE_TYPE, RingtoneManager.TYPE_ALARM)
    .putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT, false)
    .putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_DEFAULT, false)
    .putExtra(RingtoneManager.EXTRA_RINGTONE_TITLE, context.getString(R.string.pick_sound))

/** Plays a sound for a few seconds, exactly as loud as the alarm will be. */
private class Sample(context: Context, private val scope: CoroutineScope) {
    private val ringer = Ringer(context)
    private var ending: Job? = null

    fun play(sound: String, loudness: Int) {
        ringer.play(sound, loudness, fadeInSeconds = 0, vibrate = false)
        ending?.cancel()
        ending = scope.launch {
            delay(3500)
            ringer.stop()
        }
    }

    fun release() = ringer.release()
}

@Composable
private fun LoudnessSlider(label: String, percent: Int, onChange: (Int) -> Unit, onPlay: () -> Unit) {
    // In fives. The marks for every step would only be noise.
    val state = remember { SliderState(percent.toFloat(), steps = 18, trackRange = 5f..100f) }
    SideEffect { if (state.value.roundToInt() != percent) state.value = percent.toFloat() }
    Row(Modifier.padding(top = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Row {
                Text(label, Modifier.weight(1f), color = shades.moon, style = Type.body)
                Text("$percent%", color = shades.moonSoft, style = Type.body)
            }
            Slider(
                state,
                {
                    state.value = it
                    onChange(it.roundToInt())
                },
                Modifier.semantics { contentDescription = "$label loudness" },
                track = { SliderDefaults.Track(it, drawTick = { _, _ -> }) },
            )
        }
        RoundButton(R.drawable.ic_play, "Hear the ${label.lowercase()} at $percent%", onPlay, Modifier.padding(start = 8.dp), tint = shades.lit)
    }
}

@Composable
private fun SoundRow(name: String, note: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().selectable(selected, role = Role.RadioButton, onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 12.dp),
        Arrangement.spacedBy(16.dp), Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(name, color = if (selected) shades.lit else shades.moon, style = Type.strong)
            Text(note, color = shades.moonSoft, style = Type.small)
        }
        if (selected) Icon(painterResource(R.drawable.ic_check), null, Modifier.size(24.dp), tint = shades.lit)
    }
}

@Composable
private fun Unanswered(set: AlarmSet, opened: MutableState<String>, onChange: (AlarmSet) -> Unit) {
    val takesOver = set.slots().size > 1 && set.every <= set.ringMinutes
    Fold("If you don't answer", if (takesOver) "It keeps ringing" else "Each one rings for ${set.ringMinutes} min", opened) {
        Column(Modifier.padding(horizontal = 20.dp)) {
            Text("Each alarm rings for", color = shades.moonSoft, style = Type.body)
            Spacer(Modifier.height(10.dp))
            Choice(RING_MINUTES, set.ringMinutes, { "$it min" }, { onChange(set.copy(ringMinutes = it)) })
            AnimatedVisibility(takesOver) {
                Text(
                    "The next one takes over before that, so it keeps ringing until you stop it.", Modifier.padding(top = 10.dp),
                    color = shades.moonSoft, style = Type.small,
                )
            }
        }
    }
}

private val RING_MINUTES = listOf(1, 2, 5, 10)

@Composable
internal fun ToggleRow(title: String, note: String?, on: Boolean, modifier: Modifier = Modifier, onChange: (Boolean) -> Unit) {
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 16.dp)) {
            Text(title, color = shades.moon, style = Type.strong)
            if (note != null) Text(note, color = shades.moonSoft, style = Type.small)
        }
        LampSwitch(on, onChange, title)
    }
}

@Composable
internal fun Label(text: String) {
    Text(text, Modifier.padding(top = 20.dp, bottom = 10.dp), color = shades.moonSoft, style = Type.body)
}
