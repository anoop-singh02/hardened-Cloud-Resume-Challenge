package app.alarmswitch

import android.appwidget.AppWidgetManager
import android.view.ViewGroup
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.core.view.descendants
import app.alarmswitch.ui.Shades
import app.alarmswitch.ui.SwitchTheme
import app.alarmswitch.ui.WidgetsScreen
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowToast

/** The page that shows every widget before it is on the home screen. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36, 37])
class WidgetsPageTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule val night = Night(june(7, 21, 10))

    @Before
    fun setUp() {
        compose.mainClock.autoAdvance = false
        night.with(MORNING)
    }

    private fun open() {
        val alarms = night.alarms
        compose.setContent { SwitchTheme(Shades(alarms.palette())) { WidgetsScreen(alarms, alarms.book.value) {} } }
        pass(100)
    }

    private fun pass(millis: Long) = compose.mainClock.advanceTimeBy(millis)

    private fun views() = compose.activity.window.decorView.let { (it as ViewGroup).descendants.toList() }

    /** How many of the three are films at the moment. */
    private fun films() = views().count { it::class.simpleName == "RemoteComposePlayer" }

    /** The words on the widgets that are not. */
    private fun words() = views().filterIsInstance<TextView>().filter { it.isShown }.map { "${it.text}" }

    private fun touch(widget: String) = compose.onNodeWithContentDescription("What $widget looks like").performClick()

    @Test
    fun `each widget moves once by itself, and again when it is touched`() {
        open()
        compose.onNodeWithText("Tap one to see how it moves", substring = true).assertExists()
        val before = words()
        assertEquals(0, films())
        pass(2200)
        assertEquals(3, films())
        pass(5000)
        assertEquals(0, films())
        assertEquals(before, words())
        touch("Alarm sun")
        pass(100)
        assertEquals(1, films())
        pass(5000)
        assertEquals(before, words())
    }

    /** On a phone that has trouble with films, a touch still shows what a widget looks like when it is switched. */
    private fun standsStill() {
        open()
        compose.onNodeWithText("Tap one to see how it changes", substring = true).assertExists()
        val before = words()
        assertTrue("Off" !in before)
        pass(5000)
        assertEquals(before, words())
        touch("Alarm sun")
        pass(100)
        assertEquals(0, films())
        assertEquals(1, words().count { it == "Off" })
        pass(5000)
        assertEquals(before, words())
    }

    @Test
    fun `on a phone that cannot make films, it shows the pictures`() {
        PhoneFilms.trouble = NoSuchMethodError("What film?")
        standsStill()
    }

    @Test
    fun `on a phone that cannot show them, too`() {
        PhoneFilms.shows = false
        standsStill()
    }

    @Test
    fun `on a phone that gives up in the middle of one, too`() {
        PhoneFilms.plays = false
        standsStill()
    }

    @Test
    fun `if a film fails nevertheless, the picture is there all the same`() {
        open()
        PhoneFilms.shows = false
        val before = words()
        pass(2200)
        assertEquals(0, films())
        // One on the sun, and the others on the week.
        assertTrue(words().count { it == "Off" } > 1)
        pass(5000)
        assertEquals(before, words())
    }

    @Test
    fun `Add asks the home screen, and says what to do if that cannot be asked`() {
        open()
        val phone = shadowOf(AppWidgetManager.getInstance(night.app))
        fun add() = compose.onAllNodesWithText("Add")[1].performScrollTo().performClick()
        phone.setRequestPinAppWidgetSupported(true)
        add()
        assertNull(ShadowToast.getLatestToast())
        phone.setRequestPinAppWidgetSupported(false)
        add()
        assertEquals("Touch and hold an empty place on your home screen, then tap Widgets.", ShadowToast.getTextOfLatestToast())
    }

    @Test
    fun `nothing here touches the alarms`() {
        open()
        val book = night.alarms.book.value
        listOf("Alarm switch", "Alarm sun", "Alarm week").forEach { touch(it); pass(1000) }
        assertEquals(book, night.alarms.book.value)
    }
}
