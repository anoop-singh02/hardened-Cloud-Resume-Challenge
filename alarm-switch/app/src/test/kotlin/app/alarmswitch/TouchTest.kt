package app.alarmswitch

import android.graphics.Rect
import android.os.Parcelable
import android.os.SystemClock
import android.util.SizeF
import android.util.SparseArray
import android.view.MotionEvent
import android.view.View
import android.widget.TextView
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import app.alarmswitch.core.Where
import app.alarmswitch.ring.After
import app.alarmswitch.ring.RingActivity
import app.alarmswitch.ring.RingScreen
import app.alarmswitch.ring.RingService
import app.alarmswitch.ring.imUp
import app.alarmswitch.ui.HomeScreen
import app.alarmswitch.ui.Shades
import app.alarmswitch.ui.SwitchTheme
import java.time.Instant
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

/** What half-asleep fingers do, and that it never costs more than the alarm that is ringing. */
@RunWith(RobolectricTestRunner::class)
class TouchTest {
    @get:Rule val compose = createComposeRule()

    @get:Rule val night = Night(june(7, 21, 10))

    private var closed = false

    private fun show(content: @Composable () -> Unit) {
        compose.setContent { SwitchTheme(Shades(night.alarms.palette())) { content() } }
        wait(1)
    }

    /** The first alarm of the morning, on the alarm screen. */
    private fun ring() {
        night.with(MORNING)
        night.nextRing()
        show { RingScreen(onClose = { closed = true }) }
    }

    private fun wait(seconds: Int) = compose.mainClock.advanceTimeBy(seconds * 1000L)

    private fun button(text: String): SemanticsNodeInteraction = compose.onNodeWithText(text)

    private fun placeOf(text: String): Offset = button(text).fetchSemanticsNode().boundsInRoot.center

    /** Keeps a finger on the screen, wherever that is by now. */
    private fun hold(place: Offset, seconds: Int) {
        compose.onAllNodes(isRoot()).onFirst().performTouchInput { down(place) }
        wait(seconds)
        compose.onAllNodes(isRoot()).onFirst().performTouchInput { up() }
        wait(1)
    }

    private fun theRestAreOn() = night.rings().first() == june(8, 6, 5)

    private fun nextIsAt(time: Instant) = compose.waitUntil(5000) { night.rings().first() == time }

    /** "I'm up" at 6:00, and the alarm at 6:10 that asks whether that is true. */
    private fun ringToAsk() {
        ring()
        button("I'm up").performClick()
        nextIsAt(june(8, 6, 10))
        wait(9)
        assertTrue(closed)
        night.nextRing()
        wait(1)
    }

    @Test
    fun `a thumb that comes down on Stop again, and stays there, changes nothing`() {
        ring()
        val place = placeOf("Stop")
        button("Stop").performClick()
        assertNull(RingService.ringing.value)
        repeat(3) { hold(place, seconds = 2) }
        assertTrue(theRestAreOn())
    }

    @Test
    fun `a thumb that stays on Stop only stops this one`() {
        ring()
        hold(placeOf("Stop"), seconds = 5)
        assertNull(RingService.ringing.value)
        assertTrue(theRestAreOn())
    }

    // On 31 December 2026 a slip ended a morning, and nobody woke up.

    @Test
    fun `I'm up only makes it quiet, and then an alarm asks`() {
        ring()
        button("Rings once more at 6:10 AM").assertExists()
        button("I'm up").performClick()
        assertNull(RingService.ringing.value)
        nextIsAt(june(8, 6, 10))
        button("Quiet until 6:10 AM").assertExists()
        button("Then it rings once more and asks if you're really up.").assertExists()
        night.settle()
        assertEquals("6:00:00 AM  \"I'm up\" on the alarm screen, quiet until 6:10 AM.", night.record().last())

        night.nextRing()
        wait(1)
        button("Are you up?").assertExists()
        button("22 more are set until 8:00 AM.").assertExists()
        button("Not yet").performClick()
        assertNull(RingService.ringing.value)
        wait(1)
        button("22 left until 8:00 AM.").assertExists()
        assertEquals(List(22) { june(8, 6, 15).plusSeconds(300L * it) } + june(9, 6), List(23) { night.nextRing() })
    }

    @Test
    fun `whoever sleeps through the question is woken five minutes later`() {
        ringToAsk()
        wait(200)
        assertEquals(june(8, 6, 15), night.nextRing())
        wait(1)
        button("6:15 AM alarm").assertExists()
        button("I'm up").assertExists()
        assertEquals(21 + 25, night.rings().count { it < june(10, 0) })
    }

    @Test
    fun `touching I'm up again, or where Stop was, changes nothing`() {
        ring()
        val stop = placeOf("Stop")
        val up = placeOf("I'm up")
        button("I'm up").performClick()
        nextIsAt(june(8, 6, 10))
        wait(1)
        hold(up, seconds = 2)
        hold(stop, seconds = 2)
        assertTrue(closed)

        // The same thumb, ten minutes later.
        night.nextRing()
        wait(1)
        repeat(3) { hold(up, seconds = 2) }
        assertEquals(june(8, 6, 10), RingService.ringing.value?.at)
        hold(stop, seconds = 2)
        assertNull(RingService.ringing.value)
        assertEquals(june(8, 6, 15), night.rings().first())
    }

    @Test
    fun `sleeping longer takes two taps, and a thumb that stays where it was makes neither`() {
        ring()
        val stop = placeOf("Stop")
        button("Stop").performClick()
        repeat(2) { hold(stop, seconds = 2) }
        val longer = placeOf("Sleep longer")
        button("Sleep longer").performClick()
        wait(1)
        repeat(2) { hold(longer, seconds = 2); hold(stop, seconds = 2) }
        button("Sleep until").assertExists()
        assertTrue(theRestAreOn())

        button("7:00 AM").performClick()
        compose.waitUntil(5000) { night.rings().first() == june(8, 7) }
        button("Rings again at 7:00 AM").assertExists()
        night.settle()
        assertEquals(listOf("Next alarm at 7:00 AM"), night.notices())
        assertEquals("6:00:00 AM  11 alarms switched off on the alarm screen: 6:05 to 6:55 AM.", night.record().last())
        wait(6)
        assertTrue(closed)
    }

    @Test
    fun `whoever falls asleep before saying until when is woken as usual`() {
        ring()
        button("Stop").performClick()
        wait(1)
        button("Sleep longer").performClick()
        wait(25)
        assertFalse(closed)
        wait(6)
        assertTrue(closed)
        assertTrue(theRestAreOn())
        night.settle()
        assertEquals(listOf("Next alarm at 6:05 AM"), night.notices())
    }

    @Test
    fun `a question nobody answers goes away and leaves everything on`() {
        night.with(MORNING)
        var said by mutableStateOf<After?>(null)
        show { RingScreen(said, onClose = { closed = true }) }
        fun nobodyAnswers(where: Where) {
            closed = false
            said = night.alarms.imUp(where)
            compose.waitForIdle()
            wait(25)
            assertFalse(closed)
            wait(6)
            assertTrue(closed)
        }

        // Somebody has touched the widget in the middle of the night.
        night.at(june(8, 4))
        nobodyAnswers(Where.WIDGET)
        assertEquals(june(8, 6), night.rings().first())

        // And said "I'm up" to the alarm that asks, but not on the alarm screen.
        night.nextRing()
        night.alarms.up(Where.WIDGET)
        assertEquals(june(8, 6, 10), night.nextRing())
        nobodyAnswers(Where.NOTIFICATION)
        assertNull(RingService.ringing.value)
        assertEquals(june(8, 6, 15), night.rings().first())
    }

    @Test
    fun `it takes a held yes to switch off the rest`() {
        ringToAsk()
        val yes = placeOf("Yes, I'm up")
        button("Yes, I'm up").performTouchInput { down(center); up() }
        wait(2)
        assertEquals(june(8, 6, 10), RingService.ringing.value?.at)
        hold(yes, seconds = 2)
        nextIsAt(june(9, 6))
        assertNull(RingService.ringing.value)
        button("The rest are off").assertExists()
        night.settle()
        assertEquals("6:10:00 AM  22 alarms switched off on the alarm screen: 6:15 to 8:00 AM.", night.record().last())
    }

    @Test
    fun `before the first alarm, the widget asks, and only a held yes counts`() {
        night.with(MORNING)
        night.at(june(8, 5, 50))
        var said by mutableStateOf<After?>(night.alarms.imUp(Where.WIDGET))
        show { RingScreen(said, onClose = { closed = true }) }
        button("Switch off all 25?").assertExists()
        button("Yes").performTouchInput { down(center); up() }
        wait(2)
        button("Keep them on").performClick()
        wait(1)
        button("They stay on").assertExists()
        assertEquals(june(8, 6), night.rings().first())

        said = night.alarms.imUp(Where.WIDGET)
        wait(1)
        hold(placeOf("Yes"), seconds = 2)
        nextIsAt(june(9, 6))
        button("They're off").assertExists()
        night.settle()
        assertEquals("5:50:00 AM  25 alarms switched off on the widget: 6:00 to 8:00 AM.", night.record().last())
    }

    @Test
    fun `the first alarm comes before an open question`() {
        night.with(MORNING)
        night.at(june(8, 5, 59, 50))
        show { RingScreen(night.alarms.imUp(Where.WIDGET), onClose = { closed = true }) }
        button("Switch off all 25?").assertExists()
        night.nextRing()
        wait(1)
        button("6:00 AM alarm").assertExists()
        button("Stop").performClick()
        wait(1)
        compose.onAllNodesWithText("Switch off all 25?").assertCountEquals(0)
        button("24 left until 8:00 AM.").assertExists()
        assertTrue(theRestAreOn())
    }

    @Test
    fun `an alarm that comes a little early can be answered as any other`() {
        night.with(MORNING)
        show { RingScreen(onClose = { closed = true }) }
        night.nextRing(early = 20)
        wait(1)
        button("Rings once more at 6:10 AM").assertExists()
        button("I'm up").performClick()
        // Android also has the one once more that it was early with.
        compose.waitUntil(5000) { night.rings().take(2) == listOf(june(8, 6), june(8, 6, 10)) }
        night.settle()
        button("Quiet until 6:10 AM").assertExists()
        night.nextRing()
        assertNull(RingService.ringing.value)

        night.nextRing(early = 20)
        wait(1)
        button("Are you up?").assertExists()
        hold(placeOf("Yes, I'm up"), seconds = 2)
        nextIsAt(june(9, 6))
    }

    private val switch get() = compose.onNodeWithContentDescription("Alarms for today")

    private fun openTheApp() = show {
        val book by night.alarms.book.collectAsState()
        HomeScreen(night.alarms, book, {}, {}, {})
    }

    @Test
    fun `in the app, the switch asks twice while a morning is under way`() {
        night.with(MORNING)
        night.nextRing()
        night.tap(TapReceiver.STOP)
        night.at(june(8, 6, 1))
        openTheApp()
        switch.performClick()
        wait(1)
        button("Are you up?").assertExists()
        button("It stays quiet until 6:15 AM. Then it rings once more and asks if you're really up.").assertExists()
        button("Not yet").performClick()
        wait(1)
        assertTrue(theRestAreOn())

        switch.performClick()
        wait(1)
        button("Yes, I'm up").performClick()
        nextIsAt(june(8, 6, 15))
        wait(1)
        button("At 6:15 it asks if you're really up.").assertExists()

        // Whoever does not want to be asked any more says so again.
        switch.performClick()
        wait(1)
        button("Switch off the other 22?").assertExists()
        button("Keep them on").performClick()
        wait(1)
        assertEquals(june(8, 6, 15), night.rings().first())
        switch.performClick()
        wait(1)
        button("Yes, I'm up").performClick()
        nextIsAt(june(9, 6))
        assertEquals("6:01:00 AM  22 alarms switched off in the app: 6:15 to 8:00 AM.", night.record().last())
    }

    @Test
    fun `in the app, the switch asks before a morning begins, but not the evening before`() {
        night.with(MORNING)
        night.at(june(8, 5, 30))
        openTheApp()
        switch.performClick()
        wait(1)
        button("Switch off all 25?").assertExists()
        button("Keep them on").performClick()
        wait(1)
        assertEquals(june(8, 6), night.rings().first())
        switch.performClick()
        wait(1)
        button("Switch off").performClick()
        nextIsAt(june(9, 6))

        night.at(june(8, 21))
        wait(61)
        compose.onNodeWithContentDescription("Alarms for tomorrow").performClick()
        nextIsAt(june(10, 6))
    }

    @Test
    fun `a question from before the first alarm is gone once that has rung`() {
        night.with(MORNING)
        night.at(june(8, 5, 59, 30))
        openTheApp()
        switch.performClick()
        wait(1)
        button("Switch off all 25?").assertExists()
        night.nextRing()
        night.tap(TapReceiver.STOP)
        wait(61)
        compose.onAllNodesWithText("Yes, I'm up").assertCountEquals(0)
        compose.onAllNodesWithText("Switch off").assertCountEquals(0)
        assertTrue(theRestAreOn())
    }

    /** The widget one row high, as the home screen shows it. */
    private fun widget() = night.widget(SizeF(373f, 98f))

    private fun View.switch(): View = findViewById(R.id.flip)

    private fun isOn() = widget().isOn

    private val View.isOn get() = switch().stateDescription == "On"

    /** Moves a finger over the switch, from its middle by [x] and [y], in pixels. */
    private fun View.swipe(x: Int, y: Int) {
        val area = Rect()
        switch().getGlobalVisibleRect(area)
        val began = SystemClock.uptimeMillis()
        for (step in 0..10) {
            val action = when (step) {
                0 -> MotionEvent.ACTION_DOWN
                10 -> MotionEvent.ACTION_UP
                else -> MotionEvent.ACTION_MOVE
            }
            val place = area.exactCenterX() + area.width() / 4 + x * step / 10f to area.exactCenterY() + y * step / 10f
            dispatchTouchEvent(MotionEvent.obtain(began, began + step * 10, action, place.first, place.second, 0))
        }
        night.settle()
    }

    @Test
    fun `a tap on the widget's switch flips it`() {
        night.with(MORNING)
        assertTrue(isOn())
        widget().swipe(0, 0)
        assertEquals(june(9, 6), night.rings().first())
        assertFalse(isOn())
        widget().swipe(0, 0)
        assertEquals(june(8, 6), night.rings().first())
    }

    @Test
    fun `two rows high, it can also keep them off`() {
        night.with(MORNING)
        fun widget() = night.widget(SizeF(373f, 204f))
        fun View.keepOff(): View = findViewById(R.id.keep_off)
        assertFalse(widget().keepOff().isShown)

        assertTrue(widget().findViewById<View>(R.id.flip).performClick())
        night.settle()
        assertEquals(june(9, 6), night.rings().first())
        assertTrue(widget().keepOff().isShown)

        assertTrue(widget().keepOff().performClick())
        night.settle()
        assertEquals(emptyList(), night.rings())
        assertFalse(widget().keepOff().isShown)
    }

    @Test
    fun `a swipe that starts on the widget's switch does not flip it`() {
        night.with(MORNING)
        for ((x, y) in listOf(-600 to 0, 600 to 0, 0 to -600, -200 to -600)) {
            val widget = widget()
            widget.swipe(x, y)
            assertTrue(widget.isOn)
            assertEquals(june(8, 6), night.rings().first())
        }
    }

    @Test
    fun `a home screen that starts again does not flip the switch`() {
        night.with(MORNING)
        night.alarms.switch(false)
        val seen = SparseArray<Parcelable>()
        widget().saveHierarchyState(seen)
        night.alarms.switch(true)

        val widget = widget()
        widget.restoreHierarchyState(seen)
        night.settle()
        assertTrue(widget.isOn)
        assertEquals(june(8, 6), night.rings().first())
    }

    @Test
    fun `after Stop, the widget has no switch until the morning is over`() {
        night.with(MORNING)
        fun hasSwitch() = widget().switch().isShown
        assertTrue(hasSwitch())
        night.nextRing()
        assertFalse(hasSwitch())
        night.tap(TapReceiver.STOP)
        assertFalse(hasSwitch())
        assertEquals("I'm up", widget().findViewById<TextView>(R.id.pill).text)
        night.alarms.up(Where.WIDGET)
        assertFalse(hasSwitch())
        night.at(june(8, 8, 1))
        assertTrue(hasSwitch())
    }

    @Test
    fun `from three hours before the first alarm, a tap on the widget only opens the question`() {
        night.with(MORNING)
        for (time in listOf(june(8, 3), june(8, 5, 59))) {
            night.at(time)
            assertTrue(widget().switch().isShown)
            widget().swipe(0, 0)
            assertTrue(shadowOf(night.app).nextStartedActivity.filterEquals(shadowOf(RingActivity.ask(night.app, Where.WIDGET)).savedIntent))
            assertTrue(isOn())
            assertEquals(june(8, 6), night.rings().first())
        }
    }
}
