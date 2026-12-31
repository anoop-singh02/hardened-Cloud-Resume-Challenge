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
import app.alarmswitch.ring.Asked
import app.alarmswitch.ring.RingScreen
import app.alarmswitch.ring.RingService
import app.alarmswitch.ui.HomeScreen
import app.alarmswitch.ui.Shades
import app.alarmswitch.ui.SwitchTheme
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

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

    @Test
    fun `touching I'm up again, or where Stop was, keeps the rest on`() {
        ring()
        val stop = placeOf("Stop")
        val up = placeOf("I'm up")
        button("I'm up").performClick()
        assertNull(RingService.ringing.value)
        wait(1)
        repeat(3) { hold(up, seconds = 2) }
        button("Switch off the other 24?").assertExists()
        hold(stop, seconds = 2)
        button("They stay on").assertExists()
        assertTrue(theRestAreOn())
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
    fun `a question nobody answers goes away and leaves the rest on`() {
        night.with(MORNING)
        night.nextRing()
        night.tap(TapReceiver.STOP)
        show { RingScreen(Asked(Where.WIDGET), onClose = { closed = true }) }
        wait(25)
        assertFalse(closed)
        wait(6)
        assertTrue(closed)
        assertTrue(theRestAreOn())
    }

    @Test
    fun `it takes a held yes to switch off the rest`() {
        ring()
        button("I'm up").performClick()
        wait(1)
        val yes = placeOf("Yes, I'm up")
        button("Yes, I'm up").performTouchInput { down(center); up() }
        wait(2)
        assertTrue(theRestAreOn())
        hold(yes, seconds = 2)
        compose.waitUntil(5000) { night.rings().first() == june(9, 6) }
        button("The rest are off").assertExists()
        assertEquals("6:00:00 AM  24 alarms switched off on the alarm screen: 6:05 to 8:00 AM.", night.record().last())
    }

    @Test
    fun `the next alarm comes before an open question`() {
        ring()
        button("I'm up").performClick()
        wait(1)
        night.nextRing()
        wait(1)
        button("6:05 AM alarm").assertExists()
        button("Stop").performClick()
        wait(1)
        compose.onAllNodesWithText("Switch off the other 23?").assertCountEquals(0)
        button("23 left until 8:00 AM.").assertExists()
    }

    @Test
    fun `in the app, the switch asks while a morning is under way`() {
        night.with(MORNING)
        night.nextRing()
        night.tap(TapReceiver.STOP)
        night.at(june(8, 6, 1))
        show { HomeScreen(night.alarms, night.alarms.book.value, {}, {}, {}) }
        val switch = compose.onNodeWithContentDescription("Alarms for today")
        switch.performClick()
        wait(1)
        button("Keep them on").performClick()
        wait(1)
        assertTrue(theRestAreOn())
        switch.performClick()
        wait(1)
        button("Yes, I'm up").performClick()
        compose.waitUntil(5000) { night.rings().first() == june(9, 6) }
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
        night.at(june(8, 8, 1))
        assertTrue(hasSwitch())
    }
}
