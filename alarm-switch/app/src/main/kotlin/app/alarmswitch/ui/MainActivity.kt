package app.alarmswitch.ui

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.alarmswitch.Alarms
import app.alarmswitch.aside
import app.alarmswitch.core.Book
import app.alarmswitch.core.Palette
import app.alarmswitch.core.remove
import app.alarmswitch.core.save
import app.alarmswitch.ring.AlarmVolume
import app.alarmswitch.ring.RingScreen
import app.alarmswitch.ring.RingService
import app.alarmswitch.update.Updates

class MainActivity : ComponentActivity() {
    /** How often a widget or a notification has led here while the app was still open. */
    private var calls by mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val clear = SystemBarStyle.dark(Color.TRANSPARENT)
        enableEdgeToEdge(clear, clear)
        val alarms = Alarms.of(this)
        setContent {
            val book by alarms.book.collectAsStateWithLifecycle()
            val ringing by RingService.ringing.collectAsStateWithLifecycle()
            val wallpaper by alarms.wallpaper.collectAsStateWithLifecycle()
            val colour = book.settings.colour
            val shades = remember(colour, wallpaper) { Shades(Palette.of(colour, wallpaper)) }
            var alarmPage by remember { mutableStateOf(false) }
            LaunchedEffect(ringing) { if (ringing != null) alarmPage = true }
            SwitchTheme(shades) {
                Box(Modifier.fillMaxSize().background(shades.night)) {
                    // Whatever the app was opened for, a ringing alarm comes first. Its page stays a
                    // while after Stop, or a second tap would land on whatever is underneath.
                    if (ringing != null || alarmPage) RingScreen(onClose = { alarmPage = false }) else Pages(alarms, book, calls)
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        // The icon leads back to the page that was left open. All the others are about the next alarms.
        if (intent.action != Intent.ACTION_MAIN) calls++
    }

    override fun onStart() {
        super.onStart()
        // Puts everything right again if Android had stopped the app completely.
        Alarms.of(this).later {
            aside("Putting the alarm volume back") { AlarmVolume.restore(applicationContext) }
            sync()
        }
        Updates.of(this).lookNow()
    }
}

private const val HOME = "home"
private const val MORE = "more"
private const val EDIT = "edit"
private const val SETTINGS = "settings"
private const val RECORD = "record"
private const val WIDGETS = "widgets"

/** The page that the last one in [path] was opened from. Up to version 1.2 the path was only that last page. */
private fun before(path: String) = path.substringBeforeLast('/', missingDelimiterValue = HOME)

@Composable
internal fun Pages(alarms: Alarms, book: Book, calls: Int = 0) {
    if (book.sets.isEmpty()) {
        Welcome(alarms)
        return
    }
    // The pages that led here, as in "home/more/edit:3". The edit page without a number is for a new set.
    var path by rememberSaveable { mutableStateOf(HOME) }
    BackHandler(path != HOME) { path = before(path) }
    // What somebody is in the middle of changing stays open.
    LaunchedEffect(calls) { if (calls > 0 && !path.substringAfterLast('/').startsWith(EDIT)) path = HOME }

    AnimatedContent(
        targetState = path,
        transitionSpec = {
            val way = if (targetState.length >= initialState.length) 1 else -1
            (slideInHorizontally(tween(280)) { way * it / 8 } + fadeIn(tween(220))) togetherWith
                (slideOutHorizontally(tween(280)) { -way * it / 8 } + fadeOut(tween(120)))
        },
        label = "page",
    ) { shown ->
        // A second tap on a page that is already on its way out leads nowhere.
        val go = { page: String -> if (path == shown) path = "$shown/$page" }
        val back = { if (path == shown) path = before(shown) }
        val edit = { id: Int? -> go(if (id == null) EDIT else "$EDIT:$id") }
        val page = shown.substringAfterLast('/')
        when (page.substringBefore(':')) {
            EDIT -> {
                val set = remember(page) { page.substringAfter(':', "").toIntOrNull()?.let(book::set) }
                EditScreen(
                    original = set,
                    onSave = { edited ->
                        alarms.later {
                            change { now, zone -> save(edited, now, zone) }
                            forgetOldSounds()
                        }
                        back()
                    },
                    onDelete = set?.let {
                        {
                            alarms.later {
                                change { _, _ -> remove(it.id) }
                                forgetOldSounds()
                            }
                            back()
                        }
                    },
                    onClose = back,
                )
            }
            MORE -> MoreScreen(
                alarms, book, onEdit = edit, onRecord = { go(RECORD) }, onWidgets = { go(WIDGETS) }, onSettings = { go(SETTINGS) }, onClose = back,
            )
            SETTINGS -> SettingsScreen(alarms, book, onClose = back)
            WIDGETS -> WidgetsScreen(alarms, book, onClose = back)
            RECORD -> RecordScreen(alarms, onClose = back)
            else -> HomeScreen(alarms, book, onEdit = edit, onRecord = { go(RECORD) }, onMore = { go(MORE) })
        }
    }
}

/** The first thing a new user sees is their own alarms, ready to be switched on. */
@Composable
private fun Welcome(alarms: Alarms) {
    val askToNotify = rememberNotificationRequest()
    EditScreen(
        original = null,
        onSave = { set ->
            alarms.later { change { now, zone -> save(set, now, zone) } }
            askToNotify()
        },
        onDelete = null,
        onClose = null,
    )
}
