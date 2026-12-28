package app.alarmswitch.core

import java.time.DayOfWeek
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

private val NEW_YORK: ZoneId = ZoneId.of("America/New_York")

/** Monday 4 January 2027 is the anchor week for these tests. */
private val MONDAY: LocalDate = LocalDate.of(2027, 1, 4)

private fun at(date: LocalDate, hour: Int, minute: Int = 0, second: Int = 0): Instant =
    LocalDateTime.of(date.year, date.month, date.dayOfMonth, hour, minute, second).atZone(NEW_YORK).toInstant()

private fun hm(hour: Int, minute: Int = 0) = hour * 60 + minute

/** The set the app was asked for: 6:00 to 8:00, every 5 minutes, on weekdays. */
private val morning = AlarmSet(
    id = 1, name = "Weekday mornings", start = hm(6), end = hm(8), every = 5, days = Wording.WEEKDAYS,
)

private fun book(vararg sets: AlarmSet, settings: Settings = Settings()) =
    Book(sets = sets.toList(), nextId = (sets.maxOfOrNull { it.id } ?: 0) + 1, settings = settings)

private fun Sequence<Occurrence>.clock() = map { it.at.atZone(NEW_YORK).toLocalDateTime() }

class AlarmSetTest {
    @Test
    fun `six to eight every five minutes is twenty five alarms`() {
        val slots = morning.slots()
        assertEquals(25, slots.size)
        assertEquals(hm(6), slots.first().minute)
        assertEquals(hm(6, 5), slots[1].minute)
        assertEquals(hm(8), slots.last().minute)
    }

    @Test
    fun `loudness climbs evenly from the first alarm to the last`() {
        val loudness = morning.slots().map { it.loudness }
        assertEquals(20, loudness.first())
        assertEquals(60, loudness[12])
        assertEquals(100, loudness.last())
        assertEquals(loudness.sorted(), loudness)
    }

    @Test
    fun `an end that does not land on the gap stops before it`() {
        val slots = morning.copy(end = hm(6, 32)).slots()
        assertEquals(hm(6, 30), slots.last().minute)
    }

    @Test
    fun `same start and end is one alarm at full loudness`() {
        val slots = morning.copy(end = hm(6)).slots()
        assertEquals(1, slots.size)
        assertEquals(100, slots.single().loudness)
    }

    @Test
    fun `leaving out a time keeps the loudness of the others`() {
        val before = morning.slots()
        val after = morning.copy(leftOut = setOf(hm(6, 15))).slots()
        assertFalse(after[3].rings)
        assertEquals(before.map { it.loudness }, after.map { it.loudness })
    }

    @Test
    fun `a run can cross midnight`() {
        val slots = AlarmSet(id = 1, start = hm(23, 30), end = hm(0, 30), every = 15).slots()
        assertEquals(listOf(hm(23, 30), hm(23, 45), 0, 15, 30), slots.map { it.minute })
        assertEquals(listOf(0, 15, 30, 45, 60), slots.map { it.minutesIn })
    }
}

class CalendarTest {
    @Test
    fun `weekday alarms skip the weekend`() {
        val friday = MONDAY.plusDays(4)
        val next = book(morning).ringing(at(friday, 8, 1), NEW_YORK).first()
        assertEquals(MONDAY.plusDays(7), next.date)
        assertEquals(at(MONDAY.plusDays(7), 6), next.at)
    }

    @Test
    fun `an alarm is no longer coming at the moment it rings`() {
        val next = book(morning).ringing(at(MONDAY, 6), NEW_YORK).first()
        assertEquals(at(MONDAY, 6, 5), next.at)
    }

    @Test
    fun `sets are merged in time order`() {
        val gym = AlarmSet(id = 2, start = hm(6, 7), end = hm(6, 17), every = 10, days = setOf(DayOfWeek.MONDAY))
        val first = book(morning, gym).ringing(at(MONDAY, 5), NEW_YORK).clock().take(6).map { it.toLocalTime().toString() }
        assertEquals(listOf("06:00", "06:05", "06:07", "06:10", "06:15", "06:17"), first.toList())
    }

    @Test
    fun `the tail of last night's run still rings after midnight`() {
        val shift = AlarmSet(id = 1, start = hm(23, 30), end = hm(0, 30), every = 15, days = setOf(DayOfWeek.MONDAY))
        val next = book(shift).ringing(at(MONDAY.plusDays(1), 0, 10), NEW_YORK).first()
        assertEquals(at(MONDAY.plusDays(1), 0, 15), next.at)
        assertEquals(MONDAY, next.date)
    }

    @Test
    fun `clocks going forward neither lose nor double an alarm`() {
        // 14 March 2027: 2:00 becomes 3:00 in New York.
        val spring = LocalDate.of(2027, 3, 14)
        val set = AlarmSet(id = 1, start = hm(1, 30), end = hm(3, 30), every = 30, days = DayOfWeek.entries.toSet())
        val rings = book(set).ringing(at(spring, 0), NEW_YORK).take(3).toList()
        assertEquals(
            listOf("01:30", "03:00", "03:30"),
            rings.map { it.at.atZone(NEW_YORK).toLocalTime().toString() },
        )
        assertEquals(rings.map { it.at }, rings.map { it.at }.distinct())
    }

    @Test
    fun `clocks going back ring each alarm once`() {
        // 7 November 2027: 1:00 to 2:00 happens twice in New York.
        val autumn = LocalDate.of(2027, 11, 7)
        val set = AlarmSet(id = 1, start = hm(1), end = hm(2), every = 30, days = setOf(DayOfWeek.SUNDAY))
        val rings = book(set).ringing(at(autumn, 0), NEW_YORK).takeWhile { it.date == autumn }.toList()
        assertEquals(3, rings.size)
    }

    @Test
    fun `six in the morning stays six in the morning across a clock change`() {
        val every = morning.copy(days = DayOfWeek.entries.toSet())
        val saturday = LocalDate.of(2027, 3, 13)
        for (day in 0L..3L) {
            val next = book(every).ringing(at(saturday.plusDays(day), 1), NEW_YORK).first()
            assertEquals("06:00", next.at.atZone(NEW_YORK).toLocalTime().toString())
        }
    }

    @Test
    fun `a set that rings once picks today or tomorrow and then turns itself off`() {
        val once = AlarmSet(id = 0, start = hm(7), end = hm(7, 10), every = 5)
        val early = Book().save(once, at(MONDAY, 5), NEW_YORK)
        assertEquals(MONDAY, early.sets.single().onceOn)
        val late = Book().save(once, at(MONDAY, 9), NEW_YORK)
        assertEquals(MONDAY.plusDays(1), late.sets.single().onceOn)

        assertEquals(3, early.ringing(at(MONDAY, 5), NEW_YORK).count())
        assertTrue(early.tidied(at(MONDAY, 7, 9), NEW_YORK).sets.single().enabled)
        assertFalse(early.tidied(at(MONDAY, 7, 20), NEW_YORK).sets.single().enabled)
    }

    @Test
    fun `tidying up at the very moment of the last alarm does not lose it`() {
        val moment = at(MONDAY, 7)
        val book = Book().save(AlarmSet(id = 0, start = hm(7), end = hm(7)), at(MONDAY, 5), NEW_YORK)
        assertEquals(moment, book.tidied(moment, NEW_YORK).due(moment, moment, NEW_YORK)?.at)
        // Its switch goes off straight away all the same, and can be turned back on for tomorrow.
        assertFalse(book.sets.single().isOn(moment, NEW_YORK))
        val again = book.tidied(moment, NEW_YORK).switchOn(moment.plusSeconds(60), NEW_YORK)
        assertEquals(at(MONDAY.plusDays(1), 7), again.ringing(moment, NEW_YORK).first().at)
    }

    @Test
    fun `moving one end past the other keeps the length of the run`() {
        assertEquals(hm(6, 30) to hm(8), morning.startingAt(hm(6, 30)).run { start to end })
        assertEquals(hm(8, 30) to hm(10, 30), morning.startingAt(hm(8, 30)).run { start to end })
        assertEquals(hm(6) to hm(7), morning.endingAt(hm(7)).run { start to end })
        assertEquals(hm(3, 30) to hm(5, 30), morning.endingAt(hm(5, 30)).run { start to end })
        // An evening set can still run past midnight, whichever end is moved first.
        assertEquals(hm(23, 30) to hm(0, 30), morning.startingAt(hm(23, 30)).endingAt(hm(0, 30)).run { start to end })
        assertEquals(hm(23, 30) to hm(0, 30), morning.endingAt(hm(0, 30)).startingAt(hm(23, 30)).run { start to end })
    }

    @Test
    fun `times left out are forgotten once they are no longer in the run`() {
        val saved = Book().save(morning.copy(leftOut = setOf(hm(7), hm(9))), at(MONDAY, 5), NEW_YORK)
        assertEquals(setOf(hm(7)), saved.sets.single().leftOut)
    }
}

class SwitchTest {
    private val sundayNight = at(MONDAY.minusDays(1), 22)

    @Test
    fun `on shows tomorrow's whole run`() {
        val look = book(morning).look(sundayNight, NEW_YORK)
        assertTrue(look.on)
        assertEquals(25, look.left?.count)
        assertEquals(at(MONDAY, 6), look.left?.first?.at)
        assertEquals(at(MONDAY, 8), look.left?.last?.at)
    }

    @Test
    fun `off skips only the next morning and comes back by itself`() {
        val off = book(morning).switchOff(sundayNight, NEW_YORK)
        val look = off.look(sundayNight, NEW_YORK)
        assertEquals(Why.SKIPPED, look.why)
        assertEquals(at(MONDAY.plusDays(1), 6), look.backOn?.at)
        // Nothing rings on Monday.
        assertEquals(at(MONDAY.plusDays(1), 6), off.ringing(sundayNight, NEW_YORK).first().at)
        // The moment Monday's last alarm has passed, the switch is on again for Tuesday.
        assertFalse(off.look(at(MONDAY, 7, 59), NEW_YORK).on)
        assertTrue(off.look(at(MONDAY, 8), NEW_YORK).on)
    }

    @Test
    fun `off in the middle of a morning cancels the rest and keeps tomorrow`() {
        val off = book(morning).switchOff(at(MONDAY, 6, 41), NEW_YORK)
        assertEquals(at(MONDAY.plusDays(1), 6), off.ringing(at(MONDAY, 6, 41), NEW_YORK).first().at)
        val on = off.switchOn(at(MONDAY, 6, 42), NEW_YORK)
        assertEquals(at(MONDAY, 6, 45), on.ringing(at(MONDAY, 6, 42), NEW_YORK).first().at)
    }

    @Test
    fun `off can be set to last until it is switched on`() {
        val book = book(morning, settings = Settings(offMeans = OffMeans.UNTIL_SWITCHED_ON))
        val off = book.switchOff(sundayNight, NEW_YORK)
        val look = off.look(sundayNight, NEW_YORK)
        assertEquals(Why.PAUSED, look.why)
        assertNull(look.backOn)
        assertEquals(0, off.ringing(sundayNight, NEW_YORK).count())
        assertTrue(off.switchOn(sundayNight, NEW_YORK).look(sundayNight, NEW_YORK).on)
    }

    @Test
    fun `off until a date comes back on that date`() {
        val back = MONDAY.plusDays(9)
        val off = book(morning).pauseUntil(back, sundayNight)
        assertEquals(Why.PAUSED, off.look(sundayNight, NEW_YORK).why)
        assertEquals(at(back, 6), off.look(sundayNight, NEW_YORK).backOn?.at)
        assertTrue(off.look(at(back.minusDays(1), 8, 1), NEW_YORK).on)
    }

    @Test
    fun `keep off turns a one morning skip into a lasting one`() {
        val off = book(morning).switchOff(sundayNight, NEW_YORK).keepOff(sundayNight)
        assertNull(off.look(sundayNight, NEW_YORK).backOn)
        assertTrue(off.switchOn(sundayNight, NEW_YORK).look(sundayNight, NEW_YORK).on)
    }

    @Test
    fun `an evening alarm is a separate stretch from the morning`() {
        val pills = AlarmSet(id = 2, start = hm(22), end = hm(22), days = DayOfWeek.entries.toSet())
        val now = at(MONDAY, 5)
        val off = book(morning, pills).switchOff(now, NEW_YORK)
        assertEquals(at(MONDAY, 22), off.ringing(now, NEW_YORK).first().at)
    }

    @Test
    fun `two sets in one morning are switched off together`() {
        val gym = AlarmSet(id = 2, start = hm(5, 30), end = hm(5, 30), days = setOf(DayOfWeek.MONDAY))
        val look = book(morning, gym).look(sundayNight, NEW_YORK)
        assertEquals(26, look.left?.count)
        val off = book(morning, gym).switchOff(sundayNight, NEW_YORK)
        assertEquals(at(MONDAY.plusDays(1), 6), off.ringing(sundayNight, NEW_YORK).first().at)
    }

    @Test
    fun `editing the times does not bring a skipped morning back`() {
        val off = book(morning).switchOff(sundayNight, NEW_YORK)
        val edited = off.save(morning.copy(start = hm(7), end = hm(9)), sundayNight, NEW_YORK)
        assertEquals(at(MONDAY.plusDays(1), 7), edited.ringing(sundayNight, NEW_YORK).first().at)
    }

    @Test
    fun `switching on with every set off turns them all on`() {
        val book = book(morning.copy(enabled = false), morning.copy(id = 2, enabled = false, start = hm(9), end = hm(9)))
        assertEquals(Why.SETS_OFF, book.look(sundayNight, NEW_YORK).why)
        val on = book.switchOn(sundayNight, NEW_YORK)
        assertTrue(on.sets.all { it.enabled })
        assertTrue(on.look(sundayNight, NEW_YORK).on)
    }

    @Test
    fun `no sets means nothing to switch`() {
        assertEquals(Why.EMPTY, Book().look(sundayNight, NEW_YORK).why)
        assertEquals(Book(), Book().switchOn(sundayNight, NEW_YORK))
        assertEquals(Book(), Book().switchOff(sundayNight, NEW_YORK))
    }

    @Test
    fun `hourly alarms all day still split into days`() {
        val hourly = AlarmSet(id = 1, start = 0, end = hm(23), every = 60, days = DayOfWeek.entries.toSet())
        val look = book(hourly).look(at(MONDAY, 12, 30), NEW_YORK)
        assertEquals(24, look.stretch?.count)
        assertEquals(11, look.left?.count)
    }
}

class ImUpTest {
    @Test
    fun `cancels the rest of this morning and leaves tomorrow alone`() {
        val now = at(MONDAY, 6, 35, 20)
        val book = book(morning)
        val current = book.calendar(at(MONDAY, 6, 34), NEW_YORK).first()
        assertEquals(17, book.restAfter(current, NEW_YORK)?.count)
        val done = book.finish(current, NEW_YORK, now)
        assertEquals(at(MONDAY.plusDays(1), 6), done.ringing(now, NEW_YORK).first().at)
    }

    @Test
    fun `on the last alarm it changes nothing for tomorrow`() {
        val now = at(MONDAY, 8, 0, 5)
        val book = book(morning)
        val last = book.calendar(at(MONDAY, 7, 59), NEW_YORK).first()
        assertNull(book.restAfter(last, NEW_YORK))
        val done = book.finish(last, NEW_YORK, now)
        assertEquals(emptyList(), done.skips)
        assertEquals(at(MONDAY.plusDays(1), 6), done.ringing(now, NEW_YORK).first().at)
    }

    @Test
    fun `pressed between two alarms it cancels the rest, and it can never cancel tomorrow`() {
        val book = book(morning)
        val up = book.finish(at(MONDAY, 6, 32), NEW_YORK)
        assertEquals(at(MONDAY.plusDays(1), 6), up.ringing(at(MONDAY, 6, 32), NEW_YORK).first().at)
        assertEquals(book, book.finish(at(MONDAY, 5), NEW_YORK))
        assertEquals(book, book.finish(at(MONDAY, 8, 1), NEW_YORK))
    }

    @Test
    fun `ring again adds one more after the last alarm`() {
        val now = at(MONDAY, 8, 0, 30)
        val book = book(morning)
        val last = book.calendar(at(MONDAY, 7, 59), NEW_YORK).first()
        val again = book.ringAgain(last, 5, now)
        val next = again.ringing(now, NEW_YORK).first()
        assertTrue(next.again)
        assertEquals(now.plusSeconds(300), next.at)
        assertEquals(100, next.slot.loudness)
        // The switch acts on it like any other alarm, and leaves tomorrow alone.
        val off = again.switchOff(now, NEW_YORK)
        assertEquals(at(MONDAY.plusDays(1), 6), off.ringing(now, NEW_YORK).first().at)
    }

    @Test
    fun `ring again works for a one time alarm that has just turned itself off`() {
        val now = at(MONDAY, 7, 0, 10)
        val book = Book().save(AlarmSet(id = 0, start = hm(7), end = hm(7)), at(MONDAY, 5), NEW_YORK)
        val current = book.calendar(at(MONDAY, 6), NEW_YORK).first()
        val again = book.tidied(now, NEW_YORK).ringAgain(current, 5, now)
        assertEquals(now.plusSeconds(300), again.ringing(now, NEW_YORK).first().at)
    }
}

class TestAlarmTest {
    @Test
    fun `it is the loudest one, rings even when everything is off, and changes nothing else`() {
        val evening = at(MONDAY, 21)
        val soon = evening.plusSeconds(10)
        for (book in listOf(book(morning), book(morning).switchOff(evening, NEW_YORK), book(morning).keepOff(evening),
            book(morning.copy(enabled = false)))) {
            val test = book.testAlarm(soon, NEW_YORK)
            val alarm = test.due(soon, soon, NEW_YORK)
            assertNotNull(alarm)
            assertEquals(100, alarm.slot.loudness)
            assertNull(test.restAfter(alarm, NEW_YORK), "it must not offer to cancel tomorrow")
            assertEquals(book.look(evening, NEW_YORK), test.look(soon, NEW_YORK))
            assertEquals(book, test.finish(soon.plusSeconds(20), NEW_YORK))
        }
        assertEquals(Book(), Book().testAlarm(soon, NEW_YORK))
    }
}

class WeekTest {
    private val now = at(MONDAY, 5)

    private fun Book.states(moment: Instant = now) = week(moment, NEW_YORK).map { it.state }

    @Test
    fun `shows seven days from today`() {
        val week = book(morning).week(now, NEW_YORK)
        assertEquals(MONDAY, week.first().date)
        assertEquals(List(5) { DayState.RINGS } + List(2) { DayState.NONE }, week.map { it.state })
        assertEquals(25, week.first().count)
    }

    @Test
    fun `today is done after the last alarm`() {
        assertEquals(DayState.DONE, book(morning).states(at(MONDAY, 8)).first())
    }

    @Test
    fun `a tap skips a day and another brings it back`() {
        val thursday = MONDAY.plusDays(3)
        val skipped = book(morning).toggleDay(thursday, now, NEW_YORK)
        assertEquals(DayState.OFF, skipped.states()[3])
        assertEquals(DayState.RINGS, skipped.states()[2])
        assertEquals(DayState.RINGS, skipped.toggleDay(thursday, now, NEW_YORK).states()[3])
    }

    @Test
    fun `a tap on an empty day borrows the main set for that date only`() {
        val saturday = MONDAY.plusDays(5)
        val added = book(morning).toggleDay(saturday, now, NEW_YORK)
        assertEquals(DayState.RINGS, added.states()[5])
        assertEquals(25, added.ringing(at(saturday, 0), NEW_YORK).takeWhile { it.date == saturday }.count())
        assertEquals(DayState.NONE, added.states(at(saturday.plusDays(1), 5)).let { added.day(saturday.plusDays(7), now, NEW_YORK).state })
        assertEquals(DayState.NONE, added.toggleDay(saturday, now, NEW_YORK).states()[5])
    }

    @Test
    fun `skipping the next day in the strip turns the switch off too`() {
        val skipped = book(morning).toggleDay(MONDAY, now, NEW_YORK)
        assertFalse(skipped.look(now, NEW_YORK).on)
        assertEquals(DayState.RINGS, skipped.switchOn(now, NEW_YORK).states().first())
    }

    @Test
    fun `while everything is off a tap picks the day it comes back`() {
        val off = book(morning).keepOff(now)
        assertEquals(DayState.OFF, off.states()[2])
        val back = off.toggleDay(MONDAY.plusDays(2), now, NEW_YORK)
        assertEquals(
            listOf(DayState.OFF, DayState.OFF, DayState.RINGS, DayState.RINGS, DayState.RINGS),
            back.states().take(5),
        )
    }
}

class OsPlanTest {
    @Test
    fun `hands over the next sixty alarms so one failure cannot silence a morning`() {
        val plan = book(morning).osPlan(at(MONDAY, 5), NEW_YORK)
        assertEquals(ALARMS_AHEAD, plan.rings.size)
        assertEquals(at(MONDAY, 6), plan.rings.first().at)
        assertEquals(plan.rings.map { it.at }.sorted(), plan.rings.map { it.at })
    }

    @Test
    fun `two sets at the same minute become one alarm, the louder one`() {
        val quiet = AlarmSet(id = 2, start = hm(6), end = hm(6), days = Wording.WEEKDAYS, lastLoudness = 5)
        val first = book(quiet, morning).osPlan(at(MONDAY, 5), NEW_YORK).rings.take(2)
        assertEquals(1, first[0].set.id)
        assertEquals(at(MONDAY, 6, 5), first[1].at)
    }

    @Test
    fun `refreshes the widget when a skipped morning is over`() {
        val off = book(morning).switchOff(at(MONDAY, 5), NEW_YORK)
        assertEquals(at(MONDAY, 8, 0, 1), off.osPlan(at(MONDAY, 7, 56), NEW_YORK).refreshAt)
    }

    @Test
    fun `refreshes at midnight because tomorrow becomes today`() {
        assertEquals(at(MONDAY.plusDays(1), 0), book(morning).osPlan(at(MONDAY, 9), NEW_YORK).refreshAt)
    }

    @Test
    fun `an alarm that falls due during a tap is still handed over, unless it has rung`() {
        val now = at(MONDAY, 6, 0, 1)
        assertEquals(at(MONDAY, 6), book(morning).osPlan(now, NEW_YORK).rings.first().at)
        assertEquals(at(MONDAY, 6, 5), book(morning).osPlan(now, NEW_YORK, at(MONDAY, 6)).rings.first().at)
        // A wrong clock in the past must not hold back alarms now.
        assertEquals(at(MONDAY, 6), book(morning).osPlan(now, NEW_YORK, at(MONDAY.plusDays(9), 6)).rings.first().at)
    }

    @Test
    fun `an alarm rings only if it is still wanted when Android delivers it`() {
        val six = at(MONDAY, 6)
        val on = book(morning)
        assertEquals(six, on.due(six, six.plusMillis(40), NEW_YORK)?.at)
        assertNull(on.switchOff(at(MONDAY, 5), NEW_YORK).due(six, six, NEW_YORK))
        assertNull(on.save(morning.startingAt(hm(6, 30)), at(MONDAY, 5), NEW_YORK).due(six, six, NEW_YORK))
        assertNull(on.due(six, at(MONDAY, 6, 11), NEW_YORK))
        assertNull(on.due(six, at(MONDAY, 5, 59), NEW_YORK))
        assertEquals(six, on.due(six, six.minusMillis(900), NEW_YORK)?.at)
    }

    @Test
    fun `rings an alarm missed while the phone restarted, but not an old one`() {
        val book = book(morning.copy(end = hm(6)))
        val yesterday = at(MONDAY.minusDays(1), 20)
        assertEquals(at(MONDAY, 6), book.missed(yesterday, at(MONDAY, 6, 4), NEW_YORK)?.at)
        assertNull(book.missed(yesterday, at(MONDAY, 6, 30), NEW_YORK))
        assertNull(book.missed(at(MONDAY, 6), at(MONDAY, 6, 4), NEW_YORK))
    }
}

class EveningCheckTest {
    private val sunday = MONDAY.minusDays(1)

    @Test
    fun `reminds on Sunday evening about a switch-off made on Friday`() {
        val off = book(morning).switchOff(at(MONDAY.minusDays(3), 18), NEW_YORK)
        assertEquals(at(sunday, 21), off.osPlan(at(sunday, 12), NEW_YORK).eveningCheckAt)
    }

    @Test
    fun `reminds when the switch was turned off out of habit after getting up`() {
        val now = at(MONDAY, 8, 5)
        val off = book(morning).switchOff(now, NEW_YORK)
        assertEquals(at(MONDAY, 21), off.osPlan(now, NEW_YORK).eveningCheckAt)
    }

    @Test
    fun `stays quiet when it was switched off the same evening`() {
        val now = at(sunday, 19)
        assertNull(book(morning).switchOff(now, NEW_YORK).osPlan(now, NEW_YORK).eveningCheckAt)
    }

    @Test
    fun `stays quiet when alarms are on, when turned off in settings, and for a chosen date`() {
        val noon = at(sunday, 12)
        assertNull(book(morning).osPlan(noon, NEW_YORK).eveningCheckAt)
        val off = book(morning, settings = Settings(eveningCheck = false)).switchOff(at(sunday, 1), NEW_YORK)
        assertNull(off.osPlan(noon, NEW_YORK).eveningCheckAt)
        assertNull(book(morning).pauseUntil(MONDAY.plusDays(3), at(sunday, 1)).osPlan(noon, NEW_YORK).eveningCheckAt)
    }

    @Test
    fun `mentions a lasting switch-off once, not every night`() {
        val off = book(morning).keepOff(at(sunday, 9))
        assertNotNull(off.osPlan(at(sunday, 12), NEW_YORK).eveningCheckAt)
        assertNull(off.osPlan(at(MONDAY.plusDays(1), 12), NEW_YORK).eveningCheckAt)
    }
}

class SpeedTest {
    @Test
    fun `the switch stays quick while everything is off`() {
        // The worst case the app allows: an alarm every minute, around the clock, all paused.
        val busy = AlarmSet(id = 1, start = 0, end = hm(23, 59), every = 1, days = DayOfWeek.entries.toSet())
        val off = book(busy, morning.copy(id = 2)).keepOff(at(MONDAY, 9))
        repeat(20) { off.look(at(MONDAY, 9), NEW_YORK) } // warm up
        val started = System.nanoTime()
        repeat(20) { off.look(at(MONDAY, 9), NEW_YORK) }
        val each = (System.nanoTime() - started) / 20 / 1_000_000
        assertTrue(each < 50, "one look took $each ms")
    }
}

/** Random books and random taps. Whatever happens, the switch must never say something untrue. */
class PromisesTest {
    private val zones = listOf(NEW_YORK, ZoneId.of("Asia/Kolkata"), ZoneId.of("Australia/Lord_Howe"), ZoneId.of("UTC"))

    private fun Random.set(id: Int) = AlarmSet(
        id = id,
        enabled = nextInt(5) > 0,
        start = nextInt(MINUTES_PER_DAY),
        end = nextInt(MINUTES_PER_DAY),
        every = listOf(1, 3, 5, 10, 30, 60).random(this),
        days = DayOfWeek.entries.filter { nextBoolean() }.toSet(),
        leftOut = List(nextInt(4)) { nextInt(MINUTES_PER_DAY) }.toSet(),
    )

    private fun Random.tap(book: Book, now: Instant, zone: ZoneId): Book = when (nextInt(8)) {
        0 -> book.switchOff(now, zone)
        1 -> book.switchOn(now, zone)
        2 -> book.keepOff(now)
        3 -> book.pauseUntil(now.atZone(zone).toLocalDate().plusDays(nextLong(1, 20)), now)
        4 -> book.toggleDay(now.atZone(zone).toLocalDate().plusDays(nextLong(0, 7)), now, zone)
        5 -> book.sets.randomOrNull(this)?.let { book.setEnabled(it.id, nextBoolean(), now, zone) } ?: book
        6 -> book.calendar(now, zone).firstOrNull()?.let { book.finish(it, zone, it.at) } ?: book
        else -> book.copy(settings = book.settings.copy(offMeans = OffMeans.entries.random(this)))
    }

    @Test
    fun `the switch tells the truth after any sequence of taps`() {
        val random = Random(20270104)
        repeat(600) { round ->
            val zone = zones.random(random)
            var now = at(LocalDate.of(2027, 1, 1), 0).plusSeconds(random.nextLong(365L * 86400))
            var book = Book()
            repeat(random.nextInt(1, 4)) { book = book.save(random.set(0), now, zone) }
            repeat(12) {
                book = random.tap(book, now, zone).tidied(now, zone)
                now = now.plusSeconds(random.nextLong(30L * 3600))
                book = book.tidied(now, zone)
                check(book, now, zone, "round $round, step $it")
            }
        }
    }

    private fun check(book: Book, now: Instant, zone: ZoneId, where: String) {
        val look = book.look(now, zone)
        val nextOnCalendar = book.calendar(now, zone).firstOrNull()
        val nextToRing = book.ringing(now, zone).firstOrNull()
        val plan = book.osPlan(now, zone, lastRang = now)

        // Android is told about exactly the alarms that should ring, in order, none in the past.
        assertEquals(nextToRing?.at, plan.rings.firstOrNull()?.at, where)
        assertTrue(plan.rings.all { it.at > now }, where)
        assertTrue(plan.rings.zipWithNext().all { (a, b) -> a.at < b.at }, where)
        assertTrue(plan.refreshAt > now, where)

        if (look.on) {
            // "On" means the alarms shown are the next ones, and they are handed to Android.
            assertEquals(nextToRing?.at, look.left?.first?.at, where)
        } else if (look.left != null) {
            // "Off" means none of the alarms shown will ring.
            assertTrue(look.left.alarms.all { book.isOff(it) }, where)
            assertEquals(nextOnCalendar?.at, look.left.first.at, where)
            assertEquals(nextToRing?.at, look.backOn?.at, where)
        }

        // The switch always does what it says.
        val on = book.switchOn(now, zone)
        if (on.calendar(now, zone).any()) assertTrue(on.look(now, zone).on, "$where: switchOn")
        val off = on.switchOff(now, zone)
        assertFalse(off.look(now, zone).on, "$where: switchOff")
        assertTrue(on.look(now, zone).left?.runs.orEmpty().all { off.isOff(it) }, "$where: switchOff misses a run")

        // Nothing is lost when the app is restarted.
        assertEquals(book, BookJson.read(BookJson.write(book)), where)
        assertEquals(book.tidied(now, zone), book.tidied(now, zone).tidied(now, zone), where)
        assertTrue(Duration.between(now, plan.refreshAt) <= Duration.ofHours(25), where)
    }
}
