package app.alarmswitch.core

import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.serialization.SerializationException
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

/** Where somebody touched something. */
@Serializable
enum class Where(val words: String) {
    ALARM_SCREEN("on the alarm screen"),
    NOTIFICATION("in the notification"),
    WIDGET("on the widget"),
    TILE("in Quick Settings"),
    APP("in the app"),
}

/** Something that happened to the alarms. [first], [last] and [count] say to which ones. */
@Serializable
data class Event(
    val at: Long,
    val what: What,
    val first: Long = 0,
    val last: Long = first,
    /** Zero means all of them, for good or until [last]. */
    val count: Int = 0,
    val where: Where? = null,
    val note: String = "",
) {
    @Serializable
    enum class What {
        RANG, STOPPED, UNANSWERED, SWITCHED_OFF, SWITCHED_ON, CHANGED, SILENT, RESTARTED, UPDATED,

        /** The app crashed, was stopped from outside, or could not do something but went on. */
        CRASHED, ENDED, FAILED,
    }

    val moment: Instant get() = Instant.ofEpochMilli(at)
    val from: Instant get() = Instant.ofEpochMilli(first)
    val to: Instant get() = Instant.ofEpochMilli(last)

    companion object {
        fun of(at: Instant, what: What, alarms: List<Occurrence>, where: Where? = null, note: String = ""): Event {
            val times = alarms.map { it.at.toEpochMilli() }.distinct()
            return Event(at.toEpochMilli(), what, times.min(), times.max(), times.size, where, note)
        }
    }
}

/**
 * What the app remembers about the last weeks, oldest first. A morning that stayed quiet can be
 * explained with it, which nobody can do from memory.
 */
object Record {
    /** Two weeks of 25 alarms a morning, each of them stopped. */
    private const val MOST = 800
    private val KEPT: Duration = Duration.ofDays(30)
    private val json = Json { ignoreUnknownKeys = true }
    private val events = ListSerializer(Event.serializer())

    fun List<Event>.with(event: Event): List<Event> {
        val oldest = event.moment.minus(KEPT).toEpochMilli()
        // Some things are only found out about later, such as a crash.
        return (filter { it.at >= oldest } + event).sortedBy { it.at }.takeLast(MOST)
    }

    fun write(record: List<Event>): String = json.encodeToString(events, record)

    /** Null when there is no record yet, or the text is damaged. */
    fun read(text: String?): List<Event>? = try {
        text?.let { json.decodeFromString(events, it) }
    } catch (_: SerializationException) {
        null
    } catch (_: IllegalArgumentException) {
        null
    }
}

/** An alarm that Android has not delivered this long after its time is not coming any more. */
private val NOT_COMING: Duration = Duration.ofMinutes(1)

/** Up to when it is certain which alarms have rung. */
fun certainUntil(now: Instant): Instant = now.minus(NOT_COMING)

/** The alarms after [since] that were on when their time came, but are not among the ones that [rang]. */
fun Book.silent(since: Instant, now: Instant, zone: ZoneId, rang: Set<Long>): List<Occurrence> =
    calendar(since, zone).takeWhile { it.at <= certainUntil(now) }
        .filter { wasOn(it) && it.at.toEpochMilli() !in rang }.toList()

/** Whether [alarm] was still on at its time. It may have been switched off after that. */
private fun Book.wasOn(alarm: Occurrence): Boolean {
    val at = alarm.at.toEpochMilli()
    return alarm.again ||
        (pause == null || !pause.covers(alarm.date) || pause.sinceMillis > at) &&
        skips.none { it.run == alarm.run && it.sinceMillis <= at }
}

/** What turning this book into [after] did to the alarms ahead, or null if they ring as before. */
fun Book.difference(after: Book, now: Instant, zone: ZoneId, where: Where?): Event? {
    val old = ahead(now, zone)
    val new = after.ahead(now, zone)
    // Each list ends somewhere. Past the end of the shorter one there is nothing to compare.
    val end = listOf(old, new).filter { it.size == ALARMS_AHEAD }.minOfOrNull { it.last().at } ?: Instant.MAX
    val gone = old.filter { alarm -> alarm.at <= end && new.none { it.at == alarm.at } }
    val back = new.filter { alarm -> alarm.at <= end && old.none { it.at == alarm.at } }
    val at = now.toEpochMilli()
    return when {
        after.sets.map(AlarmSet::times) != sets.map(AlarmSet::times) -> Event(at, Event.What.CHANGED, where = where)
        after.pause != null && after.pause != pause -> after.pause.event(zone, where)
        pause != null && after.pause == null && back.isNotEmpty() -> Event(at, Event.What.SWITCHED_ON, where = where)
        gone.isNotEmpty() -> Event.of(now, Event.What.SWITCHED_OFF, gone, where)
        back.isNotEmpty() -> Event.of(now, Event.What.SWITCHED_ON, back, where)
        else -> null
    }
}

private fun Book.ahead(now: Instant, zone: ZoneId) =
    ringing(now, zone).filterNot { it.again }.distinctBy { it.at }.take(ALARMS_AHEAD).toList()

/** What a set rings, whether or not it is on. */
private fun AlarmSet.times() = listOf(id, start, end, every, days, leftOut)

private fun Pause.event(zone: ZoneId, where: Where? = null) = Event(
    sinceMillis, Event.What.SWITCHED_OFF, last = backOn?.let { momentOf(it, 0, zone).toEpochMilli() } ?: 0, where = where,
)

/**
 * What version 1.0, which kept no record, still knew: the alarm that rang last, and when something
 * switched alarms off. Nothing older than two days, because it forgot such things after that.
 */
fun Book.recall(lastRang: Instant?, now: Instant, zone: ZoneId): List<Event> {
    val oldest = now.atZone(zone).toLocalDate().minusDays(2)
    val known = lastRang?.takeIf { it <= now && it.atZone(zone).toLocalDate() >= oldest }
    val off = skips.mapNotNull { skip ->
        val since = Instant.ofEpochMilli(skip.sinceMillis)
        val alarms = alarmsOn(skip.run.date, zone).filter { it.run == skip.run && it.at > since }
        if (alarms.isEmpty()) null else Event.of(since, Event.What.SWITCHED_OFF, alarms)
    }
    if (known == null) return (off + listOfNotNull(pause?.event(zone))).sortedBy { it.at }
    val rang = Event(known.toEpochMilli(), Event.What.RANG, known.toEpochMilli(), count = 1, note = "Version 1.0 remembered only the last one that rang")
    // The rest of that one morning. Whether later ones were on is not certain.
    val silent = silent(known, now, zone, emptySet()).filter { it.date == known.atZone(zone).toLocalDate() }
    val quiet = if (silent.isEmpty()) null else Event.of(silent.last().at, Event.What.SILENT, silent)
    return (listOfNotNull(rang, quiet, pause?.event(zone)) + off).sortedBy { it.at }
}

/** One line of the record. [time] is empty when it is said in the text. */
data class Line(val time: String, val text: String, val bad: Boolean = false)

/** One day of the record, in the order things happened. */
data class RecordedDay(val date: LocalDate, val events: List<Event>)

/** The record by day, the newest first. */
fun List<Event>.days(zone: ZoneId): List<RecordedDay> = groupBy { it.moment.atZone(zone).toLocalDate() }
    .map { (date, events) -> RecordedDay(date, events) }.sortedByDescending { it.date }

/** The day in words. How an alarm ended is said on the same line as that it rang. */
fun RecordedDay.lines(words: Wording): List<Line> = events.mapIndexedNotNull { i, event ->
    when (event.what) {
        Event.What.RANG -> {
            val end = events.drop(i + 1).firstOrNull { it.what in ENDS }
            Line(words.clock(event.from), listOf(rang(event, end, words), event.note, end?.takeIf { it.what != Event.What.RANG }?.note.orEmpty()).sentences())
        }
        Event.What.STOPPED, Event.What.UNANSWERED -> null
        else -> Line(words.second(event.moment), listOf(words.sentence(event), event.note).sentences(), event.what in BAD)
    }
}

private val BAD = setOf(Event.What.SILENT, Event.What.CRASHED, Event.What.ENDED, Event.What.FAILED)

private val ENDS = setOf(Event.What.RANG, Event.What.STOPPED, Event.What.UNANSWERED)

private fun rang(event: Event, end: Event?, words: Wording): String {
    val late = Duration.between(event.from, event.moment)
    val rang = if (late > Duration.ofSeconds(20)) "Rang ${words.length(late)} late" else "Rang"
    return when (end?.what) {
        Event.What.STOPPED -> "$rang for ${words.length(Duration.between(event.moment, end.moment))}, stopped${place(end)}"
        Event.What.UNANSWERED -> "$rang for ${words.length(Duration.between(event.moment, end.moment))}, nobody stopped it"
        // The same one again: the app crashed, and Android brought it back.
        Event.What.RANG -> if (end.first == event.first) rang else "$rang until the next one, nobody stopped it"
        else -> rang
    }
}

private fun List<String>.sentences() = filter { it.isNotEmpty() }.joinToString(" ") { "$it." }

private fun place(event: Event) = event.where?.let { " ${it.words}" }.orEmpty()

/** What happened, without the time. */
private fun Wording.sentence(event: Event): String = when (event.what) {
    Event.What.SWITCHED_OFF -> "${amount(event)} switched off${place(event)}${which(event)}"
    Event.What.SWITCHED_ON -> "${amount(event)} switched on${place(event)}${which(event)}"
    Event.What.SILENT -> "${amount(event)} did not ring${which(event)}"
    Event.What.CHANGED -> "Alarm times changed${place(event)}"
    Event.What.RESTARTED -> "The phone restarted"
    Event.What.UPDATED -> "The app updated itself"
    Event.What.CRASHED -> "The app crashed"
    Event.What.ENDED -> "The app was stopped"
    Event.What.FAILED -> "Something in the app failed"
    Event.What.RANG, Event.What.STOPPED, Event.What.UNANSWERED -> ""
}

private fun Wording.amount(event: Event) = if (event.count == 0) "All alarms" else alarms(event.count)

/** ": 6:05 to 8:00 AM", with the day if that is not the day it happened. */
private fun Wording.which(event: Event): String {
    if (event.count == 0) return if (event.last > event.at) " until ${dayInSentence(event.to, event.moment)}" else ""
    val day = dayInSentence(event.from, event.moment)
    return ": ${if (day == "today") "" else "$day, "}${range(event.from, event.to)}"
}

/** The last day on which alarms rang or should have, and in a few words what became of them. */
data class Morning(val date: LocalDate, val text: String, val bad: Boolean)

fun List<Event>.lastMorning(words: Wording, zone: ZoneId): Morning? {
    val day = days(zone).firstOrNull { day -> day.events.any { it.what == Event.What.RANG || it.what == Event.What.SILENT } } ?: return null
    val rang = day.events.filter { it.what == Event.What.RANG }.distinctBy { it.first }
    val counted = when {
        rang.isEmpty() -> "No alarm rang."
        rang.size == 1 -> "The ${words.clock(rang.single().from)} alarm rang."
        else -> "${rang.size} alarms rang, ${words.range(rang.first().from, rang.last().from)}."
    }
    // Switching off tomorrow in the evening belongs to another morning.
    val rest = day.events.filter { it.count > 0 && it.from.atZone(zone).toLocalDate() == day.date }.mapNotNull {
        val others = if (it.count == 1) "The ${words.clock(it.from)} one" else "${it.count}, ${words.range(it.from, it.to)},"
        val were = if (it.count == 1) "was" else "were"
        when (it.what) {
            Event.What.SWITCHED_OFF -> "$others $were switched off at ${words.second(it.moment)}${place(it)}."
            Event.What.SILENT -> "$others did not ring."
            else -> null
        }
    }
    return Morning(day.date, (listOf(counted) + rest).joinToString(" "), day.events.any { it.what == Event.What.SILENT })
}
