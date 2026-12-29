package app.alarmswitch.ring

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.VibratorManager
import android.util.Log
import app.alarmswitch.Alarms
import app.alarmswitch.R
import app.alarmswitch.TAG
import app.alarmswitch.aside
import app.alarmswitch.core.Sounds
import app.alarmswitch.core.Volume

/**
 * Makes the noise: a sound that climbs to its loudness, and vibration to match.
 *
 * It works on a thread of its own, so a sound that is slow to open cannot freeze the Stop button.
 */
internal class Ringer(private val context: Context, private val onLevel: (Float) -> Unit = {}) {
    private val audio = context.getSystemService(AudioManager::class.java)
    private val vibrator = context.getSystemService(VibratorManager::class.java).defaultVibrator
    private val thread = HandlerThread("ringer").apply { start() }
    private val handler = Handler(thread.looper)

    /** What kept this alarm from being as loud as it should be, for the record. */
    @Volatile var trouble = ""
        private set

    private val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
        .setAudioAttributes(ALARM_SOUND)
        .build()

    // Everything below belongs to [thread].
    private var player: MediaPlayer? = null
    private var playing = ""
    private var ringing = false
    private var sound = ""
    private var target = 0
    private var fadeInSeconds = 0
    private var startAt = 0f
    private var startedAt = 0L
    private var level = 0f
    private var shortfallDb = 0f
    private var lastTurn = 0L
    private var lastTry = 0L

    /** Starts an alarm. One that is already ringing hands over, and the sound carries on from its loudness. */
    fun play(sound: String, loudness: Int, fadeInSeconds: Int, vibrate: Boolean) = handler.post {
        startAt = if (ringing) level else Volume.FADE_FROM
        startedAt = SystemClock.elapsedRealtime()
        this.sound = Sounds.forLoudness(sound, loudness)
        this.fadeInSeconds = fadeInSeconds
        target = loudness
        ringing = true
        val alarms = Alarms.of(context)
        turnUp()
        alarms.aside("Asking others to be quiet") { audio.requestAudioFocus(focus) }
        open()
        climb.run()
        alarms.aside("Vibrating") { if (vibrate) vibrator.vibrate(buzz(loudness), ALARM_VIBRATION) else vibrator.cancel() }
    }

    /** Makes this one alarm louder or quieter, for the volume keys. */
    fun nudge(by: Int) = handler.post {
        target = (level + by).toInt().coerceIn(5, 100)
        fadeInSeconds = 0
        climb.run()
    }

    fun stop() = handler.post {
        handler.removeCallbacks(climb)
        ringing = false
        player?.release()
        player = null
        level = 0f
        onLevel(level)
        val alarms = Alarms.of(context)
        alarms.aside("Ending the vibration") { vibrator.cancel() }
        alarms.aside("Letting others play again") { audio.abandonAudioFocusRequest(focus) }
        alarms.aside("Putting the alarm volume back") { AlarmVolume.restore(context, this) }
    }

    fun release() {
        stop()
        thread.quitSafely()
    }

    private val climb = object : Runnable {
        override fun run() {
            handler.removeCallbacks(this)
            level = Volume.fade(SystemClock.elapsedRealtime() - startedAt, fadeInSeconds, target, startAt)
            if (player == null && SystemClock.elapsedRealtime() - lastTry > 1000) open()
            if (shortfallDb > 0 && SystemClock.elapsedRealtime() - lastTurn > 1000) {
                turnUp()
                note()
            }
            val gain = Volume.gain(level, shortfallDb) * if (audio.mode in CALLS) DURING_CALL else 1f
            player?.setVolume(gain, gain)
            onLevel(level)
            handler.postDelayed(this, 100)
        }
    }

    private fun turnUp() {
        lastTurn = SystemClock.elapsedRealtime()
        Alarms.of(context).aside("Turning up the alarm volume") { shortfallDb = AlarmVolume.raise(context, this) }
    }

    private fun open() {
        if (player == null || playing != sound) {
            lastTry = SystemClock.elapsedRealtime()
            player?.release()
            playing = sound
            // A sound from the phone may be damaged or gone. An alarm still has to make a noise.
            player = load(sound) ?: load(Sounds.forLoudness(Sounds.AUTO, target))
        }
        note()
    }

    private fun note() {
        trouble = when {
            player == null -> "Its sound could not be played"
            shortfallDb > 0 -> "The phone kept the alarm volume down"
            else -> ""
        }
    }

    private fun load(name: String): MediaPlayer? {
        val player = MediaPlayer()
        return try {
            player.setAudioAttributes(ALARM_SOUND)
            val builtIn = BUILT_IN[name]
            if (builtIn == null) {
                player.setDataSource(PhoneSounds.file(context, name).path)
            } else {
                context.resources.openRawResourceFd(builtIn).use { player.setDataSource(it) }
            }
            player.isLooping = true
            player.setVolume(0f, 0f)
            player.setOnErrorListener { broken, what, extra ->
                Log.e(TAG, "The sound stopped with error $what, $extra")
                broken.release()
                if (this.player === broken) this.player = null
                true
            }
            player.prepare()
            player.start()
            player
        } catch (e: Exception) {
            Log.e(TAG, "Could not play $name", e)
            player.release()
            null
        }
    }

    private fun buzz(loudness: Int): VibrationEffect {
        val strength = 70 + 185 * loudness / 100
        return VibrationEffect.createWaveform(longArrayOf(500, 500), intArrayOf(strength.coerceIn(1, 255), 0), 0)
    }

    private companion object {
        val ALARM_SOUND: AudioAttributes = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ALARM)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()
        val ALARM_VIBRATION: VibrationAttributes =
            VibrationAttributes.createForUsage(VibrationAttributes.USAGE_ALARM)
        val BUILT_IN = mapOf(Sounds.MARIMBA to R.raw.marimba, Sounds.BELL to R.raw.bell, Sounds.HORN to R.raw.horn)
        val CALLS = setOf(AudioManager.MODE_IN_CALL, AudioManager.MODE_IN_COMMUNICATION)

        /** Loud enough to notice, quiet enough to keep talking. */
        const val DURING_CALL = 0.1f
    }
}
