package app.alarmswitch

import android.content.Intent
import android.os.Build
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsMatcher.Companion.keyIsDefined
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

    /** Every text on the page that is cut off, or broken in the middle of a word. */
    private fun cutOff(): List<String> {
        compose.waitForIdle()
        return compose.onAllNodes(keyIsDefined(SemanticsActions.GetTextLayoutResult), useUnmergedTree = true).fetchSemanticsNodes().mapNotNull { node ->
            val text = buildList { node.config[SemanticsActions.GetTextLayoutResult].action!!(this) }.singleOrNull() ?: return@mapNotNull null
            val words = text.layoutInput.text.text
            val broken = (0 until text.lineCount - 1).map(text::getLineEnd).any { words[it - 1].isLetterOrDigit() && words[it].isLetterOrDigit() }
            val lines = 0 until text.lineCount
            val fits = !text.multiParagraph.didExceedMaxLines && lines.all { text.getLineRight(it) - text.getLineLeft(it) <= node.size.width + 2 } &&
                text.getLineBottom(lines.last) <= node.size.height + 2
            words.takeIf { broken || !fits }
        }
    }

    @Test
    fun `nothing is cut off with the largest letters`() {
        RuntimeEnvironment.setFontScale(2f)
        compose.activityRule.scenario.recreate()
        assertEquals(emptyList(), cutOff(), "the very first page")
        night.with(MORNING)
        assertEquals(emptyList(), cutOff(), "the main page")
        night.alarms.switch(false)
        assertEquals(emptyList(), cutOff(), "the main page while they are off")
        night.alarms.switch(true)

        fun visit(page: String, close: String, open: () -> Unit) {
            open()
            assertEquals(emptyList(), cutOff(), page)
            compose.onNodeWithContentDescription(close).performClick()
        }
        visit("settings", "Back") { compose.onNodeWithContentDescription("Settings").performClick() }
        visit("widgets", "Back") { compose.onNodeWithText("Choose a widget").performScrollTo().performClick() }
        visit("new alarms", "Close") { compose.onNodeWithText("Add more alarms").performScrollTo().performClick() }
        night.nextRing()
        night.tap(TapReceiver.STOP)
        visit("what happened", "Back") { compose.onNodeWithText("rang", substring = true).performScrollTo().performClick() }
    }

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
