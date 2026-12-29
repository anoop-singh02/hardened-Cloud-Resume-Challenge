package app.alarmswitch.core

import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** Turns off the alarms the switch is showing, for as long as the settings say. */
fun Book.switchOff(now: Instant, zone: ZoneId): Book {
    val look = look(now, zone)
    val left = look.left
    if (!look.on || left == null) return this
    return when (settings.offMeans) {
        OffMeans.NEXT_ONLY -> skip(left.runs, now)
        OffMeans.UNTIL_SWITCHED_ON -> pauseUntil(null, now)
    }
}

/** Makes sure the next alarms on the calendar ring, whatever had switched them off. */
fun Book.switchOn(now: Instant, zone: ZoneId): Book {
    val anyAhead = calendar(now, zone).any()
    val ready = if (anyAhead) this else copy(sets = sets.map { it.copy(enabled = true).armed(now, zone) })
    val open = ready.copy(pause = null)
    val next = open.calendar(now, zone).firstOrNull() ?: return open
    val runs = open.stretchAround(next, zone).after(now)?.runs.orEmpty()
    return open.copy(skips = open.skips.filterNot { it.run in runs })
}

/** Everything off until [backOn] or, when null, until it is switched on by hand. */
fun Book.pauseUntil(backOn: LocalDate?, now: Instant): Book =
    copy(pause = Pause(now.toEpochMilli(), backOn), again = null)

/** Changes a switch-off that covers only the next stretch into one that lasts. */
fun Book.keepOff(now: Instant): Book = pauseUntil(null, now)

/** "I'm up": cancels what is left of the stretch [current] belongs to, and nothing after it. */
fun Book.finish(current: Occurrence, zone: ZoneId, now: Instant): Book {
    val rest = restAfter(current, zone)?.after(minOf(now, current.at)) ?: return copy(again = null)
    return skip(rest.runs, now)
}

/**
 * "I'm up", pressed while this morning's alarms are going on. It only ever reaches alarms in a
 * stretch that has already started, so it can never cancel tomorrow by mistake.
 */
fun Book.finish(now: Instant, zone: ZoneId): Book {
    val latest = look(now, zone).stretch?.alarms?.lastOrNull { it.at <= now } ?: return copy(again = null)
    return finish(latest, zone, now)
}

/** Rings [current] once more after [minutes]. */
fun Book.ringAgain(current: Occurrence, minutes: Int, now: Instant): Book =
    copy(again = Again(current.run, current.slot.index, now.plus(Duration.ofMinutes(minutes.toLong())).toEpochMilli()))

/** The loudest alarm there is, once, at [at], to hear whether it will do. It rings even if everything is off. */
fun Book.testAlarm(at: Instant, zone: ZoneId): Book {
    val set = mainSet() ?: sets.firstOrNull() ?: return this
    val loudest = set.slots().maxBy { it.loudness }
    return copy(again = Again(RunKey(set.id, at.atZone(zone).toLocalDate()), loudest.index, at.toEpochMilli()))
}

private fun Book.skip(runs: Collection<RunKey>, now: Instant): Book {
    val known = skips.mapTo(HashSet()) { it.run }
    return copy(
        skips = skips + runs.filterNot { it in known }.map { Skip(it, now.toEpochMilli()) },
        again = null,
    )
}

/**
 * A tap on one day of the week strip. A day that rings goes quiet, a quiet one rings
 * again, and a day with no alarms gets the main set's alarms for that date only.
 */
fun Book.toggleDay(date: LocalDate, now: Instant, zone: ZoneId): Book {
    val alarms = alarmsOn(date, zone).filter { it.at > now }
    val runs = alarms.mapTo(LinkedHashSet()) { it.run }
    return when (day(date, now, zone).state) {
        DayState.DONE -> this
        DayState.NONE -> {
            val first = day(date, now, zone).first ?: return this
            backBy(date).copy(extras = extras + first.run)
        }
        DayState.OFF -> backBy(date).copy(skips = skips.filterNot { it.run in runs })
        DayState.RINGS -> {
            val ringing = alarms.filterNot(::isOff).mapTo(LinkedHashSet()) { it.run }
            val added = ringing.filterTo(HashSet()) { set(it.setId)?.startsOn(date) == false }
            copy(extras = extras - added).skip(ringing - added, now)
        }
    }
}

/** Like [toggleDay], for a tap that says which way to go. */
fun Book.switchDay(date: LocalDate, on: Boolean, now: Instant, zone: ZoneId): Book {
    val rings = day(date, now, zone).state == DayState.RINGS
    // The home screen may still show a day that is over.
    return if (rings == on || date < now.atZone(zone).toLocalDate()) this else toggleDay(date, now, zone)
}

/** If everything is paused past [date], brings it all back from that date. */
private fun Book.backBy(date: LocalDate): Book =
    if (pause?.covers(date) == true) copy(pause = pause.copy(backOn = date)) else this

/** The set a day borrows its alarms from when it has none of its own. */
fun Book.mainSet(): AlarmSet? =
    sets.firstOrNull { it.enabled && it.repeats } ?: sets.firstOrNull { it.enabled }

fun Book.setEnabled(id: Int, enabled: Boolean, now: Instant, zone: ZoneId): Book = copy(
    sets = sets.map { if (it.id == id) it.copy(enabled = enabled).armed(now, zone) else it },
    again = again?.takeUnless { !enabled && it.run.setId == id },
)

/** Adds [set], or replaces the one with the same id. */
fun Book.save(set: AlarmSet, now: Instant, zone: ZoneId): Book {
    val times = set.slots().mapTo(HashSet()) { it.minute }
    val ready = set.copy(onceOn = null, leftOut = set.leftOut intersect times).armed(now, zone)
    return if (sets.any { it.id == set.id }) {
        copy(sets = sets.map { if (it.id == set.id) ready else it })
    } else {
        copy(sets = sets + ready.copy(id = nextId), nextId = nextId + 1)
    }
}

fun Book.remove(id: Int): Book = copy(
    sets = sets.filterNot { it.id == id },
    skips = skips.filterNot { it.run.setId == id },
    extras = extras.filterNotTo(LinkedHashSet()) { it.setId == id },
    again = again?.takeUnless { it.run.setId == id },
)

/** Gives a set that rings once its date: today if the first alarm is still ahead, else tomorrow. */
fun AlarmSet.armed(now: Instant, zone: ZoneId): AlarmSet {
    if (repeats) return copy(onceOn = null)
    if (!enabled) return copy(onceOn = null)
    if (onceOn != null && !isOver(now, zone)) return this
    val today = now.atZone(zone).toLocalDate()
    val firstToday = momentOf(today, start, zone)
    return copy(onceOn = if (firstToday > now) today else today.plusDays(1))
}

/** Whether the set's own switch is on. A set that rings once goes off after its last alarm. */
fun AlarmSet.isOn(now: Instant, zone: ZoneId): Boolean = enabled && (repeats || !isOver(now, zone))

private fun AlarmSet.isOver(now: Instant, zone: ZoneId): Boolean {
    val date = onceOn ?: return true
    val last = slots().lastOrNull { it.rings } ?: return true
    return momentOf(date, start + last.minutesIn, zone) <= now
}

/**
 * Forgets what no longer matters: finished one-time sets, and skips and pauses in the past.
 * Sets are kept a while after their last alarm, because that alarm may still have to ring.
 */
fun Book.tidied(now: Instant, zone: ZoneId): Book {
    val today = now.atZone(zone).toLocalDate()
    val oldest = today.minusDays(2)
    val ids = sets.mapTo(HashSet()) { it.id }
    return copy(
        sets = sets.map {
            val finished = it.enabled && !it.repeats && it.isOver(now.minus(STILL_WORTH_RINGING), zone)
            if (finished) it.copy(enabled = false, onceOn = null) else it
        },
        skips = skips.filter { it.run.date >= oldest && it.run.setId in ids },
        extras = extras.filterTo(LinkedHashSet()) { it.date >= oldest && it.setId in ids },
        pause = pause?.takeUnless { it.backOn != null && it.backOn < today },
        again = again?.takeUnless { it.atMillis < now.minus(Duration.ofMinutes(15)).toEpochMilli() },
    )
}
