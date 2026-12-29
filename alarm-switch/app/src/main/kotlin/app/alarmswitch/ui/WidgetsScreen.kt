package app.alarmswitch.ui

import android.util.SizeF
import android.view.View
import android.widget.FrameLayout
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import app.alarmswitch.Alarms
import app.alarmswitch.R
import app.alarmswitch.core.Book
import app.alarmswitch.core.scene
import app.alarmswitch.core.switchOff
import app.alarmswitch.core.switchOn
import app.alarmswitch.widget.Kind
import app.alarmswitch.widget.WidgetDrawing
import app.alarmswitch.widget.Widgets
import app.alarmswitch.wording
import java.time.ZoneId
import kotlinx.coroutines.delay

/** Every kind of widget, as it would look on the home screen right now. */
@Composable
internal fun WidgetsScreen(alarms: Alarms, book: Book, onClose: () -> Unit) {
    val context = LocalContext.current
    val words = context.wording()
    val zone = ZoneId.systemDefault()
    val now = rememberNow()
    val palette = remember(book.settings.colour) { alarms.palette() }
    val scene = remember(book, now) { book.scene(now, zone, words) }
    val other = remember(book, now) {
        (if (scene.face.on) book.switchOff(now, zone) else book.switchOn(now, zone)).scene(now, zone, words)
    }
    LaunchedEffect(Unit) { alarms.later { Widgets.advertise(context) } }

    Column(Modifier.fillMaxSize().background(shades.night).statusBarsPadding()) {
        Row(Modifier.padding(horizontal = 8.dp).height(64.dp), verticalAlignment = Alignment.CenterVertically) {
            RoundButton(R.drawable.ic_back, "Back", onClose)
            Text("Widgets", Modifier.padding(start = 4.dp), color = shades.moon, style = Type.heading)
        }
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp), Arrangement.spacedBy(12.dp)) {
            Text(
                "Tap one to see how it moves. It only switches your alarms once it's on your home screen.",
                color = shades.moonSoft, style = Type.small,
            )
            Kind.entries.forEach { kind ->
                Card {
                    Column(Modifier.padding(16.dp)) {
                        BoxWithConstraints(Modifier.fillMaxWidth(), Alignment.Center) {
                            val size = SizeF(minOf(kind.usualSize.width, maxWidth.value), kind.usualSize.height)
                            Preview(
                                kind, size,
                                now = remember(scene, palette) { kind.drawing(context, scene, palette) },
                                other = remember(other, palette) { kind.drawing(context, other, palette) },
                            )
                        }
                        Row(Modifier.padding(start = 4.dp, top = 14.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(stringResource(kind.title), color = shades.moon, style = Type.strong)
                                Text(stringResource(kind.description), Modifier.padding(top = 2.dp), color = shades.moonSoft, style = Type.small)
                            }
                            PillButton("Add", { Widgets.offer(context, kind) }, strong = true)
                        }
                    }
                }
            }
            Text(
                "They can be made larger and smaller: touch and hold one on your home screen, then pull its edges.",
                Modifier.padding(top = 8.dp), color = shades.moonSoft, style = Type.small,
            )
            Spacer(Modifier.height(24.dp).navigationBarsPadding())
        }
    }
}

/** The widget itself. Going to [other] and back shows how it moves. */
@Composable
private fun Preview(kind: Kind, size: SizeF, now: WidgetDrawing, other: WidgetDrawing) {
    val context = LocalContext.current
    val moves = remember { Widgets.canMove(context) }
    var views by remember(now, size) { mutableStateOf(now.draw(size)) }
    // Each one moves once by itself, one after the other, so nobody has to guess that they do.
    var turn by remember { mutableIntStateOf(0) }
    LaunchedEffect(turn, now, other) {
        if (now.scene.morning || turn == 0 && !moves) return@LaunchedEffect
        if (turn == 0) delay(600L + 700L * kind.ordinal)
        views = Widgets.draw(other, size, before = now.takeIf { moves })
        delay(2_400)
        views = Widgets.draw(now, size, before = other.takeIf { moves })
        delay(2_400)
        views = now.draw(size)
    }
    val name = stringResource(kind.title)
    Box(Modifier.size(size.width.dp, size.height.dp)) {
        AndroidView(
            factory = { FrameLayout(it).apply { importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS } },
            modifier = Modifier.fillMaxSize(),
        ) { frame ->
            frame.removeAllViews()
            frame.addView(views.apply(frame.context, frame))
        }
        // Lies on top, so that a tap plays with the picture and leaves the alarms alone.
        Box(
            Modifier.matchParentSize()
                .clickable(remember { MutableInteractionSource() }, indication = null, onClickLabel = "Show how it moves") { turn++ }
                .semantics { contentDescription = "What $name looks like" },
        )
    }
}
