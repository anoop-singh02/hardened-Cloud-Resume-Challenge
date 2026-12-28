package app.alarmswitch.core

import kotlin.math.pow

/** The three ready-made volume plans, as percent of the phone's loudest alarm volume. */
enum class Loudness(val first: Int, val last: Int) {
    SOFT(15, 40),
    RISING(20, 100),
    LOUD(85, 100);

    companion object {
        fun matching(set: AlarmSet): Loudness? =
            entries.firstOrNull { it.first == set.firstLoudness && it.last == set.lastLoudness }
    }
}

object Sounds {
    /** Gentle while the alarm is quiet, harder to sleep through once it is loud. */
    const val AUTO = "auto"
    const val MARIMBA = "marimba"
    const val BELL = "bell"
    const val HORN = "horn"

    val builtIn = listOf(MARIMBA, BELL, HORN)

    /** The sound one alarm plays: [AUTO] picks by how loud that alarm is. */
    fun forLoudness(sound: String, loudness: Int): String = when {
        sound != AUTO -> sound
        loudness < 50 -> MARIMBA
        loudness < 80 -> BELL
        else -> HORN
    }
}

object Volume {
    /** How far below full volume 1% sits. Android's own alarm slider spans about 30 dB. */
    private const val RANGE_DB = 32.0

    /** Where a fade starts, so the first second is quiet but not silent. */
    const val FADE_FROM = 5f

    /**
     * Player gain for a loudness percent. Ears hear in decibels, so equal steps in
     * percent have to be equal steps in dB, not in amplitude.
     *
     * [shortfallDb] is how far the phone's own alarm volume sits below its maximum. It is
     * made up for as far as possible, so a slider left low does not make every alarm quiet.
     */
    fun gain(percent: Float, shortfallDb: Float = 0f): Float {
        if (percent <= 0f) return 0f
        val db = -RANGE_DB * (1 - percent.coerceAtMost(100f) / 100.0) + shortfallDb
        return 10.0.pow(db.coerceAtMost(0.0) / 20.0).toFloat()
    }

    /**
     * Loudness percent [elapsedMillis] into an alarm that fades in to [target]. [startAt] is
     * where the alarm before it had got to, if that one is still ringing.
     */
    fun fade(elapsedMillis: Long, fadeInSeconds: Int, target: Int, startAt: Float = FADE_FROM): Float {
        val full = target.toFloat()
        if (fadeInSeconds <= 0) return full
        val from = minOf(startAt, full)
        val progress = (elapsedMillis / (fadeInSeconds * 1000f)).coerceIn(0f, 1f)
        return from + (full - from) * progress
    }
}
