package app.alarmswitch.ui

import android.app.StatusBarManager
import android.content.ComponentName
import android.content.Context
import android.graphics.drawable.Icon as SystemIcon
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.alarmswitch.Alarms
import app.alarmswitch.BuildConfig
import app.alarmswitch.R
import app.alarmswitch.Sky
import app.alarmswitch.SwitchTile
import app.alarmswitch.core.Book
import app.alarmswitch.core.Colour
import app.alarmswitch.core.OffMeans
import app.alarmswitch.core.Palette
import app.alarmswitch.core.Settings
import app.alarmswitch.core.testAlarm
import app.alarmswitch.sky
import app.alarmswitch.update.Progress
import app.alarmswitch.update.Updates
import app.alarmswitch.wording
import kotlinx.coroutines.delay

private const val TEST_SECONDS = 10

/** What the app is set to, line by line. Each opens on a tap. */
@Composable
internal fun SettingsScreen(alarms: Alarms, book: Book, onClose: () -> Unit) {
    val context = LocalContext.current
    val settings = book.settings
    val change = { edit: Settings.() -> Settings ->
        alarms.later { this.change { _, _ -> copy(settings = this.settings.edit()) } }
    }
    val opened = rememberSaveable { mutableStateOf("") }

    Column(Modifier.fillMaxSize().background(shades.night).statusBarsPadding()) {
        PageTitle("Settings", onClose)
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp)) {
            Stack {
                SwitchingOff(settings, opened, change)
                Evening(settings, opened, change)
                Colours(alarms, settings.colour, opened) { change { copy(colour = it) } }
                Test(alarms, opened)
                Health(opened)
                Versions(opened)
                Way("Add the switch to Quick Settings") { offerTile(context) }
                Way("Open your Clock app's alarms") { context.openClockApp() }
            }
            About()
            Spacer(Modifier.height(24.dp).navigationBarsPadding())
        }
    }
}

@Composable
private fun SwitchingOff(settings: Settings, opened: MutableState<String>, change: (Settings.() -> Settings) -> Unit) {
    val nextOnly = settings.offMeans == OffMeans.NEXT_ONLY
    Fold("When you switch off", if (nextOnly) "Only the next morning" else "Everything", opened) {
        Column(Modifier.selectableGroup()) {
            Option(
                "Only the next morning", "The one after that rings as usual, so you can't forget to switch back on.", nextOnly,
            ) { change { copy(offMeans = OffMeans.NEXT_ONLY) } }
            Option(
                "Everything", "Nothing rings until you switch on again.", !nextOnly,
            ) { change { copy(offMeans = OffMeans.UNTIL_SWITCHED_ON) } }
        }
    }
}

@Composable
private fun Option(title: String, note: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().selectable(selected, role = Role.RadioButton, onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 12.dp),
        Arrangement.spacedBy(16.dp), Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, color = if (selected) shades.lit else shades.moon, style = Type.strong)
            Text(note, color = shades.moonSoft, style = Type.small)
        }
        Box(Modifier.size(24.dp)) {
            if (selected) Icon(painterResource(R.drawable.ic_check), null, tint = shades.lit)
        }
    }
}

@Composable
private fun Evening(settings: Settings, opened: MutableState<String>, change: (Settings.() -> Settings) -> Unit) {
    var picking by remember { mutableStateOf(false) }
    val words = LocalContext.current.wording()
    Fold("Evening reminder", if (settings.eveningCheck) "At ${words.clock(settings.eveningCheckAt)}" else "Off", opened) {
        Column(Modifier.padding(horizontal = 20.dp)) {
            ToggleRow(
                "If alarms are still off", "Only when you switched them off hours before, and may have forgotten.",
                settings.eveningCheck,
            ) { change { copy(eveningCheck = it) } }
            if (settings.eveningCheck) {
                PillButton("At ${words.clock(settings.eveningCheckAt)}", { picking = true }, Modifier.padding(top = 14.dp))
            }
        }
    }
    if (picking) {
        PickTime("Remind me at", settings.eveningCheckAt, { change { copy(eveningCheckAt = it) } }) { picking = false }
    }
}

@Composable
private fun Colours(alarms: Alarms, picked: Colour, opened: MutableState<String>, onPick: (Colour) -> Unit) {
    val wallpaper by alarms.wallpaper.collectAsStateWithLifecycle()
    Fold("Color", picked.label, opened) {
        Column(Modifier.selectableGroup().padding(horizontal = 14.dp), Arrangement.spacedBy(10.dp)) {
            Colour.entries.chunked(4).forEach { row ->
                Row {
                    row.forEach { colour ->
                        val palette = remember(colour, wallpaper) { Palette.of(colour, wallpaper) }
                        Look(colour, palette, colour == picked, Modifier.weight(1f)) { onPick(colour) }
                    }
                    repeat(4 - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
        Text(
            "Used on the widgets and in the app. It never changes your wallpaper.", Modifier.padding(start = 20.dp, top = 14.dp, end = 20.dp),
            color = shades.moonSoft, style = Type.small,
        )
    }
}

/** One of the looks: a small sunrise, and what it is called. */
@Composable
private fun Look(colour: Colour, palette: Palette, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val lit = Color(palette.lit)
    Column(
        modifier.clip(RoundedCornerShape(20.dp)).selectable(selected, role = Role.RadioButton, onClick = onClick)
            .semantics(mergeDescendants = true) { contentDescription = colour.label }.padding(4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier.fillMaxWidth().aspectRatio(1.05f).border(2.dp, if (selected) lit else Color.Transparent, RoundedCornerShape(20.dp)).padding(5.dp)
                .clip(RoundedCornerShape(15.dp)).drawWithCache {
                    val (w, h) = size.width to size.height
                    val sky = Sky(w, h, density, x = w / 2, rim = 0.72f * h, planet = 1.5f * w, reach = 0.72f * w, sun = 0.13f * w)
                    onDrawBehind { paper { sky(sky, palette, 1f) } }
                },
        )
        OneLine(
            if (colour == Colour.WALLPAPER) "Wallpaper" else colour.label, if (selected) shades.moon else shades.moonSoft, Type.small,
            Modifier.padding(top = 4.dp).clearAndSetSemantics {},
        )
    }
}

private val Colour.label: String
    get() = if (this == Colour.WALLPAPER) "Match my wallpaper" else name.lowercase().replace('_', ' ').replaceFirstChar { it.uppercase() }

/** Goes the whole way a real alarm goes, so hearing it means the real ones will be heard. */
@Composable
private fun Test(alarms: Alarms, opened: MutableState<String>) {
    var left by remember { mutableIntStateOf(0) }
    LaunchedEffect(left) {
        if (left > 0) {
            delay(1000)
            left--
        }
    }
    Fold("Test alarm", "Hear the loudest one", opened) {
        Column(Modifier.padding(horizontal = 20.dp)) {
            Text(
                "Rings your loudest alarm in $TEST_SECONDS seconds. Lock the phone to see it the way you will in the morning.",
                color = shades.moon, style = Type.body,
            )
            PillButton(
                if (left > 0) "Rings in $left s" else "Ring a test alarm",
                {
                    left = TEST_SECONDS
                    alarms.later { change { now, zone -> testAlarm(now.plusSeconds(TEST_SECONDS.toLong()), zone) } }
                },
                Modifier.padding(top = 14.dp), strong = true, enabled = left == 0,
            )
        }
    }
}

@Composable
private fun Health(opened: MutableState<String>) {
    val context = LocalContext.current
    val problems = rememberOnReturn { problems() }
    val askToNotify = rememberNotificationRequest()
    Fold("Phone settings", problems.firstOrNull()?.title ?: "All as alarms need them", opened) {
        Column {
            Problem.entries.forEach { check ->
                val bad = check in problems
                Row(
                    Modifier.fillMaxWidth()
                        .then(if (bad) Modifier.clickable { if (check == Problem.NOTIFICATIONS) askToNotify() else context.fix(check) } else Modifier)
                        .padding(horizontal = 20.dp, vertical = 12.dp),
                    Arrangement.spacedBy(16.dp), Alignment.CenterVertically,
                ) {
                    Icon(
                        painterResource(if (bad) R.drawable.ic_warning else R.drawable.ic_check), null,
                        Modifier.size(24.dp), tint = if (bad) shades.moon else shades.lit,
                    )
                    Column(Modifier.weight(1f)) {
                        Text(if (bad) check.title else check.fine, color = shades.moon, style = Type.strong)
                        if (bad) Text("${check.why} Tap to fix.", color = shades.moonSoft, style = Type.small)
                    }
                }
            }
        }
    }
}

private fun offerTile(context: Context) = context.getSystemService(StatusBarManager::class.java).requestAddTileService(
    ComponentName(context, SwitchTile::class.java), context.getString(R.string.tile_name),
    SystemIcon.createWithResource(context, R.drawable.ic_logo), context.mainExecutor,
) {}

@Composable
private fun Versions(opened: MutableState<String>) {
    val context = LocalContext.current
    val updates = Updates.of(context)
    val allowed = rememberOnReturn { updates.allowed }
    val progress by updates.progress.collectAsStateWithLifecycle()
    val now = rememberNow()
    val words = context.wording()
    Fold("Updates", "Version ${BuildConfig.VERSION_NAME}", opened) {
        Column(Modifier.padding(horizontal = 20.dp)) {
            val status = when (val at = progress) {
                is Progress.UpToDate ->
                    if (at.checkedAt == null) "Not checked yet." else "The newest one, as of ${words.span(at.checkedAt, now)} ago."
                Progress.Looking -> "Looking for a newer one\u2026"
                Progress.Unreachable -> "Couldn't check just now. The app tries again by itself."
                is Progress.Ready -> "Version ${at.release.name} is ready. ${at.release.notes}"
                is Progress.Installing -> "Installing ${at.release.name}. The app closes for a moment."
                is Progress.Refused -> "Android did not take ${at.release.name}. The app tries again by itself. (${at.why})"
            }
            Text(status, color = shades.moonSoft, style = Type.small)
            if (!allowed) {
                Text(
                    "To install new versions on its own, the app needs your OK once.", Modifier.padding(top = 12.dp),
                    color = shades.moon, style = Type.body,
                )
            }
            FlowRow(Modifier.padding(top = 14.dp), Arrangement.spacedBy(8.dp), Arrangement.spacedBy(8.dp)) {
                if (!allowed) PillButton("Allow", { context.open(updates.askToBeAllowed()) }, strong = true)
                when (val at = progress) {
                    is Progress.Ready -> PillButton("Install now", { updates.installNow(at.release) }, strong = allowed)
                    else -> PillButton(
                        "Check now", { updates.lookNow() },
                        enabled = at != Progress.Looking && at !is Progress.Installing,
                    )
                }
            }
        }
    }
}

@Composable
private fun About() {
    Text(
        "The app goes online only to fetch its own updates. Type: Google Sans Flex (Open Font License). " +
            "Icons: Material Symbols (Apache License 2.0).",
        Modifier.padding(top = 28.dp), color = shades.moonSoft, style = Type.small,
    )
}
