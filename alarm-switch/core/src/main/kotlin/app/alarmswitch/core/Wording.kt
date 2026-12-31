package app.alarmswitch.core

import java.time.DayOfWeek
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlinx.serialization.Serializable

/** Puts times, days and counts into the words shown in the app and on the widget. */
class Wording(
    private val zone: ZoneId,
    private val use24h: Boolean,
    /** How a date further away than a week is written, for example "Mon, Jan 5". */
    datePattern: String = "EEE, MMM d",
) {
    private val date = DateTimeFormatter.ofPattern(datePattern, Locale.ENGLISH)
    private val digits = DateTimeFormatter.ofPattern(if (use24h) "HH:mm" else "h:mm", Locale.ENGLISH)
    private val seconds = DateTimeFormatter.ofPattern(if (use24h) "HH:mm:ss" else "h:mm:ss a", Locale.ENGLISH)

    /** "6:00" or "06:00". */
    fun digits(minute: Int): String = digits.format(LocalTime.of(minute / 60 % 24, minute % 60))

    fun digits(at: Instant): String = digits(minuteOf(at))

    /** "AM", "PM", or nothing on a 24-hour clock. */
    fun half(minute: Int): String = if (use24h) "" else if (minute / 60 % 24 < 12) "AM" else "PM"

    fun half(at: Instant): String = half(minuteOf(at))

    /** "6:00 AM" or "06:00". */
    fun clock(minute: Int): String = "${digits(minute)} ${half(minute)}".trim()

    fun clock(at: Instant): String = clock(minuteOf(at))

    /** "6:00:43 AM", because in the record a few seconds can explain everything. */
    fun second(at: Instant): String = seconds.format(at.atZone(zone))

    /** "6:00 to 8:00 AM", "11:30 PM to 12:30 AM", or one time when both are the same. */
    fun range(from: Int, to: Int): String = when {
        from == to -> clock(from)
        half(from) == half(to) -> "${digits(from)} to ${clock(to)}"
        else -> "${clock(from)} to ${clock(to)}"
    }

    fun range(from: Instant, to: Instant): String = range(minuteOf(from), minuteOf(to))

    /** "Yesterday", "Today", "Tomorrow", "Monday", or "Mon, Jan 5" if it is further away. */
    fun day(on: LocalDate, today: LocalDate): String = when (ChronoUnit.DAYS.between(today, on)) {
        -1L -> "Yesterday"
        0L -> "Today"
        1L -> "Tomorrow"
        in 2L..6L -> on.dayOfWeek.getDisplayName(TextStyle.FULL, Locale.ENGLISH)
        else -> date.format(on)
    }

    fun day(at: Instant, now: Instant): String = day(at.atZone(zone).toLocalDate(), now.atZone(zone).toLocalDate())

    /** [day] in the middle of a sentence: "today", "tomorrow", "Monday". */
    fun dayInSentence(at: Instant, now: Instant): String = midSentence(day(at, now))

    fun dayInSentence(on: LocalDate, today: LocalDate): String = midSentence(day(on, today))

    private fun midSentence(day: String) = if (day == "Today" || day == "Tomorrow") day.lowercase() else day

    /** "today", "on Monday" */
    fun onDay(at: Instant, now: Instant): String {
        val day = dayInSentence(at, now)
        return if (day == "today" || day == "tomorrow") day else "on $day"
    }

    /** "today at 6:00 AM", "on Monday at 6:00 AM" */
    fun moment(at: Instant, now: Instant): String = "${onDay(at, now)} at ${clock(at)}"

    fun shortDay(on: LocalDate): String = on.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.ENGLISH)

    fun fullDay(on: LocalDate): String = on.dayOfWeek.getDisplayName(TextStyle.FULL, Locale.ENGLISH)

    /** "today", "Fri" or, more than six days away, "Jan 2". */
    fun brief(at: Instant, now: Instant): String {
        val on = at.atZone(zone).toLocalDate()
        return when (ChronoUnit.DAYS.between(now.atZone(zone).toLocalDate(), on)) {
            0L -> "today"
            in 1L..6L -> shortDay(on)
            else -> on.month.getDisplayName(TextStyle.SHORT, Locale.ENGLISH) + " ${on.dayOfMonth}"
        }
    }

    /** "7 h 42 min", "5 min", "3 days 4 h". */
    fun span(from: Instant, to: Instant): String {
        // Round up, so an alarm 90 seconds away is "2 min" and never "0 min".
        val minutes = (Duration.between(from, to).seconds + 59).coerceAtLeast(60) / 60
        val days = minutes / MINUTES_PER_DAY
        val hours = minutes / 60 % 24
        return when {
            days > 0 && hours > 0 -> "${plural(days, "day")} $hours h"
            days > 0 -> plural(days, "day")
            hours > 0 && minutes % 60 > 0 -> "$hours h ${minutes % 60} min"
            hours > 0 -> "$hours h"
            else -> "$minutes min"
        }
    }

    /** "43 s", "2 min 5 s", "10 min". */
    fun length(time: Duration): String {
        val seconds = time.seconds.coerceAtLeast(1)
        return listOf(seconds / 60 to "min", seconds % 60 to "s").filter { it.first > 0 }.joinToString(" ") { "${it.first} ${it.second}" }
    }

    fun alarms(count: Int): String = plural(count.toLong(), "alarm")

    private fun plural(count: Long, thing: String) = if (count == 1L) "1 $thing" else "$count ${thing}s"

    /** "the other 24", or "the last one". */
    fun others(rest: Stretch): String = if (rest.count == 1) "the last one" else "the other ${rest.count}"

    /** "all 25", or "the 6:00 AM alarm". */
    fun all(stretch: Stretch): String = if (stretch.count == 1) "the ${clock(stretch.first.at)} alarm" else "all ${stretch.count}"

    /** "24 more are set until 8:00 AM." */
    fun more(rest: Stretch): String =
        (if (rest.count == 1) "One more is set, at " else "${rest.count} more are set until ") + "${clock(rest.last.at)}."

    /** What comes after "I'm up" and a few quiet minutes. The [last] alarm has nothing left to ask about. */
    fun afterUp(last: Boolean): String =
        if (last) "Then it rings one last time." else "Then it rings once more and asks if you're really up."

    /** "They ring from 6:05 to 8:00 AM." */
    fun times(rest: Stretch): String =
        (if (rest.count == 1) "It rings at " else "They ring from ") + "${range(rest.first.at, rest.last.at)}."

    fun gap(minutes: Int): String = if (minutes == 1) "every minute" else "every $minutes min"

    /** "Weekdays", "Every day", "Mon, Wed, Fri" or, for a set that rings once, "Once, tomorrow". */
    fun days(set: AlarmSet, now: Instant): String {
        if (!set.repeats) {
            val on = set.onceOn ?: return "Once"
            return "Once, ${dayInSentence(on, now.atZone(zone).toLocalDate())}"
        }
        return when (set.days) {
            DayOfWeek.entries.toSet() -> "Every day"
            WEEKDAYS -> "Weekdays"
            WEEKENDS -> "Weekends"
            else -> set.days.sorted().joinToString(", ") { it.getDisplayName(TextStyle.SHORT, Locale.ENGLISH) }
        }
    }

    internal fun minuteOf(at: Instant): Int = at.atZone(zone).run { hour * 60 + minute }

    companion object {
        val WEEKENDS: Set<DayOfWeek> = setOf(DayOfWeek.SATURDAY, DayOfWeek.SUNDAY)
        val WEEKDAYS: Set<DayOfWeek> = DayOfWeek.entries.toSet() - WEEKENDS
    }
}

/** One alarm, for a picture of all of them: at which minute of the day it rings, and how loud. */
@Serializable
data class Step(val minute: Int, val loudness: Int, val state: State) {
    enum class State { RINGS, OFF, PASSED }
}

/** What is shown next to the switch, the same in the app and on the widget. */
@Serializable
data class Face(
    val why: Why,
    /** "Tomorrow" */
    val day: String,
    /** "6:00" */
    val digits: String,
    /** "AM", or empty on a 24-hour clock */
    val half: String,
    /** "to 8:00 AM" or, for a single alarm, empty */
    val until: String,
    /** "25 alarms" or, once some have gone off, "16 left" */
    val count: String,
    /** When on: how long until the next one, such as "8 h 50 min" */
    val wait: String,
    /** When off: what happens next, such as "Back on Friday at 6:00 AM" */
    val back: String,
    /** The same in as few words as possible: "Back Fri", or empty */
    val backShort: String,
    val steps: List<Step>,
    /** Whether one of these alarms has gone off already and the rest are still to come. */
    val begun: Boolean = false,
    /** "6:00 AM", when they begin on other days, if they begin at another time on this one. */
    val usual: String = "",
    /** After "I'm up": the next one asks whether that is true. */
    val asks: Boolean = false,
    /** The first one is near, so people are asleep. Nothing is switched off without asking then. */
    val soon: Boolean = false,
) {
    val on: Boolean get() = why == Why.ON

    /** "tomorrow" or "Monday", for the middle of a sentence. */
    val dayInSentence: String get() = if (day == "Today" || day == "Tomorrow") day.lowercase() else day

    /** What the switch is for, read aloud by screen readers. */
    val spoken: String get() = if (why == Why.SETS_OFF) "All alarms" else "Alarms for $dayInSentence"

    /** The two lines on the one-row widget: "6:00 to 8:00 AM" over "Tomorrow, 25 alarms". */
    val headline: String
        get() = when (why) {
            Why.ON -> if (until.isEmpty()) "$digits $half".trim() else untilFrom()
            Why.SKIPPED -> "Off $dayInSentence"
            Why.PAUSED -> "Alarms off"
            Why.SETS_OFF, Why.EMPTY -> day
        }

    val detail: String
        get() = when (why) {
            Why.ON -> if (asks) "Asks if you're up" else "$day, $count"
            // The headline has already said "off".
            Why.PAUSED -> back.removePrefix("Off ").replaceFirstChar { it.uppercase() }
            else -> back
        }

    // "6:00 to 8:00 AM" says AM once, but "11:30 PM to 12:30 AM" needs both.
    private fun untilFrom() = if (half.isEmpty() || until.endsWith(half)) "$digits $until" else "$digits $half $until"
}

fun Book.face(now: Instant, zone: ZoneId, words: Wording): Face {
    val look = look(now, zone)
    val left = look.left ?: return Face(
        why = look.why,
        day = if (look.why == Why.EMPTY) "No alarms yet" else "All sets are off",
        digits = "", half = "", until = "", count = "", wait = "",
        back = if (look.why == Why.EMPTY) "Tap to set them up" else "Switch on to use them all",
        backShort = "",
        steps = emptyList(),
    )
    val first = left.first.at
    val last = left.last.at
    return Face(
        why = look.why,
        day = words.day(first, now),
        digits = words.digits(first),
        half = words.half(first),
        until = if (left.count > 1) "to ${words.clock(last)}" else "",
        count = if (left.count < look.stretch!!.count) "${left.count} left" else words.alarms(left.count),
        wait = if (look.on) words.span(now, first) else "",
        back = when {
            look.on -> ""
            look.backOn != null -> "Back ${words.moment(look.backOn.at, now)}"
            look.why == Why.PAUSED -> "Off until you switch them on"
            else -> "Nothing else is set after this"
        },
        backShort = look.backOn?.takeUnless { look.on }?.let { "Back ${words.brief(it.at, now)}" }.orEmpty(),
        steps = look.stretch.alarms.distinctBy { it.at }.map {
            Step(
                words.minuteOf(it.at),
                it.slot.loudness,
                when {
                    it.at <= now -> Step.State.PASSED
                    isOff(it) -> Step.State.OFF
                    else -> Step.State.RINGS
                },
            )
        },
        begun = underWay(look, now) != null,
        asks = look.on && left.count > 1 && asks(left.first),
        soon = soon(look, now) != null,
        usual = left.runs.takeIf { runs -> moves.any { it.run in runs } }
            ?.mapNotNull { run -> set(run.setId)?.on(run.date, zone)?.firstOrNull()?.at }
            ?.minOrNull()?.takeIf { it != first }?.let(words::clock).orEmpty(),
    )
}
