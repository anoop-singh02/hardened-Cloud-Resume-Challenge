package app.alarmswitch

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher.Companion.keyIsDefined
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import app.alarmswitch.core.Where
import app.alarmswitch.ring.After
import app.alarmswitch.ring.RingScreen
import app.alarmswitch.ring.RingService
import app.alarmswitch.ring.imUp
import app.alarmswitch.ui.Shades
import app.alarmswitch.ui.SwitchTheme
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** Every text on the screen that is cut off, broken in the middle of a word, or shares its place with another one. */
fun ComposeTestRule.unreadable(): List<String> {
    waitForIdle()
    val texts = onAllNodes(keyIsDefined(SemanticsActions.GetTextLayoutResult), useUnmergedTree = true).fetchSemanticsNodes().mapNotNull { node ->
        mutableListOf<TextLayoutResult>().takeIf(node.config[SemanticsActions.GetTextLayoutResult].action!!)?.let { node to it.single() }
    }.filter { (_, text) -> text.layoutInput.text.isNotEmpty() }
    fun window(node: SemanticsNode) = generateSequence(node) { it.parent }.last().id
    return texts.filter { (node, text) ->
        val words = text.layoutInput.text.text
        val broken = (0 until text.lineCount - 1).map(text::getLineEnd).any { words[it - 1].isLetterOrDigit() && words[it].isLetterOrDigit() }
        val lines = 0 until text.lineCount
        val fits = !text.multiParagraph.didExceedMaxLines && lines.all { text.getLineRight(it) - text.getLineLeft(it) <= node.size.width + 2 } &&
            text.getLineBottom(lines.last) <= node.size.height + 2
        val place = node.boundsInRoot.deflate(2f)
        broken || !fits || texts.any { (other) -> other.id != node.id && window(other) == window(node) && other.boundsInRoot.overlaps(place) }
    }.map { (_, text) -> text.layoutInput.text.text }
}

/** A morning on the alarm screen with the largest letters, on phones of every shape. What their bars take up is left out. */
@RunWith(RobolectricTestRunner::class)
class RingScreenTest {
    @get:Rule(order = 0) val sunday = Night(june(7, 21, 10))

    @get:Rule(order = 1) val compose = createComposeRule()

    private fun button(text: String) = compose.onNodeWithText(text)

    private fun placeOf(text: String): Rect = button(text).fetchSemanticsNode().boundsInRoot

    /** Give or take what rounding does. */
    private fun assertSamePlace(expected: Rect, actual: Rect) {
        val apart = maxOf((expected.topLeft - actual.topLeft).getDistance(), (expected.bottomRight - actual.bottomRight).getDistance())
        assertTrue(apart < 3, "$actual is not where $expected was")
    }

    /** The screen that has this button or says this. Everything on it can be seen at once, because nobody looks for more half asleep. */
    private fun look(text: String) {
        button(text).assertExists()
        assertEquals(emptyList(), compose.unreadable(), "the screen with \"$text\"")
        val screen = compose.onRoot().fetchSemanticsNode().size.height
        for (node in compose.onAllNodes(keyIsDefined(SemanticsProperties.Text), useUnmergedTree = true).fetchSemanticsNodes()) {
            val place = node.layoutInfo.coordinates.let { it.findRootCoordinates().localBoundingBoxOf(it, clipBounds = false) }
            assertTrue(place.top >= 0 && place.bottom <= screen, "${node.config[SemanticsProperties.Text]} is off the screen with \"$text\": $place")
        }
    }

    private fun nextRing() {
        sunday.nextRing()
        // The screen looks at the clock once a minute.
        compose.mainClock.advanceTimeBy(60_000)
    }

    private fun aMorning() {
        RuntimeEnvironment.setFontScale(2f)
        // The longest name there can be.
        sunday.with(MORNING.copy(name = "The early shift at the hospital downtown"))
        var said by mutableStateOf<After?>(null)
        compose.setContent { SwitchTheme(Shades(sunday.alarms.palette())) { RingScreen(said, onClose = {}) } }

        sunday.at(june(8, 5))
        said = sunday.alarms.imUp(Where.WIDGET)
        look("Switch off all 25?")
        look("Without an answer they stay on.")
        val keep = placeOf("Keep them on")
        val yes = placeOf("Yes")
        button("Keep them on").performClick()
        look("They stay on")

        nextRing()
        look("Next one at 6:05 AM, 24 left.")
        look("Rings once more at 6:10 AM")
        val stop = placeOf("Stop")
        val up = placeOf("I'm up")
        assertSamePlace(stop, keep)
        button("I'm up").performClick()
        look("Quiet until 6:10 AM")
        compose.waitUntil { sunday.rings().first() == june(8, 6, 10) }

        nextRing()
        look("22 more are set until 8:00 AM.")
        look("Without an answer they stay on.")
        assertSamePlace(stop, placeOf("Not yet"))
        assertSamePlace(yes, placeOf("Yes, I'm up"))
        assertFalse(yes.overlaps(stop), "Yes is not where Stop was")
        assertFalse(yes.overlaps(up), "Yes is not where I'm up was")
        button("Not yet").performClick()
        look("22 left until 8:00 AM.")
        assertFalse(placeOf("OK").overlaps(stop), "OK is not where Stop was")
        assertFalse(placeOf("I'm up").overlaps(stop), "I'm up is not where Stop was")
        val longer = placeOf("Sleep longer")
        assertFalse(longer.overlaps(stop), "Sleep longer is not where Stop was")
        assertFalse(longer.overlaps(up), "Sleep longer is not where I'm up was")
        button("Sleep longer").performClick()
        look("Sleep until")
        for (time in listOf("6:30 AM", "7:00 AM", "7:30 AM", "8:00 AM", "8:30 AM", "9:00 AM")) {
            for (place in listOf(stop, up, longer)) assertFalse(placeOf(time).overlaps(place), "$time is where a finger was before")
        }
        button("Cancel").performClick()
        look("22 left until 8:00 AM.")
        assertSamePlace(longer, placeOf("Sleep longer"))

        repeat(21) { nextRing() }
        look("One more at 8:00 AM.")
        button("I'm up").performClick()
        look("Then it rings one last time.")

        nextRing()
        look("Nothing else is set after this one.")
        button("Stop").performClick()
        look("That was the last one")
        button("Ring again").performClick()
        look("Rings again in 5 minutes")
        compose.waitUntil { sunday.rings().first() == june(8, 8, 5) }

        repeat(2) { nextRing() }
        button("I'm up").performClick()
        compose.waitUntil { sunday.rings().first() == june(9, 6, 10) }
        nextRing()
        button("Yes, I'm up").performSemanticsAction(SemanticsActions.OnClick)
        compose.waitUntil { sunday.rings().first() == june(10, 6) }
        look("The rest are off")

        nextRing()
        button("Stop").performClick()
        button("Sleep longer").performClick()
        button("7:00 AM").performClick()
        look("Rings again at 7:00 AM")
        compose.waitUntil { sunday.rings().first() == june(10, 7) }

        repeat(10) { nextRing() }
        button("I'm up").performClick()
        compose.waitUntil { sunday.rings().first() == june(10, 7, 55) }
        nextRing()
        look("One more is set, at 8:00 AM.")
        look("Without an answer it stays on.")
        assertSamePlace(stop, placeOf("Not yet"))

        sunday.with(MORNING.copy(end = MORNING.start))
        sunday.at(june(11, 5))
        RingService.stop(null)
        sunday.settle()
        said = sunday.alarms.imUp(Where.WIDGET)
        look("Switch off the 6:00 AM alarm?")
        button("Yes").performSemanticsAction(SemanticsActions.OnClick)
        look("It's off")
        compose.waitUntil { sunday.rings().first() == june(12, 6) }
    }

    @Test
    @Config(qualifiers = "w411dp-h838dp")
    fun `nothing is cut off on an upright phone`() = aMorning()

    @Test
    @Config(qualifiers = "w320dp-h638dp")
    fun `nor if everything on it is as large as it can be`() = aMorning()

    @Test
    @Config(qualifiers = "w866dp-h387dp-land")
    fun `nor if it lies on its side`() = aMorning()

    @Test
    @Config(qualifiers = "w662dp-h296dp-land")
    fun `nor with both`() = aMorning()
}
