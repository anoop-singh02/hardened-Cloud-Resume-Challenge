package app.alarmswitch.core

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import kotlin.math.abs
import kotlin.math.log10
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

private val ZONE: ZoneId = ZoneId.of("America/New_York")
private val MONDAY: LocalDate = LocalDate.of(2027, 1, 4)

private fun at(date: LocalDate, hour: Int, minute: Int = 0): Instant =
    LocalDateTime.of(date.year, date.month, date.dayOfMonth, hour, minute).atZone(ZONE).toInstant()

private val morning = AlarmSet(id = 1, start = 360, end = 480, every = 5, days = Wording.WEEKDAYS)

class WordingTest {
    private val twelve = Wording(ZONE, use24h = false)
    private val twentyFour = Wording(ZONE, use24h = true)

    @Test
    fun `clock times follow the phone's 12 or 24 hour setting`() {
        assertEquals("6:00 AM", twelve.clock(360))
        assertEquals("12:00 AM", twelve.clock(0))
        assertEquals("12:30 PM", twelve.clock(750))
        assertEquals("06:00", twentyFour.clock(360))
        assertEquals("00:00", twentyFour.clock(0))
    }

    @Test
    fun `a range says AM once when both ends share it`() {
        assertEquals("6:00 to 8:00 AM", twelve.range(360, 480))
        assertEquals("11:30 PM to 12:30 AM", twelve.range(1410, 30))
        assertEquals("06:00 to 08:00", twentyFour.range(360, 480))
        assertEquals("6:00 AM", twelve.range(360, 360))
    }

    @Test
    fun `days read the way people say them`() {
        assertEquals("Today", twelve.day(MONDAY, MONDAY))
        assertEquals("Tomorrow", twelve.day(MONDAY.plusDays(1), MONDAY))
        assertEquals("Friday", twelve.day(MONDAY.plusDays(4), MONDAY))
        assertEquals("Mon, Jan 11", twelve.day(MONDAY.plusDays(7), MONDAY))
        assertEquals("Weekdays", twelve.days(morning, at(MONDAY, 9)))
        assertEquals("Mon, Fri", twelve.days(morning.copy(days = setOf(DayOfWeek.FRIDAY, DayOfWeek.MONDAY)), at(MONDAY, 9)))
        assertEquals("Once, tomorrow", twelve.days(morning.copy(days = emptySet(), onceOn = MONDAY.plusDays(1)), at(MONDAY, 9)))
    }

    @Test
    fun `time left never reads zero`() {
        val now = at(MONDAY, 22, 18)
        assertEquals("7 h 42 min", twelve.span(now, at(MONDAY.plusDays(1), 6)))
        assertEquals("1 min", twelve.span(now, now.plusSeconds(5)))
        assertEquals("2 min", twelve.span(now, now.plusSeconds(61)))
        assertEquals("3 h", twelve.span(now, now.plusSeconds(3 * 3600)))
        assertEquals("1 day 2 h", twelve.span(now, now.plusSeconds(26 * 3600)))
    }

    @Test
    fun `the face reads naturally in every state`() {
        val book = Book(sets = listOf(morning), nextId = 2)
        val night = at(MONDAY.minusDays(1), 22)

        val on = book.face(night, ZONE, twelve)
        assertEquals("Tomorrow | 6:00 | AM | to 8:00 AM | 25 alarms", on.run { "$day | $digits | $half | $until | $count" })
        assertEquals(25, on.steps.size)
        assertTrue(on.steps.all { it.state == Step.State.RINGS })
        assertEquals((360..480 step 5).toList(), on.steps.map { it.minute })

        val midway = book.face(at(MONDAY, 6, 41), ZONE, twelve)
        assertEquals("Today | 6:45 | 16 left", midway.run { "$day | $digits | $count" })
        assertEquals(9, midway.steps.count { it.state == Step.State.PASSED })

        val skipped = book.switchOff(night, ZONE).face(night, ZONE, twelve)
        assertEquals("Back on Tuesday at 6:00 AM", skipped.back)
        assertTrue(skipped.steps.all { it.state == Step.State.OFF })

        val fridayNight = at(MONDAY.plusDays(3), 22)
        assertEquals("Back on Monday at 6:00 AM", book.switchOff(fridayNight, ZONE).face(fridayNight, ZONE, twelve).back)

        assertEquals("Off until you switch them on", book.keepOff(night).face(night, ZONE, twelve).back)
        assertEquals("No alarms yet", Book().face(night, ZONE, twelve).day)
        assertEquals("1 alarm", Book(sets = listOf(morning.copy(end = 360))).face(night, ZONE, twelve).count)
    }

    @Test
    fun `it says when they come back`() {
        val book = Book(sets = listOf(morning), nextId = 2)
        fun back(book: Book, now: Instant) = book.face(now, ZONE, twelve).let { it.back to it.backShort }

        val evening = at(MONDAY.minusDays(1), 21)
        assertEquals("Back on Tuesday at 6:00 AM" to "Back Tue", back(book.switchOff(evening, ZONE), evening))
        // It is Monday already for somebody who is up late.
        val night = at(MONDAY, 0, 30)
        assertEquals("Back tomorrow at 6:00 AM" to "Back Tue", back(book.switchOff(night, ZONE), night))
        val twice = book.copy(sets = book.sets + morning.copy(id = 2, start = 1200, end = 1230))
        assertEquals("Back today at 8:00 PM" to "Back today", back(twice.switchOff(night, ZONE), night))
        // One that begins just before midnight, without the alarm that would ring before it.
        val late = Book(sets = listOf(morning.copy(start = 1435, end = 30, leftOut = setOf(1435))))
        assertEquals("Back on Wednesday at 12:00 AM" to "Back Wed", back(late.switchOff(evening, ZONE), evening))

        val far = MONDAY.plusDays(16)
        assertEquals("Back on Wed, Jan 20 at 6:00 AM" to "Back Jan 20", back(book.pauseUntil(far, evening), evening))
    }

    @Test
    fun `the two lines on the widget say what will happen`() {
        val evening = at(MONDAY.minusDays(1), 21)
        fun lines(book: Book, now: Instant, words: Wording = twelve) =
            book.face(now, ZONE, words).let { it.headline to it.detail }
        val on = Book(sets = listOf(morning), nextId = 2)
        assertEquals("6:00 to 8:00 AM" to "Tomorrow, 25 alarms", lines(on, evening))
        assertEquals("06:00 to 08:00" to "Tomorrow, 25 alarms", lines(on, evening, twentyFour))
        assertEquals("6:40 to 8:00 AM" to "Today, 17 left", lines(on, at(MONDAY, 6, 36)))
        assertEquals("Off tomorrow" to "Back on Tuesday at 6:00 AM", lines(on.switchOff(evening, ZONE), evening))
        assertEquals("Alarms off" to "Until you switch them on", lines(on.keepOff(evening), evening))

        val single = Book(sets = listOf(morning.copy(start = 450, end = 450)))
        assertEquals("7:30 AM" to "Tomorrow, 1 alarm", lines(single, evening))
        val late = Book(sets = listOf(morning.copy(start = 1410, end = 30)))
        assertEquals("11:30 PM to 12:30 AM" to "Tomorrow, 13 alarms", lines(late, evening))
        assertEquals("No alarms yet" to "Tap to set them up", lines(Book(), evening))
        assertEquals("9 h", on.face(evening, ZONE, twelve).wait)
    }
}

class SoundTest {
    @Test
    fun `equal steps in percent are equal steps in decibels`() {
        fun db(percent: Float) = 20 * log10(Volume.gain(percent))
        val steps = (10..100 step 10).map { db(it.toFloat()) }.zipWithNext { a, b -> b - a }
        assertTrue(steps.all { abs(it - steps.first()) < 0.01f }, steps.toString())
        assertEquals(1f, Volume.gain(100f))
        assertEquals(0f, Volume.gain(0f))
        assertEquals(1f, Volume.gain(150f))
    }

    @Test
    fun `a phone volume left low is made up for, up to full gain`() {
        assertEquals(Volume.gain(50f), Volume.gain(50f, shortfallDb = 0f))
        assertEquals(Volume.gain(75f), Volume.gain(50f, shortfallDb = 8f), 0.001f)
        assertEquals(1f, Volume.gain(90f, shortfallDb = 20f))
        assertEquals(0f, Volume.gain(0f, shortfallDb = 20f))
    }

    @Test
    fun `an alarm that takes over from another carries on from its loudness`() {
        assertEquals(30f, Volume.fade(0, 20, target = 50, startAt = 30f))
        assertEquals(40f, Volume.fade(10_000, 20, target = 50, startAt = 30f), 0.01f)
        // Into a quieter set, it drops straight away and never overshoots.
        assertEquals(20f, Volume.fade(0, 20, target = 20, startAt = 80f))
    }

    @Test
    fun `an alarm fades in to its own loudness and holds it`() {
        assertEquals(5f, Volume.fade(0, 20, 60))
        assertEquals(32.5f, Volume.fade(10_000, 20, 60))
        assertEquals(60f, Volume.fade(20_000, 20, 60))
        assertEquals(60f, Volume.fade(90_000, 20, 60))
        assertEquals(60f, Volume.fade(0, 0, 60))
        assertEquals(3f, Volume.fade(0, 20, 3))
    }

    @Test
    fun `auto starts gentle and ends with the one that is hard to sleep through`() {
        val sounds = morning.slots().map { Sounds.forLoudness(morning.sound, it.loudness) }
        assertEquals(Sounds.MARIMBA, sounds.first())
        assertEquals(Sounds.HORN, sounds.last())
        assertEquals(listOf(Sounds.MARIMBA, Sounds.BELL, Sounds.HORN), sounds.distinct())
        assertEquals(Sounds.BELL, Sounds.forLoudness(Sounds.BELL, 100))
    }

    @Test
    fun `volume plans are recognised`() {
        assertEquals(Loudness.RISING, Loudness.matching(morning))
        assertNull(Loudness.matching(morning.copy(firstLoudness = 33)))
    }
}

class BookJsonTest {
    @Test
    fun `damaged files read as nothing instead of crashing`() {
        val good = BookJson.write(Book(sets = listOf(morning)))
        assertNotNull(BookJson.read(good))
        for (bad in listOf(null, "", "  ", "{", "[]", "null", good.dropLast(9), good.replace("MONDAY", "NODAY"))) {
            assertNull(BookJson.read(bad), "should not read: $bad")
        }
    }

    @Test
    fun `fields from a newer version are ignored`() {
        val newer = BookJson.write(Book(sets = listOf(morning))).replaceFirst("{", "{\"futureThing\":{\"a\":1},")
        assertEquals(listOf(morning), BookJson.read(newer)?.sets)
    }
}
