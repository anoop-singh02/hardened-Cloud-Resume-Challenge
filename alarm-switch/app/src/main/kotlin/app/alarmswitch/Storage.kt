package app.alarmswitch

import android.content.Context
import android.util.AtomicFile
import android.util.Log
import androidx.core.content.edit
import app.alarmswitch.core.Book
import app.alarmswitch.core.BookJson
import app.alarmswitch.core.Event
import app.alarmswitch.core.Record
import app.alarmswitch.core.Record.with
import app.alarmswitch.core.Scene
import app.alarmswitch.core.SceneJson
import app.alarmswitch.widget.Rehearsal
import java.io.File
import java.io.FileNotFoundException
import java.io.FileOutputStream
import java.io.IOException
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

internal const val TAG = "AlarmSwitch"

/**
 * Storage that can be read before the phone is unlocked for the first time after a restart.
 * Updates often restart phones at night, and the morning's alarms still have to ring.
 */
internal fun Context.earlyStorage(): Context = createDeviceProtectedStorageContext()

/** A file that is replaced in one step, so a crash cannot leave half of it. */
private class TextFile(context: Context, private val name: String) {
    private val file = AtomicFile(File(context.earlyStorage().filesDir, name))

    fun read(): String? = try {
        file.readFully().decodeToString()
    } catch (_: FileNotFoundException) {
        null
    } catch (e: IOException) {
        Log.e(TAG, "Could not read $name", e)
        null
    }

    fun write(text: String) {
        var out: FileOutputStream? = null
        try {
            out = file.startWrite()
            out.write(text.encodeToByteArray())
            file.finishWrite(out)
        } catch (e: IOException) {
            Log.e(TAG, "Could not save $name", e)
            file.failWrite(out)
        }
    }
}

/** Keeps the alarms. */
internal class Store(context: Context) {
    private val file = TextFile(context, "book.json")

    fun load(): Book {
        val text = file.read() ?: return Book()
        return BookJson.read(text) ?: Book().also { Log.e(TAG, "The saved alarms are damaged") }
    }

    fun save(book: Book) = file.write(BookJson.write(book))
}

/** Keeps what happened to them. [recall] is asked once, by the first version that keeps a record. */
internal class Diary(context: Context, recall: () -> List<Event>) {
    private val file = TextFile(context, "record.json")
    private val state = MutableStateFlow(Record.read(file.read()) ?: begin(recall))

    val events: StateFlow<List<Event>> = state.asStateFlow()

    @Synchronized
    fun add(event: Event) {
        state.value = state.value.with(event).also(::keep)
    }

    private fun begin(recall: () -> List<Event>): List<Event> = try {
        recall()
    } catch (e: Exception) {
        // The alarms do not depend on this, and have to work without it.
        Log.e(TAG, "Could not find out what happened before", e)
        emptyList()
    }.also(::keep)

    private fun keep(events: List<Event>) = file.write(Record.write(events))
}

/**
 * Up to when it is known which alarms rang, and how the phone's clock stood then. If somebody has
 * moved it since, alarms that seem to be missing were never due.
 */
internal data class Watch(val until: Instant, val startedAt: Instant, val starts: Int, val zone: ZoneId) {
    fun sameClock(now: Watch) = zone == now.zone &&
        (starts != now.starts || Duration.between(startedAt, now.startedAt).abs() < Duration.ofMinutes(1))
}

/** What the app has to remember besides the alarms themselves. */
internal class Memory(context: Context) {
    private val prefs = context.earlyStorage().getSharedPreferences("memory", Context.MODE_PRIVATE)

    /** The alarm that rang most recently. */
    var lastRang: Instant?
        get() = moment("lastRang")
        set(value) = prefs.edit { putLong("lastRang", value?.toEpochMilli() ?: 0) }

    /** When Android was last given the alarms. One that fell due after this and never came was missed. */
    var plannedAt: Instant?
        get() = moment("plannedAt")
        set(value) = prefs.edit { putLong("plannedAt", value?.toEpochMilli() ?: 0) }

    var watch: Watch?
        get() = prefs.getString("watch", null)?.split(' ')?.let { (until, startedAt, starts, zone) ->
            Watch(Instant.ofEpochMilli(until.toLong()), Instant.ofEpochMilli(startedAt.toLong()), starts.toInt(), ZoneId.of(zone))
        }
        set(value) = prefs.edit {
            putString("watch", value?.run { "${until.toEpochMilli()} ${startedAt.toEpochMilli()} $starts ${zone.id}" })
        }

    /** Up to when it is known how the app itself has ended. */
    var endingsSeen: Instant?
        get() = moment("endingsSeen")
        set(value) = prefs.edit { putLong("endingsSeen", value?.toEpochMilli() ?: 0) }

    /** The phone's own alarm volume, while an alarm has it turned up. */
    var ownVolume: Int?
        get() = prefs.getInt("ownVolume", -1).takeIf { it >= 0 }
        set(value) = prefs.edit(commit = true) { putInt("ownVolume", value ?: -1) }

    /** What the widgets showed last, and a number that stands for its colours. */
    var shown: Pair<Scene, Int>?
        get() = SceneJson.read(prefs.getString("shown", null))?.let { it to prefs.getInt("shownIn", 0) }
        set(value) = prefs.edit {
            putString("shown", value?.first?.let(SceneJson::write))
            putInt("shownIn", value?.second ?: 0)
        }

    /** How it went when the app last tried to play films to itself. */
    var rehearsal: Rehearsal?
        get() = prefs.getString("rehearsal", null)?.let { Rehearsal(it, prefs.getString("rehearsalWrong", null)) }
        set(value) = prefs.edit(commit = true) {
            putString("rehearsal", value?.version)
            putString("rehearsalWrong", value?.wrong)
        }

    /** The wallpaper's main colours, kept because they cannot be looked up on a locked phone. */
    var wallpaper: List<Int>
        get() = prefs.getString("wallpaper", null)?.split(' ')?.mapNotNull { it.toIntOrNull() }.orEmpty()
        set(value) = prefs.edit { putString("wallpaper", value.joinToString(" ")) }

    /** Suggestions on the main screen that have been dealt with or waved away. */
    var settled: Set<String>
        get() = prefs.getStringSet("settled", null).orEmpty()
        set(value) = prefs.edit { putStringSet("settled", value) }

    /** When the app last found out whether there is a newer version of it. */
    var checkedAt: Instant?
        get() = moment("checkedAt")
        set(value) = prefs.edit { putLong("checkedAt", value?.toEpochMilli() ?: 0) }

    /** The newest version that a notification has asked to install. */
    var announced: Long
        get() = prefs.getLong("announced", 0)
        set(value) = prefs.edit { putLong("announced", value) }

    private fun moment(key: String): Instant? =
        prefs.getLong(key, 0).takeIf { it > 0 }?.let(Instant::ofEpochMilli)
}
