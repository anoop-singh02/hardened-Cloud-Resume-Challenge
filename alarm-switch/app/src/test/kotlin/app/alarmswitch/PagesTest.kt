package app.alarmswitch

import android.content.Intent
import android.os.Build
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.core.view.WindowCompat
import app.alarmswitch.core.keepOff
import app.alarmswitch.ui.MainActivity
import kotlin.test.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** The way through the pages of the app. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36, 37])
class PagesTest {
    @get:Rule(order = 0) val night = Night(june(7, 21, 10))

    @get:Rule(order = 1) val compose = createAndroidComposeRule<MainActivity>()

    /** Whether the phone's own clock at the top is dark, as it has to be on something bright. */
    private fun darkClock(): Boolean {
        compose.waitForIdle()
        return compose.runOnUiThread { compose.activity.window.let { WindowCompat.getInsetsController(it, it.decorView).isAppearanceLightStatusBars } }
    }

    private fun visit(page: String, close: String, open: () -> Unit) {
        open()
        assertEquals(false, darkClock(), page)
        compose.onNodeWithContentDescription(close).performClick()
        assertEquals(true, darkClock(), "back from $page")
    }

    @Test
    fun `the clock at the top can be read on every page`() {
        assertEquals(false, darkClock(), "the very first page")
        night.with(MORNING)
        assertEquals(true, darkClock(), "the main page while it is lit")

        visit("settings", "Back") { compose.onNodeWithContentDescription("Settings").performClick() }
        visit("widgets", "Back") { compose.onNodeWithText("Choose a widget").performScrollTo().performClick() }
        visit("new alarms", "Close") { compose.onNodeWithText("Add more alarms").performScrollTo().performClick() }

        night.alarms.switch(false)
        assertEquals(false, darkClock(), "the main page while it is dark")
    }

    private fun nothingIsCutOff() {
        RuntimeEnvironment.setFontScale(2f)
        compose.activityRule.scenario.recreate()

        fun look(page: String) = assertEquals(emptyList(), compose.unreadable(), page)
        fun open(text: String) = compose.onAllNodesWithText(text).onFirst().performScrollTo().performClick()
        fun tap(what: String) = compose.onNodeWithContentDescription(what).performClick()
        fun answer(text: String) = compose.onNodeWithText(text).performClick()

        look("the very first page")
        night.with(MORNING)
        look("the main page")
        night.alarms.switch(false)
        look("the main page while they are off")
        night.alarms.change { now, _ -> keepOff(now) }
        look("the main page while they are off for good")
        night.alarms.switch(true)
        tap("Settings")
        look("settings")
        tap("Back")
        open("Choose a widget")
        look("widgets")
        tap("Back")

        open("Switch off until a date")
        look("the calendar")
        compose.onNode(hasScrollAction() and hasAnyDescendant(hasText("First day your alarms should ring again"))).assertExists()
        answer("Cancel")
        open("Add more alarms")
        look("new alarms")
        open("First alarm")
        // The clock is Android's own. It draws these two a little larger than their buttons.
        assertEquals(emptyList(), compose.unreadable() - setOf("AM", "PM"), "the clock")
        answer("Cancel")
        tap("Close")
        open("6:00 to 8:00 AM")
        look("a set")
        tap("Delete these alarms")
        look("deleting it")
        answer("Cancel")
        tap("Close")

        night.nextRing()
        night.tap(TapReceiver.STOP)
        look("the main page while a morning is under way")
        tap("Alarms for today")
        look("the question")
        answer("Keep them on")
        open("The 6:00 AM alarm rang.")
        look("what happened")
    }

    @Test
    fun `nothing is cut off with the largest letters`() = nothingIsCutOff()

    @Test
    @Config(sdk = [37], qualifiers = "w320dp-h714dp")
    fun `nor if everything is as large as it can be`() = nothingIsCutOff()

    @Test
    @Config(sdk = [37], qualifiers = "w918dp-h411dp-land")
    fun `nor on a phone that lies on its side`() = nothingIsCutOff()

    @Test
    fun `what is shared says all that helps to find out what went wrong`() {
        night.with(MORNING)
        night.event(Intent.ACTION_MY_PACKAGE_REPLACED)
        night.nextRing()
        night.tap(TapReceiver.STOP)
        compose.onNodeWithText("rang", substring = true).performScrollTo().performClick()
        compose.onNodeWithText("Share").performClick()
        val letter = shadowOf(compose.activity).nextStartedActivity.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)!!
        assertEquals(
            """
            Alarm Switch ${BuildConfig.VERSION_NAME}, ${Build.MODEL}, Android ${Build.VERSION.RELEASE} ${Build.ID}
            Widgets: can move

            Today
            6:00 AM  Rang for 1 s, stopped on the widget.

            Yesterday
            9:10:00 PM  Alarm times changed in the app.
            9:10:00 PM  The app updated itself. This is version ${BuildConfig.VERSION_NAME}.
            """.trimIndent(),
            letter.getStringExtra(Intent.EXTRA_TEXT),
        )
    }
}
