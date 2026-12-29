package app.alarmswitch.core

import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.PriorityQueue

/** How far ahead to look for the next alarm. A little over a year covers any pause. */
private const val HORIZON_DAYS = 400L

/** Alarms from different sets this close together count as one stretch of alarms. */
private val SAME_STRETCH: Duration = Duration.ofHours(2)

/** How many alarms to hand to Android at once, so one failure cannot silence a morning. */
const val ALARMS_AHEAD = 60

/** An alarm missed by up to this much, because the phone was restarting, still rings. */
internal val STILL_WORTH_RINGING: Duration = Duration.ofMinutes(10)

/** Android does not follow every small correction of the clock, so an alarm can come a little early. */
val EARLY: Duration = Duration.ofSeconds(30)

/** An alarm due this recently may still be on its way from Android to the app. */
private val JUST_DUE: Duration = Duration.ofSeconds(2)

/**
 * Alarms that belong together, usually one morning. The big switch, "I'm up" and the
 * widget all act on a stretch, so what they change is always what they show.
 */
data class Stretch(val alarms: List<Occurrence>) {
    init {
        require(alarms.isNotEmpty())
    }

    val first: Occurrence get() = alarms.first()
    val last: Occurrence get() = alarms.last()
    val count: Int = alarms.distinctBy { it.at }.size
    val runs: Set<RunKey> = alarms.mapTo(LinkedHashSet()) { it.run }

    fun after(moment: Instant): Stretch? = keep { it.at > moment }

    fun keep(test: (Occurrence) -> Boolean): Stretch? =
        alarms.filter(test).takeIf { it.isNotEmpty() }?.let(::Stretch)
}

/** Every alarm on the calendar after [after], in order, whether or not it is switched off. */
fun Book.calendar(after: Instant, zone: ZoneId): Sequence<Occurrence> = alarms(after, zone) { true }

/** The alarms that will actually ring after [after], in order. */
fun Book.ringing(after: Instant, zone: ZoneId): Sequence<Occurrence> = alarms(after, zone) { !isOff(it) }

fun Book.isOff(alarm: Occurrence): Boolean = !alarm.again && isOff(alarm.run)

fun Book.isOff(run: RunKey): Boolean =
    pause?.covers(run.date) == true || skips.any { it.run == run }

/**
 * Runs are ruled out by date before any of their alarms are worked out. Looking a year
 * ahead through a long pause then costs a few hundred date checks, not thousands of alarms.
 */
private fun Book.alarms(after: Instant, zone: ZoneId, wanted: (RunKey) -> Boolean): Sequence<Occurrence> {
    // A run that started yesterday can still be going past midnight.
    val from = after.atZone(zone).toLocalDate().minusDays(1)
    val planned = sets.filter { it.enabled }.mapNotNull { set ->
        val slots = set.slots().filter { it.rings }
        if (slots.isEmpty()) return@mapNotNull null
        (0 until HORIZON_DAYS).asSequence()
            .map { from.plusDays(it) }
            .filter { hasRun(set, it) && wanted(RunKey(set.id, it)) }
            .flatMap { runOn(set, slots, it, zone) }
            .filter { it.at > after }
    }
    val once = againOccurrence()?.takeIf { it.at > after }?.let { sequenceOf(it) }
    return merge(planned + listOfNotNull(once))
}

private fun Book.hasRun(set: AlarmSet, date: LocalDate): Boolean =
    set.startsOn(date) || RunKey(set.id, date) in extras

/** One set's alarms for the run that starts on [date]. */
private fun runOn(set: AlarmSet, slots: List<Slot>, date: LocalDate, zone: ZoneId): List<Occurrence> =
    slots
        .map { Occurrence(set, date, it, momentOf(date, set.start + it.minutesIn, zone)) }
        // When the clocks go forward, times in the missing hour land on later ones.
        .sortedWith(compareBy<Occurrence> { it.at }.thenByDescending { it.slot.loudness })
        .distinctBy { it.at }

private fun Book.againOccurrence(): Occurrence? {
    val again = again ?: return null
    val set = set(again.run.setId) ?: return null
    val slot = set.slots().getOrNull(again.slotIndex) ?: set.slots().last()
    return Occurrence(set, again.run.date, slot, Instant.ofEpochMilli(again.atMillis), again = true)
}

private fun merge(sources: List<Sequence<Occurrence>>): Sequence<Occurrence> = sequence {
    class Head(val alarm: Occurrence, val rest: Iterator<Occurrence>)

    val heads = PriorityQueue(
        compareBy<Head> { it.alarm.at }.thenByDescending { it.alarm.slot.loudness },
    )
    sources.map { it.iterator() }.filter { it.hasNext() }.forEach { heads += Head(it.next(), it) }
    while (heads.isNotEmpty()) {
        val head = heads.poll()
        yield(head.alarm)
        if (head.rest.hasNext()) heads += Head(head.rest.next(), head.rest)
    }
}

/** The whole stretch [alarm] belongs to, including alarms that have already gone off. */
fun Book.stretchAround(alarm: Occurrence, zone: ZoneId): Stretch {
    var group = mutableListOf<Occurrence>()
    for (next in calendar(alarm.at.minus(Duration.ofDays(1)), zone)) {
        if (group.isNotEmpty() && !belongs(next, group)) {
            if (group.any { it.at == alarm.at && it.run == alarm.run }) break
            if (next.at > alarm.at) return Stretch(listOf(alarm))
            group = mutableListOf()
        }
        group += next
    }
    return if (group.any { it.at == alarm.at && it.run == alarm.run }) Stretch(group) else Stretch(listOf(alarm))
}

private fun belongs(next: Occurrence, group: List<Occurrence>): Boolean {
    if (group.any { it.run == next.run }) return true
    // Tomorrow's run of the same set is another morning, however close it is.
    if (group.any { it.set.id == next.set.id }) return false
    return Duration.between(group.last().at, next.at) <= SAME_STRETCH
}

enum class Why { ON, SKIPPED, PAUSED, SETS_OFF, EMPTY }

/** What the big switch shows and acts on. */
data class Look(
    val why: Why,
    /** The whole stretch, including alarms that have gone off already this morning. */
    val stretch: Stretch? = null,
    /** What is still to come in it: the alarms that will ring or, when off, would have. */
    val left: Stretch? = null,
    /** When off: the first alarm that rings again without anyone touching the switch. */
    val backOn: Occurrence? = null,
) {
    val on: Boolean get() = why == Why.ON
}

/** The switch answers one question: will the next alarms on my calendar ring? */
fun Book.look(now: Instant, zone: ZoneId): Look {
    if (sets.isEmpty()) return Look(Why.EMPTY)
    val next = calendar(now, zone).firstOrNull() ?: return Look(Why.SETS_OFF)
    val stretch = stretchAround(next, zone)
    val left = stretch.after(now) ?: Stretch(listOf(next))
    left.keep { !isOff(it) }?.let { return Look(Why.ON, stretch, it) }
    val why = if (pause?.covers(left.first.date) == true) Why.PAUSED else Why.SKIPPED
    return Look(why, stretch, left, backOn = ringing(now, zone).firstOrNull())
}

/**
 * What is still to come of a morning that has begun, which means that an alarm of it has gone off.
 * People are half asleep then, so nothing may switch it off without asking.
 */
fun Book.underWay(now: Instant, zone: ZoneId): Stretch? = underWay(look(now, zone), now)

/** Whether alarms of [date] are what is still to come of such a morning. */
fun Book.isUnderWay(date: LocalDate, now: Instant, zone: ZoneId): Boolean =
    underWay(now, zone)?.alarms.orEmpty().any { it.date == date }

internal fun Book.underWay(look: Look, now: Instant): Stretch? =
    look.left.takeIf { look.on && look.stretch!!.alarms.any { it.at <= now && !isOff(it) } }

enum class DayState {
    RINGS,
    /** Alarms are set for this day but switched off. */
    OFF,
    /** No alarms are set for this day. */
    NONE,
    /** Today, after the last alarm. */
    DONE,
}

/** [first] is the alarm that rings first, or would if this day was switched on. */
data class DayLook(val date: LocalDate, val state: DayState, val first: Occurrence? = null, val count: Int = 0)

fun Book.week(now: Instant, zone: ZoneId, days: Int = 7): List<DayLook> {
    val today = now.atZone(zone).toLocalDate()
    return List(days) { day(today.plusDays(it.toLong()), now, zone) }
}

internal fun Book.day(date: LocalDate, now: Instant, zone: ZoneId): DayLook {
    val all = alarmsOn(date, zone)
    if (all.isEmpty()) return DayLook(date, DayState.NONE, borrowed(date, now, zone))
    val coming = all.filter { it.at > now }
    if (coming.isEmpty()) return DayLook(date, DayState.DONE, all.first(), 0)
    val ringing = coming.filterNot(::isOff)
    return if (ringing.isEmpty()) {
        DayLook(date, DayState.OFF, coming.first(), coming.distinctBy { it.at }.size)
    } else {
        DayLook(date, DayState.RINGS, ringing.first(), ringing.distinctBy { it.at }.size)
    }
}

/** The first alarm that a day without any would get from the main set, unless it is too late for that. */
private fun Book.borrowed(date: LocalDate, now: Instant, zone: ZoneId): Occurrence? =
    mainSet()?.let { set -> runOn(set, set.slots().filter { it.rings }, date, zone).firstOrNull { it.at > now } }

internal fun Book.alarmsOn(date: LocalDate, zone: ZoneId): List<Occurrence> =
    sets.filter { it.enabled && hasRun(it, date) }
        .flatMap { set -> runOn(set, set.slots().filter { it.rings }, date, zone) }
        .sortedBy { it.at }

/** What Android has to be told: when to wake the app, and why. */
data class OsPlan(
    val rings: List<Occurrence>,
    /** When the words on the widget next go out of date. */
    val refreshAt: Instant,
    val eveningCheckAt: Instant?,
)

/**
 * [lastRang] is the alarm that rang most recently. Without it, an alarm that fell due while
 * this plan was being made would be replaced before it could ring.
 */
fun Book.osPlan(now: Instant, zone: ZoneId, lastRang: Instant? = null): OsPlan {
    val since = maxOf(now.minus(JUST_DUE), lastRang?.takeIf { it <= now } ?: Instant.MIN)
    val midnight = now.atZone(zone).toLocalDate().plusDays(1).atStartOfDay(zone).toInstant()
    // An alarm that is off passes silently, but the switch moves on to the next stretch.
    // One second late, so that it never gets ahead of an alarm due at the same moment.
    val next = calendar(now, zone).firstOrNull()?.at?.plusSeconds(1)
    return OsPlan(
        rings = ringing(since, zone).distinctBy { it.at }.take(ALARMS_AHEAD).toList(),
        refreshAt = listOfNotNull(midnight, next).min(),
        eveningCheckAt = eveningCheckAt(now, zone),
    )
}

/**
 * When to mention that the next alarms are off, or null if there is nothing to say.
 * Only for a switch-off made hours earlier: someone who did it just now has not forgotten.
 */
fun Book.eveningCheckAt(now: Instant, zone: ZoneId): Instant? {
    if (!settings.eveningCheck) return null
    val look = look(now, zone)
    val first = look.left?.first ?: return null
    val since = when (look.why) {
        Why.SKIPPED -> skips.filter { it.run in look.left.runs }.maxOfOrNull { it.sinceMillis }
        // A date was chosen on purpose, so say nothing.
        Why.PAUSED -> pause?.takeIf { it.backOn == null }?.sinceMillis
        else -> null
    } ?: return null

    val local = first.at.atZone(zone)
    var check = momentOf(local.toLocalDate(), settings.eveningCheckAt, zone)
    if (check >= first.at) check = momentOf(local.toLocalDate().minusDays(1), settings.eveningCheckAt, zone)

    val age = Duration.between(Instant.ofEpochMilli(since), check)
    if (check <= now || age < Duration.ofHours(3)) return null
    // Off until further notice: one reminder on the first evening is enough.
    if (look.why == Why.PAUSED && age > Duration.ofHours(30)) return null
    return check
}

/**
 * The alarm Android was asked to ring at [at], unless it was switched off, is long past or is still
 * to come. That last one happens when the clock is moved: Android lets every alarm go off that it was
 * moved past, and by the time one arrives, its place may have been given to one of tomorrow's.
 */
fun Book.due(at: Instant, now: Instant, zone: ZoneId): Occurrence? {
    if (now > at.plus(STILL_WORTH_RINGING) || now < at.minus(EARLY)) return null
    return ringing(at.minusMillis(1), zone).firstOrNull()?.takeIf { it.at == at }
}

/** An alarm that should have rung between [since] and [now] but is still worth ringing. */
fun Book.missed(since: Instant, now: Instant, zone: ZoneId): Occurrence? {
    val from = maxOf(since, now.minus(STILL_WORTH_RINGING))
    return ringing(from, zone).takeWhile { it.at <= now }.lastOrNull()
}

/** What is left after [current] in its stretch, for the alarm screen. */
fun Book.restAfter(current: Occurrence, zone: ZoneId): Stretch? =
    stretchAround(current, zone).keep { it.at > current.at && !isOff(it) }
