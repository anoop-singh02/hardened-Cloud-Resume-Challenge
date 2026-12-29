package app.alarmswitch.ui

import android.content.Intent
import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.alarmswitch.Alarms
import app.alarmswitch.BuildConfig
import app.alarmswitch.R
import app.alarmswitch.core.Line
import app.alarmswitch.core.days
import app.alarmswitch.core.lines
import app.alarmswitch.widget.Rehearsal
import app.alarmswitch.wording
import java.time.ZoneId

/** Which alarms rang, and who switched what off where, day by day. The newest day is on top. */
@Composable
internal fun RecordScreen(alarms: Alarms, onClose: () -> Unit) {
    val context = LocalContext.current
    val words = context.wording()
    val zone = ZoneId.systemDefault()
    val today = rememberNow().atZone(zone).toLocalDate()
    val events by alarms.diary.events.collectAsStateWithLifecycle()
    val days = remember(events, today) { events.days(zone).map { words.day(it.date, today) to it.lines(words) } }

    Column(Modifier.fillMaxSize().background(shades.night).statusBarsPadding()) {
        Row(Modifier.padding(start = 8.dp, end = 20.dp).height(64.dp), verticalAlignment = Alignment.CenterVertically) {
            RoundButton(R.drawable.ic_back, "Back", onClose)
            Text("What happened", Modifier.padding(start = 4.dp).weight(1f), color = shades.moon, style = Type.heading)
            PillButton("Share", {
                val text = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, letter(days, alarms.memory.rehearsal))
                context.open(Intent.createChooser(text, null))
            })
        }
        LazyColumn(Modifier.padding(horizontal = 20.dp)) {
            items(days) { (day, lines) ->
                SectionTitle(day, above = 20.dp)
                Card { Column(Modifier.padding(horizontal = 20.dp, vertical = 14.dp), Arrangement.spacedBy(8.dp)) { lines.forEach { Entry(it) } } }
            }
            item {
                Text(
                    "Kept on this phone for 30 days. If something went wrong, share it with whoever is helping you.",
                    Modifier.padding(top = 20.dp), color = shades.moonSoft, style = Type.small,
                )
                Spacer(Modifier.height(24.dp).navigationBarsPadding())
            }
        }
    }
}

@Composable
private fun Entry(line: Line) {
    Row {
        Text(line.time, Modifier.width(96.dp).alignByBaseline(), color = shades.moonSoft, style = Type.small)
        Text(line.text, Modifier.weight(1f).alignByBaseline(), color = if (line.bad) shades.lit else shades.moon, style = Type.body)
    }
}

/** The last days as plain text, with what else one needs to know to make sense of them. */
private fun letter(days: List<Pair<String, List<Line>>>, films: Rehearsal?): String = buildString {
    append("Alarm Switch ${BuildConfig.VERSION_NAME}, ${Build.MODEL}, Android ${Build.VERSION.RELEASE} ${Build.ID}")
    if (films != null) append("\nWidgets: ${films.wrong ?: "can move"}")
    for ((day, lines) in days.take(7)) {
        append("\n\n$day")
        lines.forEach { append("\n${it.time}  ${it.text}") }
    }
}
