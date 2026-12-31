package app.alarmswitch

import android.content.Intent
import android.os.Build
import androidx.activity.compose.setContent
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.LocalSaveableStateRegistry
import androidx.compose.runtime.saveable.SaveableStateRegistry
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
import androidx.test.platform.app.InstrumentationRegistry
import app.alarmswitch.core.keepOff
import app.alarmswitch.ui.MainActivity
import app.alarmswitch.ui.Pages
import app.alarmswitch.ui.Shades
import app.alarmswitch.ui.SwitchTheme
import app.alarmswitch.widget.openApp
import kotlin.test.assertEquals
import kotlin.test.assertFalse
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

    private fun open(text: String) = compose.onAllNodesWithText(text).onFirst().performScrollTo().performClick()

    private fun tap(what: String) = compose.onNodeWithContentDescription(what).performClick()

    @Test
    fun `the phone's own clock at the top is white on every page, because all of them are dark there`() {
        fun look(page: String) {
            compose.waitForIdle()
            val dark = compose.runOnUiThread { compose.activity.window.let { WindowCompat.getInsetsController(it, it.decorView).isAppearanceLightStatusBars } }
            assertFalse(dark, page)
        }
        look("the very first page")
        night.with(MORNING)
        look("the main page")
        open("More")
        look("the page with the rest")
        tap("Back")
        night.alarms.switch(false)
        look("the main page while they are off")
    }

    @Test
    fun `each page leads back to where it was opened`() {
        night.with(MORNING)
        fun back() = compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        fun isOpen(page: String) = compose.onNodeWithText(page).assertExists()

        open("Change time")
        isOpen("First alarm tomorrow")
        back()
        isOpen("Change time")
        for (way in listOf({ tap("Back") }, ::back)) {
            open("More")
            for ((page, title) in listOf("Settings" to "Updates", "Widgets" to "Alarm dial", "Add more alarms" to "New alarms", "6:00 to 8:00 AM" to "Change alarms")) {
                if (page == "Add more alarms") tap(page) else open(page)
                isOpen(title)
                if (title.endsWith("alarms")) back() else way()
                isOpen("Next 7 days")
            }
            way()
            isOpen("Change time")
        }
    }

    @Test
    fun `a widget opens the main page, and the icon the page that was left open`() {
        night.with(MORNING)
        val widget = shadowOf(openApp(night.app)).savedIntent
        val icon = night.app.packageManager.getLaunchIntentForPackage(night.app.packageName)!!
        fun come(way: Intent) = compose.runOnUiThread { InstrumentationRegistry.getInstrumentation().callActivityOnNewIntent(compose.activity, way) }
        fun isOpen(page: String) = compose.onNodeWithText(page).assertExists()

        open("More")
        open("Widgets")
        come(icon)
        isOpen("Alarm dial")
        repeat(2) {
            come(widget)
            isOpen("Change time")
            open("More")
            open("6:00 to 8:00 AM")
            come(widget)
            isOpen("Change alarms")
            tap("Close")
            isOpen("Next 7 days")
        }
    }

    /** All that is left of the open pages if version 1.2 was open when this one took its place: the last one, not the way there. */
    private class LeftOpen(private var page: String?) : SaveableStateRegistry by SaveableStateRegistry(null, { true }) {
        override fun consumeRestored(key: String) = page?.let { mutableStateOf(it) }.also { page = null }
    }

    @Test
    fun `a page that version 1 2 left open leads back to the main page`() {
        night.with(MORNING)
        for ((page, title) in listOf("settings" to "Updates", "widgets" to "Alarm dial", "record" to "What happened", "edit:1" to "Change alarms")) for (byHand in listOf(true, false)) {
            compose.runOnUiThread {
                compose.activity.setContent {
                    key(page, byHand) {
                        CompositionLocalProvider(LocalSaveableStateRegistry provides remember { LeftOpen(page) }) {
                            SwitchTheme(remember { Shades(night.alarms.palette()) }) { Pages(night.alarms, night.alarms.book.collectAsState().value) }
                        }
                    }
                }
            }
            compose.onNodeWithText(title).assertExists(page)
            if (byHand) tap(if (title == "Change alarms") "Close" else "Back") else compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
            compose.onNodeWithText("Change time").assertExists("back from $page")
        }
    }

    private fun nothingIsCutOff() {
        RuntimeEnvironment.setFontScale(2f)
        compose.activityRule.scenario.recreate()

        fun look(page: String, but: Set<String> = emptySet()) = assertEquals(emptyList(), compose.unreadable() - but, page)
        // The clock is Android's own. It draws these two a little larger than their buttons.
        fun lookAtClock() = look("the clock", but = setOf("AM", "PM"))
        fun answer(text: String) = compose.onNodeWithText(text).performClick()

        look("the very first page")
        night.with(MORNING)
        look("the main page")
        open("Change time")
        look("times to choose from")
        open("Another time")
        lookAtClock()
        answer("Cancel")
        open("7:00 AM")
        compose.waitUntil(5000) { night.rings().first() == june(8, 7) }
        look("the main page with another time")
        night.alarms.switch(false)
        look("the main page while they are off")
        night.alarms.change { now, _ -> keepOff(now) }
        look("the main page while they are off for good")
        night.alarms.switch(true)

        open("More")
        look("the page with the rest")
        open("Switch off for longer")
        look("switching off for longer")
        open("Until a date")
        look("the calendar")
        compose.onNode(hasScrollAction() and hasAnyDescendant(hasText("First day your alarms should ring again"))).assertExists()
        answer("Cancel")
        open("Widgets")
        look("widgets")
        tap("Back")
        open("Settings")
        look("settings")
        for (setting in listOf("When you switch off", "Evening reminder", "Color", "Test alarm", "Phone settings", "Updates")) {
            open(setting)
            look(setting)
        }
        tap("Back")

        compose.onNodeWithContentDescription("Add more alarms").performScrollTo().performClick()
        look("new alarms")
        for (detail in listOf("Loudness", "Sound", "If you don't answer", "Name")) {
            open(detail)
            look(detail)
        }
        open("First alarm")
        lookAtClock()
        answer("Cancel")
        tap("Close")
        open("6:00 to 8:00 AM")
        look("a set")
        tap("Delete these alarms")
        look("deleting it")
        answer("Cancel")
        tap("Close")
        tap("Back")

        night.nextRing()
        night.tap(TapReceiver.STOP)
        look("the main page while a morning is under way")
        fun touchTheSwitch() = compose.onNodeWithContentDescription("Alarms for today").performScrollTo().performClick()
        touchTheSwitch()
        look("the question")
        answer("Yes, I'm up")
        compose.waitUntil(5000) { night.rings().first() == june(8, 7, 10) }
        look("the main page while it is quiet")
        touchTheSwitch()
        look("the question after that")
        answer("Keep them on")
        open("More")
        open("What happened")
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
        open("More")
        open("What happened")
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
