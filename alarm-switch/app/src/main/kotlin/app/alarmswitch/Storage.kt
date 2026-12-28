package app.alarmswitch

import android.content.Context
import android.util.AtomicFile
import android.util.Log
import androidx.core.content.edit
import app.alarmswitch.core.Book
import app.alarmswitch.core.BookJson
import java.io.File
import java.io.FileNotFoundException
import java.io.FileOutputStream
import java.io.IOException
import java.time.Instant

internal const val TAG = "AlarmSwitch"

/**
 * Storage that can be read before the phone is unlocked for the first time after a restart.
 * Updates often restart phones at night, and the morning's alarms still have to ring.
 */
internal fun Context.earlyStorage(): Context = createDeviceProtectedStorageContext()

/** Keeps the alarms in a file that is replaced in one step, so a crash cannot leave half of it. */
internal class Store(context: Context) {
    private val file = AtomicFile(File(context.earlyStorage().filesDir, "book.json"))

    fun load(): Book {
        val text = try {
            file.readFully().decodeToString()
        } catch (_: FileNotFoundException) {
            return Book()
        } catch (e: IOException) {
            Log.e(TAG, "Could not read the alarms", e)
            return Book()
        }
        return BookJson.read(text) ?: Book().also { Log.e(TAG, "The saved alarms are damaged") }
    }

    fun save(book: Book) {
        var out: FileOutputStream? = null
        try {
            out = file.startWrite()
            out.write(BookJson.write(book).encodeToByteArray())
            file.finishWrite(out)
        } catch (e: IOException) {
            Log.e(TAG, "Could not save the alarms", e)
            file.failWrite(out)
        }
    }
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

    /** The phone's own alarm volume, while an alarm has it turned up. */
    var ownVolume: Int?
        get() = prefs.getInt("ownVolume", -1).takeIf { it >= 0 }
        set(value) = prefs.edit(commit = true) { putInt("ownVolume", value ?: -1) }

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
