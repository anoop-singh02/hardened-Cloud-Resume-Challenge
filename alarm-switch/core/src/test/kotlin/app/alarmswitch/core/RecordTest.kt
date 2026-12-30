package app.alarmswitch.core

import app.alarmswitch.core.Record.with
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

private val ZONE: ZoneId = ZoneId.of("America/New_York")

/** Monday 28 December 2026 was the morning this was written for. */
private fun december(day: Int, hour: Int, minute: Int = 0, second: Int = 0): Instant =
    LocalDateTime.of(2026, 12, day, hour, minute, second).atZone(ZONE).toInstant()

private val monday = LocalDate.of(2026, 12, 28)
private val morning = AlarmSet(id = 1, start = 6 * 60, end = 8 * 60, every = 5, days = Wording.WEEKDAYS)
private val book = Book(sets = listOf(morning), nextId = 2)
private val words = Wording(ZONE, use24h = false)

private fun Book.at(moment: Instant, change: Book.(Instant, ZoneId) -> Book) = change(moment, ZONE)

class UnderWayTest {
    @Test
    fun `a morning is under way from its first alarm until its last`() {
        assertNull(book.underWay(december(28, 5, 59), ZONE))
        assertEquals(24, book.underWay(december(28, 6, 0, 1), ZONE)?.count)
        assertEquals(1, book.underWay(december(28, 7, 59), ZONE)?.count)
        assertNull(book.underWay(december(28, 8, 0, 1), ZONE))
    }

    @Test
    fun `a morning that was switched off is not under way`() {
        val off = book.at(december(27, 21), Book::switchOff)
        assertNull(off.underWay(december(28, 6, 30), ZONE))
    }

    @Test
    fun `alarms that were off do not start a morning for the ones after them`() {
        val gym = AlarmSet(id = 2, start = 9 * 60, end = 9 * 60 + 30, every = 10, days = Wording.WEEKDAYS)
        val both = Book(sets = listOf(morning, gym), skips = listOf(Skip(RunKey(1, monday), 0)), nextId = 3)
        assertNull(both.underWay(december(28, 7), ZONE))
        assertEquals(3, both.underWay(december(28, 9, 5), ZONE)?.count)
    }

    @Test
    fun `trying one out just before the first alarm counts, because it offers to switch off the rest`() {
        val tried = book.at(december(28, 5)) { now, zone -> testAlarm(now.plusSeconds(10), zone) }
        assertEquals(25, tried.underWay(december(28, 5, 0, 20), ZONE)?.count)
    }

    @Test
    fun `trying out an alarm in the evening does not start tomorrow`() {
        val tried = book.at(december(27, 21)) { now, zone -> testAlarm(now.plusSeconds(10), zone) }
        assertNull(tried.underWay(december(27, 21, 0, 11), ZONE))
        assertNull(tried.underWay(december(27, 21, 1), ZONE))
    }
}

class RecordTest {
    private fun List<Event>.lines(date: LocalDate = monday) = days(ZONE).single { it.date == date }.lines(words)

    private fun difference(moment: Instant, change: Book.(Instant, ZoneId) -> Book): String? =
        book.difference(book.change(moment, ZONE), moment, ZONE, Where.WIDGET)
            ?.let { listOf(it).lines(moment.atZone(ZONE).toLocalDate()).single().text }

    private fun rang(minute: Int, late: Long = 0): Event {
        val alarm = book.alarmsOn(monday, ZONE).single { it.at == december(28, 6, minute) }
        return Event.of(alarm.at.plusSeconds(late), Event.What.RANG, listOf(alarm))
    }

    @Test
    fun `switching off names the alarms, the day and the place`() {
        assertEquals("25 alarms switched off on the widget: tomorrow, 6:00 to 8:00 AM.", difference(december(27, 21), Book::switchOff))
        assertEquals("24 alarms switched off on the widget: 6:05 to 8:00 AM.", difference(december(28, 6, 0, 43), Book::finish))
        assertEquals("1 alarm switched off on the widget: 8:00 AM.", difference(december(28, 7, 58), Book::finish))
    }

    @Test
    fun `switching everything off says so, and until when`() {
        assertEquals("All alarms switched off on the widget.", difference(december(27, 21)) { now, _ -> keepOff(now) })
        assertEquals(
            "All alarms switched off on the widget until Thursday.",
            difference(december(27, 21)) { now, _ -> pauseUntil(LocalDate.of(2026, 12, 31), now) },
        )
    }

    @Test
    fun `switching on again is noted too`() {
        val evening = december(27, 21)
        fun back(from: Book) = listOf(from.difference(book, evening, ZONE, Where.APP)!!).lines(monday.minusDays(1)).single().text
        assertEquals("25 alarms switched on in the app: tomorrow, 6:00 to 8:00 AM.", back(book.at(evening, Book::switchOff)))
        assertEquals("All alarms switched on in the app.", back(book.keepOff(evening)))
    }

    @Test
    fun `what changes no alarm is not noted`() {
        assertNull(difference(december(27, 21)) { _, _ -> this })
        assertNull(difference(december(27, 21)) { _, _ -> copy(settings = settings.copy(eveningCheck = false)) })
        assertNull(difference(december(28, 6, 1)) { now, _ -> testAlarm(now.plusSeconds(10), ZONE) })
    }

    @Test
    fun `new times are noted as such`() =
        assertEquals("Alarm times changed on the widget.", difference(december(27, 21)) { now, zone -> save(morning.copy(end = 7 * 60), now, zone) })

    @Test
    fun `another start on one morning says which alarms that switches off or on`() {
        fun Book.sleep(until: Instant, now: Instant) =
            listOf(difference(startAt(until, now, ZONE), now, ZONE, Where.APP)!!).lines(now.atZone(ZONE).toLocalDate()).single().text
        val now = december(28, 6, 7)
        assertEquals("10 alarms switched off in the app: 6:10 to 6:55 AM.", book.sleep(december(28, 7), now))
        assertEquals("12 alarms switched off in the app: tomorrow, 6:00 to 6:55 AM.", book.sleep(december(28, 7), december(27, 21)))
        assertEquals("Alarm times changed in the app: 8:30 to 10:30 AM.", book.sleep(december(28, 8, 30), now))

        val up = book.at(december(28, 6, 5, 12), Book::finish)
        assertEquals("13 alarms switched on in the app: 7:00 to 8:00 AM.", up.sleep(december(28, 7), now))
    }

    @Test
    fun `alarms that never came are found once it is certain`() {
        val rang = setOf(december(28, 6).toEpochMilli())
        val since = december(28, 5, 58)
        assertEquals(emptyList(), book.silent(since, december(28, 6, 5, 59), ZONE, rang))
        assertEquals(listOf(december(28, 6, 5)), book.silent(since, december(28, 6, 6), ZONE, rang).map { it.at })
        assertEquals(24, book.silent(since, december(28, 10), ZONE, rang).size)
    }

    @Test
    fun `alarms switched off before their time are not missing, those before that are`() {
        val off = book.at(december(28, 6, 32), Book::finish)
        val missing = off.silent(december(28, 6), december(28, 10), ZONE, emptySet()).map { it.at }
        assertEquals(listOf(december(28, 6, 5), december(28, 6, 30)), listOf(missing.first(), missing.last()))
    }

    @Test
    fun `a line says how an alarm ended`() {
        val events = listOf(
            rang(0), Event(december(28, 6, 0, 43).toEpochMilli(), Event.What.STOPPED, where = Where.ALARM_SCREEN),
            rang(5), rang(10, late = 190), Event(december(28, 6, 23, 10).toEpochMilli(), Event.What.UNANSWERED), rang(25),
        )
        assertEquals(
            listOf(
                Line("6:00 AM", "Rang for 43 s, stopped on the alarm screen."),
                Line("6:05 AM", "Rang until the next one, nobody stopped it."),
                Line("6:10 AM", "Rang 3 min 10 s late for 10 min, nobody stopped it."),
                Line("6:25 AM", "Rang."),
            ),
            events.lines(),
        )
    }

    @Test
    fun `a crash stands where it happened, and an alarm that came back after it counts once`() {
        val stopped = Event(december(28, 6, 1).toEpochMilli(), Event.What.STOPPED, where = Where.WIDGET)
        val crash = Event(december(28, 6, 0, 10).toEpochMilli(), Event.What.CRASHED, note = "Out of ink")
        val again = rang(0).copy(at = december(28, 6, 0, 12).toEpochMilli())
        val events = listOf(rang(0), again, stopped).with(crash)
        assertEquals(
            listOf(
                Line("6:00 AM", "Rang."),
                Line("6:00:10 AM", "The app crashed. Out of ink.", bad = true),
                Line("6:00 AM", "Rang for 48 s, stopped on the widget."),
            ),
            events.lines(),
        )
        assertEquals("The 6:00 AM alarm rang.", events.lastMorning(words, ZONE)!!.text)
    }

    @Test
    fun `the others say when they happened to the second`() {
        val at = december(28, 6, 3, 7)
        val events = listOf(
            Event(at.toEpochMilli(), Event.What.RESTARTED),
            Event.of(at, Event.What.SILENT, book.alarmsOn(monday, ZONE).take(2)),
            Event(at.toEpochMilli(), Event.What.UPDATED, note = "This is version 1.1"),
        )
        assertEquals(
            listOf(
                Line("6:03:07 AM", "The phone restarted."),
                Line("6:03:07 AM", "2 alarms did not ring: 6:00 to 6:05 AM.", bad = true),
                Line("6:03:07 AM", "The app updated itself. This is version 1.1."),
            ),
            events.lines(),
        )
        assertEquals("06:03:07", Wording(ZONE, use24h = true).second(at))
    }

    @Test
    fun `version 1 0 still knew when the rest of a morning was switched off`() {
        val left = book.at(december(28, 6, 0, 43), Book::finish)
        val known = left.recall(december(28, 6), december(28, 18), ZONE)
        assertEquals(Line("6:00:43 AM", "24 alarms switched off: 6:05 to 8:00 AM."), known.lines().last())
        assertEquals(Morning(monday, "The 6:00 AM alarm rang.", bad = false), known.lastMorning(words, ZONE))
    }

    @Test
    fun `if nothing switched them off, it says that they did not ring`() {
        val last = book.recall(december(28, 6), december(28, 18), ZONE).lastMorning(words, ZONE)
        assertEquals(Morning(monday, "The 6:00 AM alarm rang. 24 alarms did not ring: 6:05 to 8:00 AM.", bad = true), last)
    }

    @Test
    fun `what 1 0 cannot know for certain is not claimed`() {
        // It rang on Thursday. By Monday it has forgotten why Friday was quiet.
        assertEquals(emptyList(), book.recall(december(24, 8), december(28, 18), ZONE))
        assertEquals(emptyList(), book.recall(null, december(28, 18), ZONE))
        // Friday's last alarm rang, and it is Sunday.
        assertEquals(1, book.recall(december(25, 8), december(27, 18), ZONE).size)
    }

    @Test
    fun `a normal morning is one line, whatever is done about tomorrow in the evening`() {
        val rang = book.alarmsOn(monday, ZONE).map { Event.of(it.at, Event.What.RANG, listOf(it)) }
        val evening = december(28, 21)
        val off = assertNotNull(book.difference(book.at(evening, Book::switchOff), evening, ZONE, Where.WIDGET))
        assertEquals("25 alarms rang, 6:00 to 8:00 AM.", (rang + off).lastMorning(words, ZONE)!!.text)
    }

    @Test
    fun `nothing rang yet, nothing to say`() = assertNull(emptyList<Event>().lastMorning(words, ZONE))

    @Test
    fun `the record survives being written and read, forgets after a month and never grows without end`() {
        val start = december(1, 6)
        val event = Event(start.toEpochMilli(), Event.What.STOPPED, where = Where.TILE, note = "x")
        assertEquals(listOf(event), Record.read(Record.write(listOf(event))))
        assertNull(Record.read("[{"))
        assertNull(Record.read(null))
        val later = event.copy(at = start.plus(Duration.ofDays(31)).toEpochMilli())
        assertEquals(listOf(later), listOf(event).with(later))
        var many = emptyList<Event>()
        repeat(1000) { many = many.with(event.copy(at = event.at + it)) }
        assertTrue(many.size in 500..999)
        assertEquals(event.at + 999, many.last().at)
    }
}
