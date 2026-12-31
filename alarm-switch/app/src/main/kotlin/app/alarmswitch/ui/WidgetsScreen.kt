package app.alarmswitch.ui

import android.os.Build.VERSION.SDK_INT
import android.os.Build.VERSION_CODES.BAKLAVA
import android.util.SizeF
import android.view.View
import android.widget.FrameLayout
import android.widget.RemoteViews
import android.widget.Toast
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onVisibilityChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.LifecycleResumeEffect
import app.alarmswitch.Alarms
import app.alarmswitch.Time
import app.alarmswitch.core.Book
import app.alarmswitch.core.scene
import app.alarmswitch.core.switchOff
import app.alarmswitch.core.switchOn
import app.alarmswitch.widget.Kind
import app.alarmswitch.widget.WidgetDrawing
import app.alarmswitch.widget.Widgets
import app.alarmswitch.wording
import java.time.ZoneId
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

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
    val moves = remember { Widgets.canMove(context) }
    val turns = remember { Mutex() }
    val add = rememberAdding()
    LaunchedEffect(Unit) { alarms.later { Widgets.advertise(context) } }

    Column(Modifier.fillMaxSize().background(shades.night).statusBarsPadding()) {
        PageTitle("Widgets", onClose)
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp), Arrangement.spacedBy(12.dp)) {
            Text(
                "Tap one to see how it ${if (moves) "moves" else "changes"}. It only switches your alarms once it's on your home screen.",
                color = shades.moonSoft, style = Type.small,
            )
            Kind.entries.forEach { kind ->
                Card {
                    Column(Modifier.padding(16.dp)) {
                        BoxWithConstraints(Modifier.fillMaxWidth(), Alignment.Center) {
                            val size = SizeF(minOf(kind.usualSize.width, maxWidth.value), kind.usualSize.height)
                            Preview(
                                kind, size, moves, turns,
                                now = remember(scene, palette) { kind.drawing(context, scene, palette) },
                                other = remember(other, palette) { kind.drawing(context, other, palette) },
                            )
                        }
                        Row(Modifier.padding(start = 4.dp, top = 14.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(stringResource(kind.title), color = shades.moon, style = Type.strong)
                                Text(stringResource(kind.description), Modifier.padding(top = 2.dp), color = shades.moonSoft, style = Type.small)
                            }
                            PillButton("Add", { add(kind) }, strong = true)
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

/**
 * Asks the home screen for a widget, and opens it when it has one more. It only puts them in their places when
 * somebody looks. If several are waiting by then, some home screens crash, and all of them are gone.
 */
@Composable
private fun rememberAdding(): (Kind) -> Unit {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    // How many it had when it was asked for more.
    var before by remember { mutableStateOf<Int?>(null) }
    var opening by remember { mutableStateOf<Job?>(null) }
    LifecycleResumeEffect(Unit) {
        if (Widgets.placed(context) > (before ?: Int.MAX_VALUE)) {
            opening = scope.launch {
                // If it is opened while its own question is still moving away, it can put the new one there twice.
                delay(1000)
                context.openHomeScreen()
            }
        } else {
            before = null
        }
        onPauseOrDispose { opening?.cancel() }
    }
    // Whoever pulls it to its place sees the home screen on the way, and may come back to this page much later.
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { before = null }
    return { kind ->
        opening?.cancel()
        val now = Widgets.placed(context)
        if (Widgets.offer(context, kind)) {
            before = before ?: now
        } else {
            val how = "Touch and hold an empty place on your home screen, then tap Widgets."
            Toast.makeText(context, how, Toast.LENGTH_LONG).show()
        }
    }
}

/**
 * The widget itself. Going to [other] and back shows how it moves. Each one does that once by itself as soon as
 * it can be seen, so nobody has to guess, and they take [turns].
 */
@Composable
private fun Preview(kind: Kind, size: SizeF, moves: Boolean, turns: Mutex, now: WidgetDrawing, other: WidgetDrawing) {
    var picture by remember(now, size) { mutableStateOf(now.draw(size).views) }
    // Leads to the picture, if there is one.
    var film by remember(now, size) { mutableStateOf<RemoteViews?>(null) }
    fun show(from: WidgetDrawing, to: WidgetDrawing) {
        film = null
        if (SDK_INT >= BAKLAVA && moves) Widgets.attempt { film = to.film(from, size, Time.now()) }
        picture = to.draw(size).views
    }
    var seen by remember { mutableStateOf(false) }
    var taps by remember { mutableIntStateOf(0) }
    LaunchedEffect(seen, taps, now, other) {
        if (now.scene.morning || taps == 0 && !(moves && seen)) return@LaunchedEffect
        if (taps == 0) turns.withLock { delay(900) }
        show(now, other)
        delay(2_400)
        show(other, now)
        delay(2_400)
        film = null
    }
    val name = stringResource(kind.title)
    Box(Modifier.size(size.width.dp, size.height.dp).onVisibilityChanged(minFractionVisible = 0.6f) { if (it) seen = true }) {
        AndroidView(
            factory = { FrameLayout(it).apply { importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS } },
            modifier = Modifier.fillMaxSize(),
        ) { frame ->
            frame.removeAllViews()
            fun put(views: RemoteViews) = frame.addView(views.apply(frame.context, frame))
            if (film?.let { Widgets.attempt { put(it) } } != true) put(picture)
        }
        // Lies on top, so that a tap plays with the picture and leaves the alarms alone.
        Box(
            Modifier.matchParentSize()
                .clickable(remember { MutableInteractionSource() }, indication = null, onClickLabel = if (moves) "Show how it moves" else "Show how it changes") {
                    taps++
                }
                .semantics { contentDescription = "What $name looks like" },
        )
    }
}
