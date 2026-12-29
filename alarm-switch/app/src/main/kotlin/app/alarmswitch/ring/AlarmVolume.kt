package app.alarmswitch.ring

import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.AudioManager.STREAM_ALARM
import android.util.Log
import app.alarmswitch.Alarms
import app.alarmswitch.TAG

/**
 * Turns the phone's alarm volume all the way up while something rings, so that a loudness set
 * in the app means the same wherever the slider was left, and puts the slider back afterwards.
 */
internal object AlarmVolume {
    private val users = HashSet<Any>()

    /** Returns how many dB below its maximum the phone stays, should it refuse to be turned up. */
    @Synchronized
    fun raise(context: Context, user: Any): Float {
        val audio = context.getSystemService(AudioManager::class.java)
        val memory = Alarms.of(context).memory
        val max = audio.getStreamMaxVolume(STREAM_ALARM)
        val own = audio.getStreamVolume(STREAM_ALARM)
        // Before the first of them asks, the slider is where its owner left it.
        val untouched = users.isEmpty() || memory.ownVolume == null
        users += user
        if (own == max) return 0f
        if (untouched) memory.ownVolume = own
        set(audio, max)

        val reached = audio.getStreamVolume(STREAM_ALARM)
        if (reached == max) return 0f
        Log.w(TAG, "The alarm volume stayed at $reached of $max")
        return (decibels(audio, max) - decibels(audio, reached)).takeIf { it.isFinite() }?.coerceAtLeast(0f) ?: 0f
    }

    @Synchronized
    fun restore(context: Context, user: Any? = null) {
        users -= user ?: this
        if (users.isNotEmpty()) return
        val memory = Alarms.of(context).memory
        val own = memory.ownVolume ?: return
        val audio = context.getSystemService(AudioManager::class.java)
        val max = audio.getStreamMaxVolume(STREAM_ALARM)
        // If someone moved the slider meanwhile, that is where they want it.
        if (audio.getStreamVolume(STREAM_ALARM) == max) {
            set(audio, own)
            // Android only listens to an app that rings or is on the screen, and does not say so.
            // Remembered, it is put back when the app is opened or the next alarm ends.
            if (audio.getStreamVolume(STREAM_ALARM) == max) return
        }
        memory.ownVolume = null
    }

    private fun set(audio: AudioManager, volume: Int) {
        try {
            audio.setStreamVolume(STREAM_ALARM, volume, 0)
        } catch (e: SecurityException) {
            Log.w(TAG, "Do Not Disturb kept the alarm volume as it was", e)
        }
    }

    private fun decibels(audio: AudioManager, volume: Int): Float =
        audio.getStreamVolumeDb(STREAM_ALARM, volume, AudioDeviceInfo.TYPE_BUILTIN_SPEAKER)
}
