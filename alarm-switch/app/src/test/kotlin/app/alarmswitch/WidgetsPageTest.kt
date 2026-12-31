package app.alarmswitch

import android.appwidget.AppWidgetManager
import android.content.Intent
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
import androidx.lifecycle.Lifecycle
import app.alarmswitch.ui.Shades
import app.alarmswitch.ui.SwitchTheme
import app.alarmswitch.ui.WidgetsScreen
import app.alarmswitch.widget.Kind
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

    /** What holds the widgets, in the order of [Kind]. */
    private fun frames() = views().filter { it.parent::class.simpleName == "ViewFactoryHolder" }

    /** Those that are films at the moment. */
    private fun films() = frames().zip(Kind.entries).filter { (frame, _) -> (frame as ViewGroup).getChildAt(0)::class.simpleName == "RemoteComposePlayer" }.map { it.second }

    /** The words on the widgets that are not. */
    private fun words() = views().filterIsInstance<TextView>().filter { it.isShown }.map { "${it.text}" }

    private fun find(kind: Kind) = compose.onNodeWithContentDescription("What ${night.app.getString(kind.title)} looks like").also {
        compose.mainClock.autoAdvance = true
        it.performScrollTo()
        compose.mainClock.autoAdvance = false
    }

    private fun touch(kind: Kind) {
        find(kind).performClick()
        pass(100)
    }

    @Test
    fun `each widget moves once by itself as soon as it can be seen, and again when it is touched`() {
        open()
        compose.onNodeWithText("Tap one to see how it moves", substring = true).assertExists()
        assertEquals(Kind.entries.size, frames().size)
        assertEquals(emptyList(), films())
        val before = words()
        val began = mutableListOf<Kind>()
        var last = films()
        fun watch(millis: Int) {
            repeat(millis / 200) {
                pass(200)
                val now = films()
                began += now - last.toSet()
                last = now
            }
        }
        for (kind in Kind.entries) {
            find(kind)
            watch(if (kind in began) 0 else 3000)
            assertTrue(kind in began, "$kind")
        }
        watch(6000)
        assertEquals(Kind.entries.toList(), began.toList())
        assertEquals(emptyList(), films())
        assertEquals(before, words())

        touch(Kind.DIAL)
        assertEquals(listOf(Kind.DIAL), films())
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
        changesPlainly()
    }

    private fun changesPlainly() {
        val before = words()
        touch(Kind.DIAL)
        assertEquals(emptyList(), films())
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
        changesPlainly()
    }

    private fun add(possible: Boolean = true) {
        shadowOf(AppWidgetManager.getInstance(night.app)).setRequestPinAppWidgetSupported(possible)
        compose.onAllNodesWithText("Add")[1].performScrollTo().performClick()
    }

    /** What the home screen shows can lie on top of the page, or take its place. */
    private fun comeBackFrom(state: Lifecycle.State) = with(compose.activityRule.scenario) {
        moveToState(state)
        moveToState(Lifecycle.State.RESUMED)
    }

    /** What has been opened since the last time. */
    private fun opened(): Set<String>? = shadowOf(compose.activity).nextStartedActivity?.categories

    @Test
    fun `Add asks the home screen, and says what to do if that cannot be asked`() {
        open()
        add()
        assertNull(ShadowToast.getLatestToast())
        add(possible = false)
        assertEquals("Touch and hold an empty place on your home screen, then tap Widgets.", ShadowToast.getTextOfLatestToast())
    }

    @Test
    fun `the home screen opens once it has the new one and its question is out of the way, each time`() {
        open()
        repeat(2) {
            add()
            assertNull(opened())
            comeBackFrom(Lifecycle.State.STARTED)
            pass(900)
            assertNull(opened())
            pass(200)
            assertEquals(setOf(Intent.CATEGORY_HOME), opened())
            // Whoever wants more finds the page as it was.
            comeBackFrom(Lifecycle.State.CREATED)
            pass(5000)
            assertNull(opened())
        }
    }

    @Test
    fun `it does not open in the middle of the next question, but after it, whatever the answer is`() {
        open()
        add()
        comeBackFrom(Lifecycle.State.STARTED)
        pass(500)
        PhoneWidgets.wanted = false
        add()
        pass(5000)
        assertNull(opened())
        comeBackFrom(Lifecycle.State.STARTED)
        pass(1100)
        assertEquals(setOf(Intent.CATEGORY_HOME), opened())
    }

    @Test
    fun `the page stays for whoever changes their mind, and for whoever goes elsewhere or pulls it to its place and comes back later`() {
        open()
        PhoneWidgets.wanted = false
        add()
        comeBackFrom(Lifecycle.State.STARTED)
        pass(5000)
        assertNull(opened())
        PhoneWidgets.wanted = true
        add()
        comeBackFrom(Lifecycle.State.CREATED)
        pass(5000)
        assertNull(opened())
        add()
        comeBackFrom(Lifecycle.State.STARTED)
        pass(500)
        compose.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        pass(5000)
        compose.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        pass(5000)
        assertNull(opened())
        add(possible = false)
        comeBackFrom(Lifecycle.State.STARTED)
        pass(5000)
        assertNull(opened())
    }

    @Test
    fun `nothing here touches the alarms`() {
        open()
        val book = night.alarms.book.value
        Kind.entries.forEach { touch(it); pass(1000) }
        assertEquals(book, night.alarms.book.value)
    }
}
