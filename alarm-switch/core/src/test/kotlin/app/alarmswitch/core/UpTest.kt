package app.alarmswitch.core

import java.time.DayOfWeek
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

private val ZONE: ZoneId = ZoneId.of("America/Chicago")

private val TODAY: LocalDate = LocalDate.of(2027, 1, 7)

private fun at(hour: Int, minute: Int = 0, second: Int = 0, days: Long = 0): Instant =
    TODAY.plusDays(days).atTime(hour, minute, second).atZone(ZONE).toInstant()

/** 6:00 to 9:00 every 5 minutes, without 8:00: 36 alarms. */
private val morning = AlarmSet(
    id = 1, start = 6 * 60, end = 9 * 60, every = 5, days = DayOfWeek.entries.toSet(), leftOut = setOf(8 * 60),
)
private val book = Book(sets = listOf(morning), nextId = 2)
private val words = Wording(ZONE, use24h = false)

/** One alarm every 5 minutes until 6:30, and then others until 8:00. */
private val two = Book(
    sets = listOf(morning.copy(end = 6 * 60 + 30), morning.copy(id = 2, start = 6 * 60 + 35, end = 8 * 60, leftOut = emptySet())), nextId = 3,
)

private fun Book.next(now: Instant): Instant = ringing(now, ZONE).first().at
private fun Book.today(now: Instant): List<Instant> = ringing(now, ZONE).takeWhile { it.at < at(12) }.map { it.at }.toList()
private fun Book.up(now: Instant) = up(now, ZONE).tidied(now, ZONE)
private fun Book.finish(now: Instant) = finish(now, ZONE).tidied(now, ZONE)
private fun Book.face(now: Instant) = face(now, ZONE, words)

class UpTest {
    @Test
    fun `it is quiet for ten minutes, and then an alarm asks`() {
        val now = at(6, 0, 20)
        val up = book.up(now)
        assertEquals(at(6, 10), up.next(now))
        assertEquals(at(6, 10), up.asksAt(now))
        assertEquals(book.today(now) - at(6, 5), up.today(now))
        assertEquals(listOf(at(6, 10)), up.ringing(now, ZONE).take(100).filter(up::asks).map { it.at }.toList())
        assertTrue(up.look(now, ZONE).on)
        assertEquals("6:10 to 9:00 AM", up.face(now).headline)
        assertEquals("Asks if you're up", up.face(now).detail)
        assertTrue(up.face(now).begun)
    }

    @Test
    fun `whenever it is said, only the next ten minutes are quiet, and one alarm asks`() {
        val end = at(9)
        var now = at(6, 0, 1)
        while (now < end) {
            val up = book.up(now)
            val before = book.today(now)
            val asks = assertNotNull(up.asksAt(now), "$now")
            assertTrue(asks > now + Duration.ofMinutes(9) || asks == end, "asks at $asks after $now")
            assertTrue(asks <= now + Duration.ofMinutes(20), "asks at $asks after $now")
            assertEquals(before.filter { it >= asks }, up.today(now), "$now")
            assertEquals(at(6, days = 1), up.next(end), "$now")
            now = now.plusSeconds(17)
        }
    }

    @Test
    fun `when nobody answers, all others ring`() {
        val up = book.up(at(6, 0, 20))
        val asked = at(6, 10, 30)
        assertNull(up.asksAt(asked))
        assertEquals(book.today(asked), up.tidied(asked, ZONE).today(asked))
        // The same after a day on which the phone was off.
        assertEquals(book, up.tidied(at(5, days = 1), ZONE))
    }

    @Test
    fun `only a yes to that question ends the morning`() {
        val asked = at(6, 10, 30)
        val done = book.up(at(6, 0, 20)).finish(asked)
        assertEquals(at(6, days = 1), done.next(asked))
        assertNull(done.asksAt(asked))
    }

    @Test
    fun `saying it twice does not make it any more certain`() {
        val up = book.up(at(6, 0, 20))
        assertEquals(up, up.up(at(6, 0, 25)))
        assertEquals(up, up.up(at(6, 9, 59)))
        // It has asked, and the answer was "Not yet".
        val again = up.up(at(6, 11))
        assertEquals(at(6, 25), again.next(at(6, 11)))
        assertEquals(at(6, 25), again.asksAt(at(6, 11)))
    }

    @Test
    fun `late in the morning, the last one still rings, and has nothing to ask about`() {
        for (now in listOf(at(8, 51, 20), at(8, 57))) {
            val up = book.up(now)
            assertEquals(listOf(at(9)), up.today(now))
            assertEquals(at(9), up.osPlan(now, ZONE).rings.first().at)
            assertNull(up.restAfter(up.ringing(now, ZONE).first(), ZONE))
            assertFalse(up.face(now).asks)
            assertEquals("Today, 1 left", up.face(now).detail)
        }
        assertEquals("Then it rings one last time.", words.afterUp(last = true))
        // After it there is nothing left that could be quiet.
        assertEquals(book, book.up(at(9, 0, 20)))
        assertNull(book.wouldAsk(at(9, 0, 20), ZONE))
    }

    @Test
    fun `alarms that are far apart stay as they are`() {
        val hourly = Book(sets = listOf(morning.copy(every = 60, leftOut = emptySet())), nextId = 2)
        val now = at(6, 0, 20)
        val up = hourly.up(now)
        assertEquals(hourly.today(now), up.today(now))
        assertEquals(at(7), up.asksAt(now))
    }

    @Test
    fun `before a morning has begun, there is nothing it could mean`() {
        assertEquals(book, book.up(at(5, 50)))
        assertEquals(book, book.up(at(21)))
    }

    @Test
    fun `whoever is wide awake can switch off the rest at once, and that includes what is quiet`() {
        for (now in listOf(at(6, 22, 10), at(6, 25, 30))) {
            val up = two.up(at(6, 22))
            assertEquals(at(6, 35), up.next(now))
            for (off in listOf(up.finish(now), up.end(now, ZONE), up.switchOff(now, ZONE), up.toggleDay(TODAY, now, ZONE)).map { it.tidied(now, ZONE) }) {
                assertEquals(at(6, days = 1), off.next(now), "$now")
                assertEquals(emptyList(), off.silent(at(6, 22), at(8, 30), ZONE, emptySet()), "$now")
            }
        }
    }

    @Test
    fun `going back to sleep instead moves all of them`() {
        val now = at(6, 23)
        val later = two.up(at(6, 22)).startAt(at(7), now, ZONE).tidied(now, ZONE)
        assertEquals(two.startAt(at(7), now, ZONE).today(now), later.today(now))
        assertEquals(at(7), later.next(now))
        assertNull(later.asksAt(now))
        assertEquals(emptyList(), later.silent(at(6, 21), at(6, 50), ZONE, emptySet()))
    }

    @Test
    fun `it is not quiet any more once the alarm that would have asked is gone`() {
        val now = at(6, 23)
        val up = two.up(at(6, 22))
        val changes = mapOf(
            "removed" to up.remove(2), "off" to up.setEnabled(2, false, now, ZONE),
            "other times" to up.save(two.sets[1].copy(start = 6 * 60 + 40), now, ZONE), "switched on again" to up.switchOn(now, ZONE),
        )
        for ((what, changed) in changes) {
            val book = changed.tidied(now, ZONE)
            assertEquals(at(6, 25), book.next(now), what)
            assertNull(book.asksAt(now), what)
        }
        val off = up.keepOff(now).tidied(now, ZONE)
        assertNull(off.asksAt(now))
        assertNull(off.ringing(now, ZONE).firstOrNull())
    }

    @Test
    fun `other changes leave it alone`() {
        val now = at(6, 23)
        val up = book.up(at(6, 22))
        val changes = mapOf(
            "tomorrow is off" to up.toggleDay(TODAY.plusDays(1), now, ZONE), "a new set" to up.save(morning.copy(id = 0, start = 12 * 60, end = 12 * 60), now, ZONE),
            "another sound" to up.save(morning.copy(sound = "content://bells"), now, ZONE), "louder" to up.save(morning.copy(firstLoudness = 90), now, ZONE),
        )
        for ((what, changed) in changes) {
            val book = changed.tidied(now, ZONE)
            assertEquals(at(6, 35), book.next(now), what)
            assertEquals(at(6, 35), book.asksAt(now), what)
        }
    }

    @Test
    fun `an alarm that was quiet is not missing`() {
        val up = book.up(at(6, 0, 20))
        val rang = setOf(at(6).toEpochMilli())
        assertEquals(emptyList(), up.silent(at(5, 59), at(6, 9), ZONE, rang))
        assertEquals(listOf(at(6, 10)), up.silent(at(5, 59), at(6, 12), ZONE, rang).map { it.at })
        val now = at(6, 5, 30)
        for (changed in listOf(up.switchOn(now, ZONE), up.finish(now), up.keepOff(now), up.startAt(at(7), now, ZONE), up.toggleDay(TODAY, now, ZONE))) {
            assertEquals(emptyList(), changed.tidied(now, ZONE).silent(at(5, 59), at(6, 7), ZONE, rang))
        }
    }

    @Test
    fun `an alarm can come a little early, and whoever is up by then has heard it`() {
        // The app takes the time of the alarm in that case.
        val up = book.up(at(6), ZONE).tidied(at(5, 59, 45), ZONE)
        assertEquals(at(6, 10), up.asksAt(at(5, 59, 45)))
        assertEquals(book.today(at(6)) - at(6, 5), up.today(at(6)))
        // The one that asks can be early too.
        val early = at(6, 9, 45)
        assertTrue(up.asks(up.ringing(early, ZONE).first()))
        assertEquals(at(6, days = 1), up.finish(early).next(early))
    }

    @Test
    fun `it is forgotten when the clock is set back, and an hour later`() {
        val up = book.up(at(6, 0, 20))
        assertEquals(book, up.tidied(at(5), ZONE))
        assertNotNull(up.tidied(at(7, 9), ZONE).up)
        assertEquals(book, up.tidied(at(7, 10), ZONE))
    }

    @Test
    fun `it is still quiet after the app was restarted, and 1 3 has never heard of it`() {
        val up = book.up(at(6, 0, 20))
        assertEquals(up, BookJson.read(BookJson.write(up)))
        val old = BookJson.write(book).replace(Regex(""","up":null"""), "")
        assertFalse("\"up\"" in old)
        assertEquals(book, BookJson.read(old))
    }

    @Test
    fun `the record says until when it was meant to be quiet`() {
        fun says(before: Book, after: Book, now: Instant) =
            listOfNotNull(before.difference(after, now, ZONE, Where.WIDGET)).days(ZONE).flatMap { it.lines(words) }.map { it.text }
        val now = at(6, 0, 20)
        val up = book.up(now)
        assertEquals(listOf("\"I'm up\" on the widget, quiet until 6:10 AM."), says(book, up, now))
        assertEquals(emptyList(), says(up, up.up(at(6, 1)), at(6, 1)))
        assertEquals(listOf("34 alarms switched off on the widget: 6:10 to 9:00 AM."), says(up, up.finish(at(6, 1)), at(6, 1)))
        assertEquals(listOf("1 alarm switched on on the widget: 6:05 AM."), says(up, up.switchOn(at(6, 1), ZONE), at(6, 1)))
    }
}

class SoonTest {
    @Test
    fun `from three hours before the first alarm, nothing is switched off without asking`() {
        assertNull(book.guarded(at(2, 59), ZONE))
        assertFalse(book.face(at(2, 59)).soon)
        for (now in listOf(at(3), at(5, 50), at(5, 59, 59))) {
            assertEquals(36, book.guarded(now, ZONE)?.count, "$now")
            assertTrue(book.face(now).soon)
            assertFalse(book.face(now).begun)
            assertTrue(book.asksFirst(TODAY, now, ZONE))
            assertFalse(book.asksFirst(TODAY.plusDays(1), now, ZONE))
        }
        // Then it has begun, and that is another question.
        assertNull(book.soon(at(6, 0, 1), ZONE))
        assertEquals(35, book.guarded(at(6, 0, 1), ZONE)?.count)
        assertNull(book.guarded(at(9, 0, 1), ZONE))
    }

    @Test
    fun `the widgets are drawn again when that begins`() {
        assertEquals(at(3), book.osPlan(at(0, 30), ZONE).refreshAt)
        assertTrue(book.osPlan(at(3), ZONE).refreshAt > at(3))
        // On the evening before, midnight comes first.
        assertEquals(at(0), book.osPlan(at(22, days = -1), ZONE).refreshAt)
        val afternoon = Book(sets = listOf(morning.copy(start = 14 * 60, end = 15 * 60, leftOut = emptySet())), nextId = 2)
        assertEquals(at(11), afternoon.osPlan(at(9), ZONE).refreshAt)
    }

    @Test
    fun `a yes switches off this morning and nothing else`() {
        val now = at(5, 50)
        val off = book.end(now, ZONE)
        assertEquals(at(6, days = 1), off.next(now))
        assertEquals(book, book.end(at(21), ZONE))
        assertNull(off.guarded(now, ZONE))
        // Whoever has everything off until they switch it on gets that here as well.
        val lasting = book.copy(settings = Settings(offMeans = OffMeans.UNTIL_SWITCHED_ON))
        assertNull(lasting.end(now, ZONE).ringing(now, ZONE).firstOrNull())
    }

    @Test
    fun `the words for it`() {
        val now = at(5, 50)
        assertEquals("all 36", words.all(book.soon(now, ZONE)!!))
        val one = Book(sets = listOf(morning.copy(end = 6 * 60)), nextId = 2)
        assertEquals("the 6:00 AM alarm", words.all(one.soon(now, ZONE)!!))
        assertEquals("35 more are set until 9:00 AM.", words.more(book.underWay(at(6, 1), ZONE)!!))
        assertEquals("One more is set, at 9:00 AM.", words.more(book.underWay(at(8, 57), ZONE)!!))
    }
}
