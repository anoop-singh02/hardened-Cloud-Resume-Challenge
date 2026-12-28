package app.alarmswitch.ring

import android.content.Context
import android.media.RingtoneManager
import android.net.Uri
import android.util.Log
import app.alarmswitch.TAG
import app.alarmswitch.earlyStorage
import java.io.File
import java.io.IOException
import java.util.UUID

/**
 * Sounds picked from the phone. Each is copied, because the original cannot be read before the
 * phone is unlocked, and may be deleted or moved without the alarm noticing.
 */
internal object PhoneSounds {
    class Copied(val name: String, val title: String)

    fun file(context: Context, name: String) = File(folder(context), name)

    /** Null if the sound cannot be read. */
    fun copy(context: Context, from: Uri): Copied? {
        val title = RingtoneManager.getRingtone(context, from)?.getTitle(context) ?: "Sound from this phone"
        val name = UUID.randomUUID().toString()
        val target = file(context, name)
        return try {
            folder(context).mkdirs()
            val input = context.contentResolver.openInputStream(from) ?: return null
            input.use { source -> target.outputStream().use(source::copyTo) }
            Copied(name, title)
        } catch (e: IOException) {
            unreadable(target, e)
        } catch (e: SecurityException) {
            unreadable(target, e)
        }
    }

    private fun unreadable(target: File, reason: Exception): Copied? {
        Log.w(TAG, "Could not copy that sound", reason)
        target.delete()
        return null
    }

    /** Deletes copies that no alarm uses any more. */
    fun keepOnly(context: Context, names: Set<String>) {
        folder(context).listFiles()?.filterNot { it.name in names }?.forEach { it.delete() }
    }

    private fun folder(context: Context) = File(context.earlyStorage().filesDir, "sounds")
}
