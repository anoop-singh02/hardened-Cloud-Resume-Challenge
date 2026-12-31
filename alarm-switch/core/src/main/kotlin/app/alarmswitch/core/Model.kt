package app.alarmswitch.core

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder

const val MINUTES_PER_DAY = 24 * 60

/**
 * A run of alarms: from a start time to an end time with a fixed gap, such as
 * 6:00 to 8:00 every 5 minutes. A run whose start and end match is one alarm.
 */
@Serializable
data class AlarmSet(
    val id: Int,
    val name: String = "",
    val enabled: Boolean = true,
    /** Minutes after midnight, 0..1439. */
    val start: Int,
    /** Minutes after midnight. Earlier than [start] means the run ends the next day. */
    val end: Int,
    /** Minutes between alarms. */
    val every: Int = 5,
    /** Days the run starts on. Empty means it rings once, on [onceOn]. */
    val days: Set<DayOfWeek> = emptySet(),
    @Serializable(with = LocalDateSerializer::class)
    val onceOn: LocalDate? = null,
    /** Clock times inside the run, in minutes after midnight, that stay silent. */
    val leftOut: Set<Int> = emptySet(),
    /** Percent of the phone's loudest alarm volume for the first and last alarm. */
    val firstLoudness: Int = Loudness.RISING.first,
    val lastLoudness: Int = Loudness.RISING.last,
    /** Each alarm climbs to its own loudness over this many seconds. */
    val fadeInSeconds: Int = 20,
    /** One of [Sounds], or the name of a file the app copied from the phone. */
    val sound: String = Sounds.AUTO,
    /** What to call a sound that came from the phone. */
    val soundTitle: String = "",
    val vibrate: Boolean = true,
    /** An alarm nobody answers gives up after this long, or when the next one starts. */
    val ringMinutes: Int = 10,
) {
    val repeats: Boolean get() = days.isNotEmpty()

    /** Every clock time in the run, including the ones left out. */
    fun slots(): List<Slot> {
        val step = every.coerceAtLeast(1)
        val count = Math.floorMod(end - start, MINUTES_PER_DAY) / step + 1
        return List(count) { i ->
            val minute = Math.floorMod(start + i * step, MINUTES_PER_DAY)
            Slot(
                index = i,
                minutesIn = i * step,
                minute = minute,
                loudness = loudnessAt(i, count),
                rings = minute !in leftOut,
            )
        }
    }

    private fun loudnessAt(index: Int, count: Int): Int {
        if (count == 1) return lastLoudness
        val span = (lastLoudness - firstLoudness).toDouble()
        return Math.round(firstLoudness + span * index / (count - 1)).toInt().coerceIn(0, 100)
    }

    fun startsOn(date: LocalDate): Boolean =
        if (repeats) date.dayOfWeek in days else date == onceOn

    /** Minutes from the first alarm to the end of the run. */
    internal val length: Int get() = Math.floorMod(end - start, MINUTES_PER_DAY)

    /** Moves the first alarm to [minute]. The last one moves along only if it would end up behind it. */
    fun startingAt(minute: Int): AlarmSet {
        val moved = copy(start = minute)
        return if (moved.length <= LONGEST_RUN) moved else moved.copy(end = (minute + length) % MINUTES_PER_DAY)
    }

    /** Moves the last alarm to [minute]. The first one moves along only if it would end up after it. */
    fun endingAt(minute: Int): AlarmSet {
        val moved = copy(end = minute)
        return if (moved.length <= LONGEST_RUN) moved else moved.copy(start = Math.floorMod(minute - length, MINUTES_PER_DAY))
    }
}

/** A run longer than this is a slip, such as 8:00 to 6:00 when 6:00 to 8:00 was meant. */
private const val LONGEST_RUN = MINUTES_PER_DAY / 2

/** One clock time in a run. */
data class Slot(
    val index: Int,
    val minutesIn: Int,
    val minute: Int,
    val loudness: Int,
    val rings: Boolean,
)

/** One set on one date. Skipping "tomorrow" means skipping these. */
@Serializable
data class RunKey(
    val setId: Int,
    /** The date the run starts, even when it crosses midnight. */
    @Serializable(with = LocalDateSerializer::class)
    val date: LocalDate,
)

/** A run that was switched off for one date only. */
@Serializable
data class Skip(val run: RunKey, val sinceMillis: Long)

/**
 * Another time for the first alarm of a run, on its date only. What was due until [sinceMillis] stays as it
 * was, so a run that has been moved twice has two of these.
 */
@Serializable
data class Move(
    val run: RunKey,
    /** Minutes after the midnight that its date begins with. That can be on the day before or after. */
    val start: Int,
    val sinceMillis: Long,
)

/** Everything off, until [backOn] or, when that is null, until it is switched on by hand. */
@Serializable
data class Pause(
    val sinceMillis: Long,
    @Serializable(with = LocalDateSerializer::class)
    val backOn: LocalDate? = null,
) {
    fun covers(date: LocalDate): Boolean = backOn == null || date < backOn
}

/**
 * Somebody said "I'm up" at [sinceMillis]. People say that half asleep, or touch it by accident, so nothing is
 * switched off for it. It is only quiet until [untilMillis], when an alarm [asks] whether it is true.
 */
@Serializable
data class Up(val sinceMillis: Long, val untilMillis: Long, val asks: Boolean = true) {
    val until: Instant get() = Instant.ofEpochMilli(untilMillis)

    /** Never for longer than [QUIET], whatever the times are. */
    fun quiets(at: Instant): Boolean = at.toEpochMilli() in sinceMillis + 1..<minOf(untilMillis, sinceMillis + QUIET.toMillis())
}

/** "Ring again in 5 minutes", for alarms with nothing left behind them. */
@Serializable
data class Again(val run: RunKey, val slotIndex: Int, val atMillis: Long)

/** What the big switch does when it is turned off. */
@Serializable
enum class OffMeans { NEXT_ONLY, UNTIL_SWITCHED_ON }

@Serializable
data class Settings(
    val offMeans: OffMeans = OffMeans.NEXT_ONLY,
    /** Say so in the evening if tomorrow's alarms were switched off earlier and may be forgotten. */
    val eveningCheck: Boolean = true,
    val eveningCheckAt: Int = 21 * 60,
    val colour: Colour = Colour.SUNRISE,
)

/** Everything the app remembers. */
@Serializable
data class Book(
    val sets: List<AlarmSet> = emptyList(),
    val skips: List<Skip> = emptyList(),
    /** In the order they were made. */
    val moves: List<Move> = emptyList(),
    /** Dates a set also rings on, outside its usual days. */
    val extras: Set<RunKey> = emptySet(),
    val pause: Pause? = null,
    val again: Again? = null,
    val up: Up? = null,
    val settings: Settings = Settings(),
    val nextId: Int = 1,
) {
    fun set(id: Int): AlarmSet? = sets.firstOrNull { it.id == id }
}

/** One alarm at one moment. */
data class Occurrence(
    val set: AlarmSet,
    val date: LocalDate,
    val slot: Slot,
    val at: Instant,
    val again: Boolean = false,
) {
    val run: RunKey get() = RunKey(set.id, date)
}

/** Turns a date and a clock time into a moment, by the wall clock of [zone]. */
fun momentOf(date: LocalDate, minutesAfterMidnight: Int, zone: ZoneId): Instant {
    val day = date.plusDays(Math.floorDiv(minutesAfterMidnight, MINUTES_PER_DAY).toLong())
    val minute = Math.floorMod(minutesAfterMidnight, MINUTES_PER_DAY)
    return ZonedDateTime.of(day, LocalTime.of(minute / 60, minute % 60), zone).toInstant()
}

object LocalDateSerializer : KSerializer<LocalDate> {
    override val descriptor = PrimitiveSerialDescriptor("LocalDate", PrimitiveKind.STRING)
    override fun serialize(encoder: Encoder, value: LocalDate) = encoder.encodeString(value.toString())
    override fun deserialize(decoder: Decoder): LocalDate = LocalDate.parse(decoder.decodeString())
}
