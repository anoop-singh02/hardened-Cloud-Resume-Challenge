package app.alarmswitch

import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.core.view.WindowCompat
import app.alarmswitch.ui.MainActivity
import kotlin.test.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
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
}
