package app.alarmswitch.core

import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** Turns off the alarms the switch is showing, for as long as the settings say. */
fun Book.switchOff(now: Instant, zone: ZoneId): Book {
    val look = loud(now).look(now, zone)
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
    val open = ready.loud(now).copy(pause = null)
    val next = open.calendar(now, zone).firstOrNull() ?: return open
    val runs = open.stretchAround(next, zone).after(now)?.runs.orEmpty()
    return open.copy(skips = open.skips.filterNot { it.run in runs })
}

/** Everything off until [backOn] or, when null, until it is switched on by hand. */
fun Book.pauseUntil(backOn: LocalDate?, now: Instant): Book =
    loud(now).copy(pause = Pause(now.toEpochMilli(), backOn), again = null)

/** Changes a switch-off that covers only the next stretch into one that lasts. */
fun Book.keepOff(now: Instant): Book = pauseUntil(null, now)

/**
 * "I'm up". It is quiet for ten minutes, and the next alarm after that asks again. All the others stay on meanwhile,
 * so if nobody answers, or anything goes wrong, they ring.
 */
fun Book.up(now: Instant, zone: ZoneId): Book {
    // Saying it again before anybody has asked does not make it any more certain.
    if (asksAt(now) != null) return this
    val asks = wouldAsk(now, zone) ?: return this
    return copy(up = Up(now.toEpochMilli(), asks.toEpochMilli()))
}

/**
 * The same with all alarms that are only quiet for the moment, for whatever changes them. It stays known that
 * they were quiet until [now], or the record would say that they failed to ring.
 */
private fun Book.loud(now: Instant): Book =
    if (asksAt(now) == null) this else copy(up = up!!.copy(untilMillis = now.toEpochMilli(), asks = false))

/** Cancels what is left of the stretch [current] belongs to, and nothing after it. */
fun Book.finish(current: Occurrence, zone: ZoneId, now: Instant): Book {
    val loud = loud(now)
    val rest = loud.restAfter(current, zone)?.after(minOf(now, current.at)) ?: return loud.copy(again = null)
    return loud.skip(rest.runs, now)
}

/**
 * Whoever said "I'm up" really is. It only ever reaches alarms in a stretch that has already started,
 * so it can never cancel tomorrow by mistake.
 */
fun Book.finish(now: Instant, zone: ZoneId): Book {
    val latest = look(now, zone).stretch?.alarms?.lastOrNull { it.at <= now } ?: return loud(now).copy(again = null)
    return finish(latest, zone, now)
}

/** Switches off a morning that is under way or begins soon. For when somebody was asked. It leaves all others alone. */
fun Book.end(now: Instant, zone: ZoneId): Book = when {
    underWay(now, zone) != null -> finish(now, zone)
    soon(now, zone) != null -> switchOff(now, zone)
    else -> this
}

/**
 * Has the alarms that the switch shows begin at [at] instead, on that date only. If they were off, they are on
 * after this. The last one stays where it is, unless it would end up before the first.
 */
fun Book.startAt(at: Instant, now: Instant, zone: ZoneId): Book {
    val loud = loud(now)
    val runs = loud.look(now, zone).left?.runs ?: return this
    fun usual(run: RunKey) = momentOf(run.date, set(run.setId)!!.start, zone)
    val earliest = runs.minBy(::usual)
    return runs.fold(loud) { book, run -> book.start(run, if (run == earliest) at else maxOf(at, usual(run)), now, zone) }
}

private fun Book.start(run: RunKey, at: Instant, now: Instant, zone: ZoneId): Book {
    val set = set(run.setId)!!
    val local = at.atZone(zone).toLocalDateTime()
    val minute = Duration.between(run.date.atStartOfDay(), local).toMinutes().toInt()
    // It rings on no other date, so this is its time from now on.
    if (run.date == set.onceOn) {
        val moved = set.movedTo(minute).copy(start = Math.floorMod(minute, MINUTES_PER_DAY), onceOn = local.toLocalDate())
        return on(run).replace(moved).copy(extras = extras - run)
    }
    val start = if (at == set.on(run.date, zone).firstOrNull()?.at) set.start else minute
    // What was off when its time came must not count as on because of this.
    val since = minOf(now.toEpochMilli(), offSince(run) ?: Long.MAX_VALUE)
    val begun = alarmsOf(run, zone).any { it.at.toEpochMilli() <= since }
    val before = if (begun) moves else moves.filterNot { it.run == run }
    return on(run).copy(moves = if (begun || start != set.start) before + Move(run, start, since) else before)
}

/** The same alarms with the first one at [start], in minutes after the midnight that the date begins with. */
internal fun AlarmSet.movedTo(start: Int): AlarmSet {
    if (start == this.start) return this
    val last = this.start + length
    val end = if (length == 0 || start > last) start + length else last
    return copy(start = start, end = Math.floorMod(end, MINUTES_PER_DAY), leftOut = leftOut - Math.floorMod(start, MINUTES_PER_DAY))
}

/** Since when [run] has been off, if it is. */
private fun Book.offSince(run: RunKey): Long? = listOfNotNull(
    skips.firstOrNull { it.run == run }?.sinceMillis,
    pause?.takeIf { it.covers(run.date) }?.sinceMillis,
).minOrNull()

private fun Book.on(run: RunKey): Book = backBy(run.date).run { copy(skips = skips.filterNot { it.run == run }, again = null) }

/** The moment at which a clock shows [minute], as close to [at] as it makes sense: on the same day, or near midnight. */
fun momentNear(at: Instant, minute: Int, zone: ZoneId): Instant {
    val local = at.atZone(zone).toLocalDateTime()
    val sameDay = local.toLocalDate().atStartOfDay().plusMinutes(minute.toLong())
    val near = listOf(sameDay.minusDays(1), sameDay.plusDays(1)).firstOrNull { Duration.between(local, it).abs() < Duration.ofHours(6) }
    return (near ?: sameDay).atZone(zone).toInstant()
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
        again = again?.takeUnless { it.run in runs },
    )
}

/**
 * A tap on one day of the week strip. A day that rings goes quiet, a quiet one rings
 * again, and a day with no alarms gets the main set's alarms for that date only.
 */
fun Book.toggleDay(date: LocalDate, now: Instant, zone: ZoneId): Book {
    val alarms = alarmsOn(date, zone).filter { it.at > now }
    val runs = alarms.mapTo(LinkedHashSet()) { it.run }
    val book = if (alarms.any { up?.quiets(it.at) == true }) loud(now) else this
    return when (day(date, now, zone).state) {
        DayState.DONE -> this
        DayState.NONE -> {
            val first = day(date, now, zone).first ?: return this
            backBy(date).copy(extras = extras + first.run)
        }
        DayState.OFF -> book.backBy(date).copy(skips = skips.filterNot { it.run in runs })
        DayState.RINGS -> {
            val ringing = alarms.filterNot(book::isOff).mapTo(LinkedHashSet()) { it.run }
            val added = ringing.filterTo(HashSet()) { set(it.setId)?.startsOn(date) == false }
            book.copy(extras = extras - added, again = book.again?.takeUnless { it.run in added }).skip(ringing - added, now)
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

/**
 * Adds [set], or replaces the one with the same id. New times are for every date. Whoever was up already and
 * now sets a time that is still to come is going back to sleep, so then today's alarms are on again.
 */
fun Book.save(set: AlarmSet, now: Instant, zone: ZoneId): Book {
    val times = set.slots().mapTo(HashSet()) { it.minute }
    val ready = set.copy(onceOn = null, leftOut = set.leftOut intersect times).armed(now, zone)
    val old = set(set.id) ?: return copy(sets = sets + ready.copy(id = nextId), nextId = nextId + 1)
    if (old.start == ready.start && old.end == ready.end) return replace(ready)
    val wereUp = skips.filter { skip ->
        skip.run.setId == set.id && alarmsOf(skip.run, zone).any { it.at.toEpochMilli() <= skip.sinceMillis } &&
            momentOf(skip.run.date, ready.start, zone) > now
    }
    return replace(ready).copy(moves = moves.filterNot { it.run.setId == set.id }, skips = skips - wereUp.toSet())
}

private fun Book.replace(set: AlarmSet): Book = copy(sets = sets.map { if (it.id == set.id) set else it })

fun Book.remove(id: Int): Book = copy(
    sets = sets.filterNot { it.id == id },
    skips = skips.filterNot { it.run.setId == id },
    moves = moves.filterNot { it.run.setId == id },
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
 * Forgets what no longer matters: finished one-time sets, and skips, moves and pauses in the past.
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
        moves = moves.filter { it.run.date >= oldest && it.run.setId in ids },
        extras = extras.filterTo(LinkedHashSet()) { it.date >= oldest && it.setId in ids },
        pause = pause?.takeUnless { it.backOn != null && it.backOn < today },
        again = again?.takeUnless { it.atMillis < now.minus(Duration.ofMinutes(15)).toEpochMilli() },
        // The clock may have been set back since.
        up = up?.takeIf { it.until > now.minus(Duration.ofHours(1)) && it.sinceMillis <= now.plus(EARLY).toEpochMilli() },
    ).loudUnlessAsked(now, zone)
}

/** It must not be quiet unless an alarm is still set that will ask. */
private fun Book.loudUnlessAsked(now: Instant, zone: ZoneId): Book {
    val asks = asksAt(now) ?: return this
    // The alarm that somebody was up for may have come a little early.
    val since = maxOf(now, Instant.ofEpochMilli(up!!.sinceMillis))
    return if (ringing(since, zone).firstOrNull()?.at == asks) this else loud(now)
}
