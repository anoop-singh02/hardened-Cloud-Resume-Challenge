package app.alarmswitch.ui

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
                    if (ringing != null || alarmPage) RingScreen(onClose = { alarmPage = false }) else Pages(alarms, book)
                }
            }
        }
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

/** Where in the app you are. An edit page without an id is for a new set. */
private data class Page(val name: String, val id: Int? = null) {
    val depth: Int get() = if (name == HOME) 0 else 1

    companion object {
        const val HOME = "home"
        const val EDIT = "edit"
        const val SETTINGS = "settings"
        const val RECORD = "record"
        const val WIDGETS = "widgets"

        fun parse(text: String) = Page(text.substringBefore(':'), text.substringAfter(':', "").toIntOrNull())
    }

    override fun toString() = if (id == null) name else "$name:$id"
}

@Composable
private fun Pages(alarms: Alarms, book: Book) {
    if (book.sets.isEmpty()) {
        Welcome(alarms)
        return
    }
    var where by rememberSaveable { mutableStateOf(Page.HOME) }
    val go = { page: Page -> where = page.toString() }
    val home = { where = Page.HOME }
    BackHandler(where != Page.HOME, home)

    AnimatedContent(
        targetState = where,
        transitionSpec = {
            val way = if (Page.parse(targetState).depth >= Page.parse(initialState).depth) 1 else -1
            (slideInHorizontally(tween(280)) { way * it / 8 } + fadeIn(tween(220))) togetherWith
                (slideOutHorizontally(tween(280)) { -way * it / 8 } + fadeOut(tween(120)))
        },
        label = "page",
    ) { shown ->
        val page = Page.parse(shown)
        when (page.name) {
            Page.EDIT -> {
                val set = remember(page) { page.id?.let(book::set) }
                EditScreen(
                    original = set,
                    onSave = { edited ->
                        alarms.later {
                            change { now, zone -> save(edited, now, zone) }
                            forgetOldSounds()
                        }
                        home()
                    },
                    onDelete = set?.let {
                        {
                            alarms.later {
                                change { _, _ -> remove(it.id) }
                                forgetOldSounds()
                            }
                            home()
                        }
                    },
                    onClose = home,
                )
            }
            Page.SETTINGS -> SettingsScreen(alarms, book, onWidgets = { go(Page(Page.WIDGETS)) }, onClose = home)
            Page.WIDGETS -> WidgetsScreen(alarms, book, onClose = home)
            Page.RECORD -> RecordScreen(alarms, onClose = home)
            else -> HomeScreen(
                alarms, book,
                onEdit = { go(Page(Page.EDIT, it)) },
                onSettings = { go(Page(Page.SETTINGS)) },
                onRecord = { go(Page(Page.RECORD)) },
                onWidgets = { go(Page(Page.WIDGETS)) },
            )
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
