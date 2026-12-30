package app.alarmswitch

import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import app.alarmswitch.core.AlarmSet
import app.alarmswitch.core.Where
import app.alarmswitch.ui.HomeScreen
import app.alarmswitch.ui.Shades
import app.alarmswitch.ui.SwitchTheme
import java.time.DayOfWeek
import java.time.Instant
import kotlin.test.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Another time for the alarms of one day, on the main page. */
@RunWith(RobolectricTestRunner::class)
class ChangeTimeTest {
    @get:Rule(order = 0) val night = Night(june(7, 21, 10))

    @get:Rule(order = 1) val compose = createComposeRule()

    private val daily = AlarmSet(id = 0, start = 6 * 60, end = 9 * 60, every = 5, days = DayOfWeek.entries.toSet(), leftOut = setOf(8 * 60))

    /** Which page the main page led to. */
    private val opened = mutableListOf<String>()

    private fun openTheApp() = compose.setContent {
        val book by night.alarms.book.collectAsState()
        SwitchTheme(Shades(night.alarms.palette())) {
            HomeScreen(night.alarms, book, onEdit = { opened += "set $it" }, onRecord = {}, onMore = { opened += "more" })
        }
    }

    private fun tap(text: String) = compose.onNodeWithText(text).performClick()

    private fun says(text: String) = compose.onNodeWithText(text).assertIsDisplayed()

    private fun nextIsAt(time: Instant) = compose.waitUntil(5000) { night.rings().first() == time }

    /** Every five minutes from [from] to 9:00, but not at 8:00. */
    private fun until9(from: Instant) = generateSequence(from) { it.plusSeconds(300) }
        .takeWhile { it <= from.atZone(NEW_YORK).withHour(9).withMinute(0).toInstant() }
        .filterNot { it.atZone(NEW_YORK).run { hour == 8 && minute == 0 } }.toList()

    @Test
    fun `up at six, and then back to sleep until seven`() {
        night.with(daily)
        repeat(2) { night.nextRing() }
        night.at(june(8, 6, 5, 12))
        night.alarms.finish(Where.ALARM_SCREEN)
        night.settle()
        assertEquals(june(9, 6), night.rings().first())

        night.at(june(8, 6, 20))
        openTheApp()
        says("Off. Back tomorrow at 6:00 AM")
        tap("Change time")
        says("First alarm today")
        tap("7:00 AM")
        nextIsAt(june(8, 7))
        says("7:00")
        says("Only today. Usually 6:00 AM")
        says("Change time")

        val expected = until9(june(8, 7)) + until9(june(9, 6))
        assertEquals(24 + 36, expected.size)
        assertEquals(expected, List(expected.size) { night.nextRing() })
        assertEquals(
            listOf(
                "6:05:12 AM  34 alarms switched off on the alarm screen: 6:10 to 9:00 AM.",
                "6:20:00 AM  24 alarms switched on in the app: 7:00 to 9:00 AM.",
            ),
            night.record(june(8, 12)).filter { "switched" in it || "did not ring" in it },
        )
    }

    @Test
    fun `later tomorrow, and back to the usual time`() {
        night.with(daily)
        openTheApp()
        // Where most fingers go first.
        tap("6:00")
        says("First alarm tomorrow")
        says("The other days stay as they are.")
        compose.onNodeWithText("6:00 AM").assertIsSelected()
        tap("7:30 AM")
        nextIsAt(june(8, 7, 30))
        says("Only tomorrow. Usually 6:00 AM")

        tap("Change time")
        compose.onNodeWithText("7:30 AM").assertIsSelected()
        tap("6:00 AM")
        nextIsAt(june(8, 6))
        compose.onNodeWithText("Usually", substring = true).assertDoesNotExist()
        assertEquals(until9(june(8, 6)), List(36) { night.nextRing() })
    }

    @Test
    fun `a time of one's own, unless it has passed`() {
        night.with(daily)
        night.nextRing()
        night.tap(TapReceiver.STOP)
        night.at(june(8, 6, 2))
        openTheApp()
        tap("Change time")
        tap("Another time")
        compose.onNodeWithContentDescription("5 o'clock").performClick()
        says("That time has passed.")
        compose.onNodeWithText("Set").assertIsNotEnabled()
        compose.onNodeWithContentDescription("Select hour").performClick()
        compose.onNodeWithContentDescription("7 o'clock").performClick()
        compose.onNodeWithContentDescription("15 minutes").performClick()
        compose.onNodeWithText("Set").assertIsEnabled()
        tap("Set")
        nextIsAt(june(8, 7, 15))
        assertEquals(until9(june(8, 7, 15)), List(until9(june(8, 7, 15)).size) { night.nextRing() })
        assertEquals(june(9, 6), night.rings().first())
    }

    @Test
    fun `the way to all days leads to the alarms that the switch is for`() {
        night.with(daily)
        openTheApp()
        tap("Change time")
        tap("Change all days")
        assertEquals(listOf("set 1"), opened)
    }

    @Test
    fun `with two sets on one morning it leads to both`() {
        night.with(daily, daily.copy(start = 7 * 60 + 2, end = 7 * 60 + 2))
        openTheApp()
        tap("Change time")
        tap("Change all days")
        assertEquals(listOf("more"), opened)
    }
}
