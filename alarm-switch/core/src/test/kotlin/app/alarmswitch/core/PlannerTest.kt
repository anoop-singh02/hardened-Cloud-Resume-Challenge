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

/** "Not from six. From seven, and only today." */
class StartTest {
    private val sundayNight = at(MONDAY.minusDays(1), 22)
    private val tuesday = MONDAY.plusDays(1)

    /** From 6:00 to 9:00 every day, but not at 8:00: 36 alarms. */
    private val daily = book(morning.copy(end = hm(9), days = DayOfWeek.entries.toSet(), leftOut = setOf(hm(8))))

    private fun Book.startAt(at: Instant, now: Instant) = startAt(at, now, NEW_YORK)

    private fun Book.look(now: Instant) = look(now, NEW_YORK)

    /** The first alarm, the last one and how many there are, for the run of [date]. */
    private fun Book.rings(date: LocalDate, after: Instant = at(date, 0)): Triple<String, String, Int> {
        val clock = ringing(after, NEW_YORK).dropWhile { it.date < date }.takeWhile { it.date == date }.clock().distinct().map { it.toLocalTime().toString() }.toList()
        return Triple(clock.first(), clock.last(), clock.size)
    }

    private fun Book.starts(now: Instant) = starts(now, NEW_YORK, 6).map { it.atZone(NEW_YORK).toLocalTime().toString() }

    @Test
    fun `up at six, and then back to sleep until seven`() {
        val up = daily.finish(at(MONDAY, 6, 5, 12), NEW_YORK)
        assertEquals(at(tuesday, 6), up.ringing(at(MONDAY, 6, 7), NEW_YORK).first().at)

        val now = at(MONDAY, 6, 7)
        val back = up.startAt(at(MONDAY, 7), now)
        assertTrue(back.look(now).on)
        assertEquals(Triple("07:00", "09:00", 24), back.rings(MONDAY, now))
        assertEquals(Triple("06:00", "09:00", 36), back.rings(tuesday))
        // It starts as quietly as any other morning.
        assertEquals(20, back.ringing(now, NEW_YORK).first().slot.loudness)
        assertEquals(100, back.look(now).left?.last?.slot?.loudness)
        // This morning has begun, so nothing may switch it off without asking.
        assertEquals(24, back.underWay(now, NEW_YORK)?.count)
        assertEquals(at(tuesday, 6), back.finish(at(MONDAY, 7, 1), NEW_YORK).ringing(now, NEW_YORK).first().at)
        assertEquals(at(tuesday, 6), back.look(at(MONDAY, 9)).left?.first?.at)
    }

    @Test
    fun `sleeping longer without having said I'm up`() {
        val now = at(MONDAY, 6, 0, 20)
        val later = daily.startAt(at(MONDAY, 7), now)
        assertEquals(Triple("07:00", "09:00", 24), later.rings(MONDAY, now))
        assertEquals(24, later.underWay(now, NEW_YORK)?.count)
        val again = later.startAt(at(MONDAY, 7, 30), at(MONDAY, 7, 0, 20))
        assertEquals(Triple("07:30", "09:00", 18), again.rings(MONDAY, at(MONDAY, 7, 0, 20)))
    }

    @Test
    fun `set the evening before, it is for that one day and leaves no trace when it is taken back`() {
        val later = daily.startAt(at(MONDAY, 7), sundayNight)
        assertEquals(24, later.look(sundayNight).stretch?.count)
        assertNull(later.underWay(at(MONDAY, 6, 30), NEW_YORK))
        val week = later.week(sundayNight, NEW_YORK).drop(1).map { it.first!!.at }
        assertEquals(listOf(at(MONDAY, 7)) + (1L..5L).map { at(MONDAY.plusDays(it), 6) }, week)
        assertEquals(daily, later.startAt(at(MONDAY, 6), sundayNight))
        assertEquals(daily, later.tidied(at(MONDAY.plusDays(3), 1), NEW_YORK))
    }

    @Test
    fun `a time that is left out rings if somebody picks it`() {
        assertEquals(Triple("08:00", "09:00", 13), daily.startAt(at(MONDAY, 8), sundayNight).rings(MONDAY))
        assertEquals(Triple("08:05", "09:00", 12), daily.startAt(at(MONDAY, 8, 5), sundayNight).rings(MONDAY))
    }

    @Test
    fun `the last alarm stays, unless the first one would come after it`() {
        val late = daily.startAt(at(MONDAY, 9, 30), sundayNight)
        assertEquals("09:30" to "12:30", late.rings(MONDAY).run { first to second })
        assertEquals("07:00" to "09:00", late.startAt(at(MONDAY, 7), sundayNight).rings(MONDAY).run { first to second })
        assertEquals("05:30" to "09:00", daily.startAt(at(MONDAY, 5, 30), sundayNight).rings(MONDAY).run { first to second })
        // Even if nothing is left but the one that rings once more.
        val last = daily.calendar(at(MONDAY, 8, 59), NEW_YORK).first()
        val again = daily.ringAgain(last, 5, at(MONDAY, 9, 0, 20))
        assertEquals("09:30" to "12:30", again.startAt(at(MONDAY, 9, 30), at(MONDAY, 9, 1)).rings(MONDAY, at(MONDAY, 9, 1)).run { first to second })
    }

    @Test
    fun `one alarm stays one alarm`() {
        val one = book(morning.copy(start = hm(7), end = hm(7)))
        for (hour in listOf(5, 8)) assertEquals(1, one.startAt(at(MONDAY, hour), sundayNight).rings(MONDAY).third)
    }

    @Test
    fun `alarms that ring only once get the new time for good`() {
        val once = Book().save(AlarmSet(id = 0, start = hm(6), end = hm(8)), sundayNight, NEW_YORK)
        val later = once.startAt(at(MONDAY, 9), at(MONDAY, 6, 1))
        assertEquals(Triple("09:00", "11:00", 25), later.rings(MONDAY))
        assertEquals(hm(9), later.sets.single().start)
        assertTrue(later.tidied(at(MONDAY, 10, 59), NEW_YORK).sets.single().enabled)
        assertFalse(later.tidied(at(MONDAY, 11, 11), NEW_YORK).sets.single().enabled)
        assertEquals(1, later.ringing(at(MONDAY, 10, 59), NEW_YORK).count())
    }

    @Test
    fun `two sets on one morning begin at the same time, and none of them is lost`() {
        val gym = AlarmSet(id = 2, start = hm(5, 30), end = hm(5, 30), days = setOf(DayOfWeek.MONDAY))
        val both = book(morning, gym)
        val later = both.startAt(at(MONDAY, 7), sundayNight)
        assertEquals(Triple("07:00", "08:00", 13), later.rings(MONDAY))
        assertEquals(setOf(1, 2), later.look(sundayNight).left!!.runs.map { it.setId }.toSet())
        assertEquals(listOf("05:30", "06:00", "06:30", "07:00", "07:30", "08:00"), later.starts(sundayNight))
        assertEquals(both, later.startAt(at(MONDAY, 5, 30), sundayNight))
        assertEquals(Triple("10:00", "12:00", 25), both.startAt(at(MONDAY, 10), sundayNight).rings(MONDAY))
        // Between the two, only the first one has to move, and before both of them too.
        assertEquals(Triple("05:45", "08:00", 26), both.startAt(at(MONDAY, 5, 45), sundayNight).rings(MONDAY))
        assertEquals(Triple("05:00", "08:00", 26), both.startAt(at(MONDAY, 5), sundayNight).rings(MONDAY))
        // Once the first one has rung, that one is done.
        val slept = both.startAt(at(MONDAY, 7), at(MONDAY, 5, 31))
        assertEquals(setOf(1), slept.look(at(MONDAY, 5, 31)).left!!.runs.map { it.setId }.toSet())
        assertNull(slept.moves.firstOrNull { it.run.setId == 2 })
    }

    @Test
    fun `a morning that has begun stays one, even back at its usual time`() {
        val early = daily.startAt(at(MONDAY, 5), sundayNight)
        val now = at(MONDAY, 5, 0, 20)
        val back = early.startAt(at(MONDAY, 6), now)
        assertEquals(Triple("06:00", "09:00", 36), back.rings(MONDAY, now))
        assertEquals(36, back.underWay(now, NEW_YORK)?.count)
    }

    @Test
    fun `what was off when its time came does not ring because of this`() {
        fun Book.next(now: Instant) = osPlan(now, NEW_YORK, lastRang = at(MONDAY, 6, 5)).rings.first().at
        val up = daily.finish(at(MONDAY, 6, 5, 12), NEW_YORK)
        val justAfter = at(MONDAY, 6, 10, 1)
        val later = up.startAt(at(MONDAY, 7), justAfter)
        assertEquals(at(MONDAY, 7), later.next(justAfter))
        val justBefore = at(MONDAY, 6, 55, 1)
        assertEquals(at(MONDAY, 7, 30), later.startAt(at(MONDAY, 7, 30), justBefore).next(justBefore))
        assertEquals(emptyList(), later.silent(at(MONDAY, 6, 6), at(MONDAY, 6, 59), NEW_YORK, emptySet()))
    }

    @Test
    fun `off and on again it keeps its time, and only for that day`() {
        val now = at(MONDAY, 6, 7)
        val later = daily.startAt(at(MONDAY, 7), now)
        val off = later.switchOff(now, NEW_YORK)
        assertEquals(at(MONDAY, 7), off.look(now).left?.first?.at)
        assertEquals(at(tuesday, 6), off.look(now).backOn?.at)
        assertEquals(at(MONDAY, 7), off.switchOn(now, NEW_YORK).ringing(now, NEW_YORK).first().at)
        assertEquals(at(MONDAY, 7), off.toggleDay(MONDAY, now, NEW_YORK).ringing(now, NEW_YORK).first().at)
    }

    @Test
    fun `while everything is off, it brings the alarms back from that day`() {
        val off = daily.pauseUntil(MONDAY.plusDays(4), sundayNight)
        val back = off.startAt(at(MONDAY, 7), sundayNight)
        assertEquals(at(MONDAY, 7), back.ringing(sundayNight, NEW_YORK).first().at)
        assertEquals(Triple("06:00", "09:00", 36), back.rings(tuesday))
    }

    @Test
    fun `a run past midnight can start on the next day`() {
        val shift = book(AlarmSet(id = 1, start = hm(23, 30), end = hm(0, 30), every = 15, days = DayOfWeek.entries.toSet()))
        val now = at(MONDAY, 23)
        val later = shift.startAt(momentNear(at(MONDAY, 23, 30), hm(0, 10), NEW_YORK), now)
        assertEquals(listOf(at(tuesday, 0, 10), at(tuesday, 0, 25), at(tuesday, 23, 30)), later.ringing(now, NEW_YORK).map { it.at }.take(3).toList())
        assertEquals(MONDAY, later.ringing(now, NEW_YORK).first().date)
        val once = book(shift.sets.single().copy(days = emptySet(), onceOn = MONDAY)).startAt(at(tuesday, 0, 10), now)
        assertEquals(tuesday to hm(0, 10), once.sets.single().run { onceOn to start })
        assertEquals(listOf(at(tuesday, 0, 10), at(tuesday, 0, 25)), once.ringing(now, NEW_YORK).map { it.at }.toList())
    }

    @Test
    fun `on a day on which the clocks change, it begins at what they show`() {
        val spring = LocalDate.of(2027, 3, 14)
        val autumn = LocalDate.of(2027, 11, 7)
        for (day in listOf(spring, autumn)) for (now in listOf(at(day.minusDays(1), 21), at(day, 0, 30), at(day, 6, 0, 20))) {
            val later = daily.startAt(at(day, 7), now)
            assertEquals(Triple("07:00", "09:00", 24), later.rings(day, now), "$day, moved at $now")
            assertEquals(Triple("06:00", "09:00", 36), later.rings(day.plusDays(1)))
        }
        // In spring there is nothing between two and three.
        val night = book(morning.copy(start = hm(1), end = hm(4), every = 30, days = DayOfWeek.entries.toSet()))
        val now = at(spring, 0, 10)
        assertEquals(listOf("01:00", "01:30", "03:00", "03:30", "04:00"), night.starts(now))
        assertEquals(Triple("03:00", "04:00", 3), night.startAt(at(spring, 3), now).rings(spring, now))
        assertEquals(Triple("03:15", "03:45", 2), night.startAt(momentNear(at(spring, 1), hm(2, 15), NEW_YORK), now).rings(spring, now))
    }

    @Test
    fun `another start on a day that was added leaves the day the alarms are for alone`() {
        val once = Book().save(AlarmSet(id = 0, start = hm(6), end = hm(8)), at(MONDAY, 5, 0), NEW_YORK).run {
            copy(sets = sets.map { it.copy(onceOn = tuesday) }, extras = setOf(RunKey(1, MONDAY)))
        }
        val later = once.startAt(at(MONDAY, 7), at(MONDAY, 5))
        assertEquals(Triple("07:00", "08:00", 13), later.rings(MONDAY))
        assertEquals(Triple("06:00", "08:00", 25), later.rings(tuesday))
    }

    @Test
    fun `it says when they begin on other days`() {
        val words = Wording(NEW_YORK, use24h = false)
        fun Book.usual(now: Instant) = face(now, NEW_YORK, words).usual
        assertEquals("", daily.usual(sundayNight))
        val later = daily.startAt(at(MONDAY, 7), sundayNight)
        assertEquals("6:00 AM", later.usual(sundayNight))
        assertEquals("6:00 AM", later.usual(at(MONDAY, 7, 1)))
        assertEquals("", later.usual(at(MONDAY, 9)))
        assertEquals("", later.startAt(at(MONDAY, 6), sundayNight).usual(sundayNight))
    }

    @Test
    fun `there are a few round times to choose from`() {
        assertEquals(listOf("06:00", "06:30", "07:00", "07:30", "08:00", "08:30"), daily.starts(sundayNight))
        assertEquals(listOf("06:00", "06:30", "07:00", "07:30", "08:00", "08:30"), daily.startAt(at(MONDAY, 7), sundayNight).starts(sundayNight))
        assertEquals(listOf("05:45", "06:00", "06:30", "07:00", "07:30", "08:00"), daily.startAt(at(MONDAY, 5, 45), sundayNight).starts(sundayNight))
        assertEquals(listOf("06:30", "07:00", "07:30", "08:00", "08:30", "09:00"), daily.starts(at(MONDAY, 6, 2)))
        assertEquals(listOf("06:30", "07:00", "07:30", "08:00", "08:30", "09:00"), daily.finish(at(MONDAY, 6, 2), NEW_YORK).starts(at(MONDAY, 6, 7)))
        assertEquals(listOf("09:00", "09:30", "10:00", "10:30", "11:00", "11:30"), daily.starts(at(MONDAY, 8, 47)))
        assertEquals(emptyList(), Book().starts(sundayNight))
    }

    @Test
    fun `new times for a set count for today too, also after I'm up`() {
        val now = at(MONDAY, 6, 7)
        val up = daily.finish(at(MONDAY, 6, 5, 12), NEW_YORK)
        val set = daily.sets.single()
        assertEquals(at(MONDAY, 7), up.save(set.copy(start = hm(7)), now, NEW_YORK).ringing(now, NEW_YORK).first().at)
        // An earlier start can only be meant for tomorrow, and a new name says nothing about today.
        assertEquals(at(tuesday, 5), up.save(set.copy(start = hm(5)), now, NEW_YORK).ringing(now, NEW_YORK).first().at)
        assertEquals(at(tuesday, 6), up.save(set.copy(name = "Up"), now, NEW_YORK).ringing(now, NEW_YORK).first().at)
        val moved = daily.startAt(at(MONDAY, 8), now)
        assertEquals(at(MONDAY, 7), moved.save(set.copy(start = hm(7)), now, NEW_YORK).ringing(now, NEW_YORK).first().at)
        assertEquals(at(MONDAY, 8), moved.save(set.copy(vibrate = false), now, NEW_YORK).ringing(now, NEW_YORK).first().at)
    }

    @Test
    fun `alarms saved by an older version are read as they are`() {
        val old = BookJson.write(daily).replace("\"moves\":[],", "")
        assertFalse("moves" in old)
        assertEquals(daily, BookJson.read(old))
    }

    @Test
    fun `a clock time means the day that makes sense`() {
        assertEquals(at(MONDAY, 9), momentNear(at(MONDAY, 6), hm(9), NEW_YORK))
        assertEquals(at(MONDAY, 5), momentNear(at(MONDAY, 6), hm(5), NEW_YORK))
        assertEquals(at(MONDAY, 23), momentNear(at(MONDAY, 6), hm(23), NEW_YORK))
        assertEquals(at(tuesday, 0, 10), momentNear(at(MONDAY, 23, 30), hm(0, 10), NEW_YORK))
        assertEquals(at(MONDAY, 23, 50), momentNear(at(tuesday, 0, 30), hm(23, 50), NEW_YORK))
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

    private fun Random.tap(book: Book, now: Instant, zone: ZoneId): Book = when (nextInt(13)) {
        0 -> book.switchOff(now, zone)
        1 -> book.switchOn(now, zone)
        2 -> book.keepOff(now)
        3 -> book.pauseUntil(now.atZone(zone).toLocalDate().plusDays(nextLong(1, 20)), now)
        4 -> book.toggleDay(now.atZone(zone).toLocalDate().plusDays(nextLong(0, 7)), now, zone)
        5 -> book.sets.randomOrNull(this)?.let { book.setEnabled(it.id, nextBoolean(), now, zone) } ?: book
        6 -> book.calendar(now, zone).firstOrNull()?.let { book.finish(it, zone, it.at) } ?: book
        7, 8 -> book.starts(now, zone, 6).randomOrNull(this)?.let { book.startAt(it, now, zone) } ?: book
        9, 10, 11 -> book.up(now, zone)
        else -> book.copy(settings = book.settings.copy(offMeans = OffMeans.entries.random(this)))
    }

    @Test
    fun `the switch tells the truth after any sequence of taps`() {
        (0 until 600).toList().parallelStream().forEach { round ->
            val random = Random(20270104 + round)
            val zone = zones.random(random)
            var now = at(LocalDate.of(2027, 1, 1), 0).plusSeconds(random.nextLong(365L * 86400))
            var book = Book()
            repeat(random.nextInt(1, 4)) { book = book.save(random.set(0), now, zone) }
            repeat(12) {
                book = random.tap(book, now, zone).tidied(now, zone)
                check(book, now, zone, "round $round, step $it, at once")
                // Now and then into a morning, where most things happen.
                now = if (random.nextInt(3) > 0) now.plusSeconds(random.nextLong(30L * 3600))
                else book.ringing(now, zone).firstOrNull()?.at?.plusSeconds(random.nextLong(900)) ?: now.plusSeconds(60)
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

        // It is never quiet for more than ten minutes, and only if the next alarm asks.
        val quiet = book.calendar(now, zone).takeWhile { it.at < now + Duration.ofDays(2) }.filter { book.isOff(it) && !book.isOff(it.run) }.toList()
        assertTrue(quiet.all { it.at < now + Duration.ofMinutes(10) }, where)
        if (quiet.isNotEmpty()) assertEquals(book.asksAt(now), nextToRing?.at, where)
        book.asksAt(now)?.let { asks ->
            assertEquals(asks, nextToRing?.at, where)
            assertTrue(book.asks(nextToRing!!), where)
        }

        // Before somebody is asked, nothing can end a morning. A yes ends it, and only that.
        book.guarded(now, zone)?.let { rest ->
            val ended = book.end(now, zone)
            assertTrue(rest.runs.all(ended::isOff), "$where: end")
            assertTrue(quiet.all { ended.isOff(it) }, "$where: end leaves something that was quiet")
        }

        // The switch always does what it says.
        val on = book.switchOn(now, zone)
        if (on.calendar(now, zone).any()) assertTrue(on.look(now, zone).on, "$where: switchOn")
        val off = on.switchOff(now, zone)
        assertFalse(off.look(now, zone).on, "$where: switchOff")
        assertTrue(on.look(now, zone).left?.runs.orEmpty().all { off.isOff(it) }, "$where: switchOff misses a run")

        // Another start is the start, and only of what the switch shows.
        for (start in book.starts(now, zone, 6).shuffled(Random(now.epochSecond)).take(2)) {
            val moved = book.startAt(start, now, zone)
            // What was only quiet goes along.
            val loud = book.copy(up = null)
            val shown = loud.look(now, zone).left!!.runs
            assertTrue(start > now, where)
            val until = moved.ringing(now, zone).takeWhile { it.at <= start }.toList()
            assertTrue(until.none { it.run in shown && it.at < start }, "$where: starts at $start")
            // Alarms that ring only once may belong to another date after this.
            assertTrue(until.any { alarm -> alarm.at == start && shown.any { it.setId == alarm.set.id } }, "$where: starts at $start")
            // Other alarms, later that day, may come first now.
            val next = moved.look(now, zone)
            assertTrue(next.on || next.left!!.runs.none { it in shown }, "$where: starts at $start")
            fun Book.others() = ringing(now, zone).filter { it.run !in shown }.take(40).toList()
            if (book.pause == null && book.sets.all { it.repeats }) assertEquals(loud.others(), moved.others(), "$where: starts at $start")
        }

        // Nothing is lost when the app is restarted.
        assertEquals(book, BookJson.read(BookJson.write(book)), where)
        assertEquals(book.tidied(now, zone), book.tidied(now, zone).tidied(now, zone), where)
        assertTrue(Duration.between(now, plan.refreshAt) <= Duration.ofHours(25), where)
    }
}
