package app.alarmswitch.core

import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** What the widgets are told, and what a tap on one of their days does. */
class SceneTest {
    private val zone = ZoneId.of("America/New_York")
    private val words = Wording(zone, use24h = false)

    // 7 June 2026 is a Sunday.
    private fun june(day: Int, hour: Int, minute: Int = 0): Instant =
        LocalDateTime.of(2026, 6, day, hour, minute).atZone(zone).toInstant()

    private fun day(day: Int) = LocalDate.of(2026, 6, day)

    private val evening = june(7, 21, 10)
    private val book = Book().save(AlarmSet(id = 0, start = 6 * 60, end = 8 * 60, every = 5, days = Wording.WEEKDAYS), evening, zone)

    private fun Book.at(now: Instant) = scene(now, zone, words)
    private fun Scene.says() = week.map { "${it.name} ${it.state} ${it.digits}".trim() }

    @Test
    fun `a week as the widget shows it`() = assertEquals(
        listOf("Today NONE", "Mon RINGS 6:00", "Tue RINGS 6:00", "Wed RINGS 6:00", "Thu RINGS 6:00", "Fri RINGS 6:00", "Sat NONE 6:00"),
        book.at(evening).says(),
    )

    @Test
    fun `a day without alarms can only get some while there is time left`() {
        val sunday = day(7)
        assertEquals("Today NONE 6:20", book.at(june(7, 6, 17)).says()[0])
        assertEquals("Today RINGS 6:20", book.toggleDay(sunday, june(7, 6, 17), zone).at(june(7, 6, 17)).says()[0])
        assertEquals("Today NONE", book.at(june(7, 8, 0)).says()[0])
        assertEquals(book, book.toggleDay(sunday, june(7, 8, 0), zone))
    }

    @Test
    fun `nothing changes from one minute to the next`() = assertEquals(book.at(evening), book.at(june(7, 23, 59)))

    @Test
    fun `a new day changes it`() = assertNotEquals(book.at(evening), book.at(june(8, 0, 0)))

    @Test
    fun `it survives being written down`() {
        for (scene in listOf(book.at(evening), book.switchOff(evening, zone).at(evening), Book().at(evening), book.at(june(8, 6, 5)))) {
            assertEquals(scene, SceneJson.read(SceneJson.write(scene)))
            assertEquals(scene.copy(ringing = "6:05 AM alarm"), SceneJson.read(SceneJson.write(scene.copy(ringing = "6:05 AM alarm"))))
        }
    }

    @Test
    fun `what cannot be read is nothing`() {
        assertNull(SceneJson.read(null))
        assertNull(SceneJson.read(""))
        assertNull(SceneJson.read("{}"))
        assertNull(SceneJson.read(SceneJson.write(book.at(evening)).dropLast(9)))
        assertNull(SceneJson.read(SceneJson.write(book.at(evening)).replace("RINGS", "SINGS")))
    }

    @Test
    fun `a tap says which way to go, so a second one that was meant for the same picture does nothing`() {
        val off = book.switchDay(day(10), on = false, evening, zone)
        assertEquals(book.toggleDay(day(10), evening, zone), off)
        assertEquals(off, off.switchDay(day(10), on = false, evening, zone))
        assertEquals("Wed OFF 6:00", off.at(evening).says()[3])
        val on = off.switchDay(day(10), on = true, evening, zone)
        assertEquals(book.at(evening), on.at(evening))
        assertEquals(on, on.switchDay(day(10), on = true, evening, zone))
    }

    @Test
    fun `a tap on a day that is over does nothing`() {
        // The home screen still shows Sunday's picture on Monday.
        assertEquals(book, book.switchDay(day(7), on = true, june(8, 9, 0), zone))
        assertEquals(book, book.switchDay(day(8), on = false, june(9, 9, 0), zone))
        assertEquals(book, book.switchDay(day(8), on = true, june(8, 9, 0), zone))
    }

    @Test
    fun `only today asks, and only while its morning is under way or near`() {
        assertTrue(book.at(evening).week.none { it.asks })
        assertTrue(book.at(june(8, 2, 59)).week.none { it.asks })
        assertEquals(listOf(day(8)), book.at(june(8, 5, 59)).week.filter { it.asks }.map { it.date })
        assertFalse(book.at(june(8, 5, 59)).morning)
        assertEquals(listOf(day(8)), book.at(june(8, 6, 1)).week.filter { it.asks }.map { it.date })
        assertTrue(book.at(june(8, 6, 1)).morning)
        assertTrue(book.at(june(8, 8, 0)).week.none { it.asks })
        assertFalse(book.at(june(8, 8, 0)).morning)
        // Someone who has said that they are up.
        assertTrue(book.finish(june(8, 6, 1), zone).at(june(8, 6, 1)).week.none { it.asks })
    }
}
