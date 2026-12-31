package app.alarmswitch

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.SizeF
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.DeviceConfigurationOverride
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.WindowInsets
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.core.graphics.Insets
import androidx.core.view.WindowInsetsCompat
import app.alarmswitch.core.AlarmSet
import app.alarmswitch.core.Book
import app.alarmswitch.core.Colour
import app.alarmswitch.core.Palette
import app.alarmswitch.core.Settings
import app.alarmswitch.core.Where
import app.alarmswitch.core.keepOff
import app.alarmswitch.core.save
import app.alarmswitch.core.startAt
import app.alarmswitch.core.switchOff
import app.alarmswitch.ring.RingScreen
import app.alarmswitch.ring.imUp
import app.alarmswitch.ui.EditScreen
import app.alarmswitch.ui.Hint
import app.alarmswitch.ui.HomeScreen
import app.alarmswitch.ui.MoreScreen
import app.alarmswitch.ui.RecordScreen
import app.alarmswitch.ui.SettingsScreen
import app.alarmswitch.ui.Shades
import app.alarmswitch.ui.SwitchTheme
import app.alarmswitch.ui.WidgetsScreen
import app.alarmswitch.ui.shades
import app.alarmswitch.widget.Kind
import app.alarmswitch.widget.picture
import com.github.takahirom.roborazzi.captureRoboImage
import java.io.File
import java.time.DayOfWeek
import java.time.Instant
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

const val PICTURES = "build/pictures"

/** Draws everything the app can look like. What it drew is in app/build/pictures. */
@RunWith(RobolectricTestRunner::class)
class PicturesTest {
    @get:Rule val compose = createComposeRule()

    @get:Rule val sunday = Night(june(7, 21, 10))

    private val swim = AlarmSet(id = 0, name = "Swimming", start = 9 * 60, end = 9 * 60 + 30, every = 10, days = setOf(DayOfWeek.SATURDAY))

    @OptIn(ExperimentalTestApi::class)
    private fun screen(name: String, act: () -> Unit = {}, content: @Composable () -> Unit) {
        val bars = WindowInsetsCompat.Builder()
            .setInsets(WindowInsetsCompat.Type.statusBars(), Insets.of(0, 136, 0, 0))
            .setInsets(WindowInsetsCompat.Type.navigationBars(), Insets.of(0, 0, 0, 63))
            .build()
        compose.setContent {
            DeviceConfigurationOverride(DeviceConfigurationOverride.WindowInsets(bars)) {
                SwitchTheme(Shades(sunday.alarms.palette())) {
                    Box(Modifier.fillMaxSize().background(shades.night)) { content() }
                }
            }
        }
        compose.mainClock.advanceTimeBy(3000)
        act()
        compose.mainClock.advanceTimeBy(3000)
        compose.onAllNodes(isRoot()).onLast().captureRoboImage("$PICTURES/$name.png")
    }

    private fun home(name: String, act: () -> Unit = {}) =
        screen(name, act) { HomeScreen(sunday.alarms, sunday.alarms.book.value, {}, {}, {}) }

    @Test
    fun `home, on`() {
        sunday.with(MORNING, swim)
        home("home-on")
    }

    @Test
    fun `home, off`() {
        sunday.with(MORNING, swim)
        sunday.alarms.switch(false)
        home("home-off")
    }

    /** Next to a word it would look like a full stop, and behind a letter like a speck of dust. */
    @Test
    fun `no star is near the words`() {
        sunday.with(MORNING, swim)
        sunday.alarms.switch(false)
        home("home-stars")
        val words = listOf("Tomorrow", "6:00", "AM", "to 8:00 AM", "Off. Back on Tuesday at 6:00 AM")
            .map { compose.onNodeWithText(it, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot }
        val all = Rect(words.minOf { it.left }, words.minOf { it.top }, words.maxOf { it.right }, words.maxOf { it.bottom })
        val sky = BitmapFactory.decodeFile("$PICTURES/home-stars.png")
        val lights = (0 until 2 * all.bottom.toInt()).flatMap { y -> (0 until sky.width).map { x -> Offset(x.toFloat(), y.toFloat()) } }
            .filter { at -> sky.getPixel(at.x.toInt(), at.y.toInt()) and 0xFF > 32 && words.none { it.contains(at) } }
        assertTrue(lights.size > 100, "Only ${lights.size} of its pixels shine")
        assertEquals(emptyList(), lights.filter(all::contains))
    }

    @Test
    fun `home, choosing another time`() {
        sunday.with(MORNING, swim)
        home("home-times") { compose.onNodeWithText("Change time").performClick() }
    }

    @Test
    fun `home, with another time for one day`() {
        sunday.with(MORNING, swim)
        sunday.alarms.change { now, zone -> startAt(june(8, 7), now, zone) }
        home("home-later")
    }

    @Test
    @Config(qualifiers = "w918dp-h411dp-land-420dpi")
    fun `home, on its side`() {
        sunday.with(MORNING, swim)
        home("home-wide")
    }

    /** Only on small screens and with large letters does it scroll. */
    @Test
    @Config(qualifiers = "+h560dp")
    fun `home, scrolled so far that the time is at the status bar`() {
        sunday.with(MORNING, swim)
        home("home-scrolled") {
            compose.onAllNodes(hasScrollAction()).onFirst().performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, 330f); Unit }
        }
    }

    private fun more(name: String, act: () -> Unit = {}) =
        screen(name, act) { MoreScreen(sunday.alarms, sunday.alarms.book.value, {}, {}, {}, {}, {}) }

    @Test
    fun `the page behind More, on a new phone`() {
        sunday.with(MORNING, swim)
        more("more-new")
    }

    /** Monday, a minute after the first alarm was stopped. */
    private fun underWay() {
        sunday.with(MORNING, swim)
        sunday.alarms.memory.settled = setOf("old alarms", "updates")
        sunday.nextRing()
        sunday.at(june(8, 6, 0, 43))
        sunday.tap(TapReceiver.STOP)
        sunday.at(june(8, 6, 2))
    }

    @Test
    fun `home, while a morning is under way`() {
        underWay()
        home("home-under-way")
    }

    @Test
    fun `the page behind More, later that day`() {
        underWay()
        sunday.alarms.memory.settled = Hint.entries.mapTo(HashSet()) { it.key }
        sunday.alarms.end(Where.APP)
        sunday.settle()
        more("more") { compose.onNodeWithText("Switch off for longer").performClick() }
    }

    private fun touchTheSwitch() = compose.onNodeWithContentDescription("Alarms for today").performClick()

    @Test
    fun `home, asking whether somebody is up`() {
        underWay()
        home("home-asks") { touchTheSwitch() }
    }

    @Test
    fun `home, while it is quiet`() {
        underWay()
        sunday.alarms.up(Where.APP)
        home("home-quiet")
    }

    @Test
    fun `home, asking before it switches off the rest of a morning`() {
        underWay()
        sunday.alarms.up(Where.APP)
        home("home-asks-again") { touchTheSwitch() }
    }

    @Test
    fun `home, asking before it switches off a morning that begins soon`() {
        sunday.with(MORNING, swim)
        sunday.at(june(8, 5, 40))
        home("home-asks-early") { touchTheSwitch() }
    }

    @Test
    fun `home, after alarms that did not ring`() {
        underWay()
        sunday.at(june(8, 10))
        // The app does this each time it is opened.
        sunday.alarms.sync()
        home("home-silent")
    }

    @Test
    fun `what happened`() {
        underWay()
        repeat(2) { sunday.nextRing() }
        sunday.at(june(8, 6, 10, 12))
        sunday.alarms.up(Where.ALARM_SCREEN)
        sunday.nextRing()
        sunday.at(june(8, 6, 20, 9))
        sunday.alarms.end(Where.ALARM_SCREEN)
        sunday.settle()
        sunday.at(june(8, 21))
        sunday.alarms.switch(false, Where.WIDGET)
        sunday.alarms.switch(true, Where.WIDGET)
        sunday.nextRing()
        sunday.at(june(9, 6, 0, 8))
        sunday.tap(TapReceiver.STOP)
        sunday.at(june(9, 6, 21))
        sunday.alarms.sync()
        screen("record") { RecordScreen(sunday.alarms) {} }
    }

    @Test
    fun `home, large text`() {
        sunday.with(MORNING, swim)
        RuntimeEnvironment.setFontScale(1.5f)
        home("home-large-text")
    }

    @Test
    fun `first run`() = screen("welcome") { EditScreen(null, {}, null, null) }

    private fun edit(name: String, act: () -> Unit = {}) {
        sunday.with(MORNING)
        screen(name, act) { EditScreen(sunday.alarms.book.value.sets.single(), {}, {}, {}) }
    }

    @Test
    @Config(qualifiers = "+h1200dp")
    fun `changing a set, all of it`() = edit("edit-all")

    private fun detail(name: String, title: String) = edit("edit-$name") { compose.onNodeWithText(title).performScrollTo().performClick() }

    @Test
    @Config(qualifiers = "+h1600dp")
    fun `how loud a set is`() = detail("loudness", "Loudness")

    @Test
    @Config(qualifiers = "+h1600dp")
    fun `what a set sounds like`() = detail("sound", "Sound")

    @Test
    @Config(qualifiers = "+h1600dp")
    fun `how long an alarm rings`() = detail("unanswered", "If you don't answer")

    @Test
    fun `picking a time`() = edit("edit-time") { compose.onAllNodesWithText("First alarm").onFirst().performClick() }

    @Test
    fun `leaving one alarm out`() = edit("edit-one") {
        compose.onNodeWithContentDescription("Alarms").performTouchInput { click(percentOffset(0.6f, 0.8f)) }
    }

    private fun settings(name: String, open: String = "") {
        sunday.with(MORNING)
        screen(name, { if (open.isNotEmpty()) compose.onNodeWithText(open).performClick() }) { SettingsScreen(sunday.alarms, sunday.alarms.book.value) {} }
    }

    @Test
    fun settings() = settings("settings")

    @Test
    fun `settings, what off means`() = settings("settings-off", "When you switch off")

    @Test
    fun `settings, the reminder`() = settings("settings-evening", "Evening reminder")

    @Test
    fun `settings, the colour`() = settings("settings-colour", "Color")

    @Test
    fun `settings, trying one out`() = settings("settings-test", "Test alarm")

    @Test
    fun `settings, what the phone allows`() = settings("settings-phone", "Phone settings")

    @Test
    fun `settings, updates`() = settings("settings-updates", "Updates")

    @Test
    @Config(qualifiers = "+h1200dp")
    fun `the widgets to choose from`() {
        sunday.with(MORNING, swim)
        screen("widgets-page") { WidgetsScreen(sunday.alarms, sunday.alarms.book.value) {} }
    }

    private fun ring(name: String, alarms: Int, act: () -> Unit = {}) {
        sunday.with(MORNING)
        repeat(alarms) { sunday.nextRing() }
        screen(name, act) { RingScreen(onClose = {}) }
    }

    @Test
    fun `the first alarm`() = ring("ring-first", 1)

    @Test
    fun `the last alarm`() = ring("ring-last", 25)

    @Test
    fun `after stopping one`() = ring("ring-stopped", 3) { compose.onNodeWithText("Stop").performClick() }

    private fun sleepLonger() {
        compose.onNodeWithText("Stop").performClick()
        compose.mainClock.advanceTimeBy(500)
        compose.onNodeWithText("Sleep longer").performClick()
    }

    @Test
    fun `asking until when to sleep`() = ring("ring-longer", 3) { sleepLonger() }

    @Test
    @Config(qualifiers = "w918dp-h411dp-land-420dpi")
    fun `asking until when to sleep, on its side`() = ring("ring-longer-wide", 3) { sleepLonger() }

    @Test
    fun `after saying until when`() = ring("ring-later", 3) {
        sleepLonger()
        compose.mainClock.advanceTimeBy(500)
        compose.onNodeWithText("7:00 AM").performClick()
    }

    private fun sayImUp() = compose.onNodeWithText("I'm up").performClick()

    @Test
    fun `after saying I'm up`() = ring("ring-quiet", 3) { sayImUp() }

    /** What asks whether that was true. */
    private fun ringToAsk(name: String, alarms: Int = 1, act: () -> Unit = {}) {
        sunday.with(MORNING)
        repeat(alarms) { sunday.nextRing() }
        sunday.alarms.up(Where.ALARM_SCREEN)
        sunday.nextRing()
        screen(name, act) { RingScreen(onClose = {}) }
    }

    @Test
    fun `the alarm that asks`() = ringToAsk("ring-question")

    @Test
    @Config(qualifiers = "w918dp-h411dp-land-420dpi")
    fun `the alarm that asks, on its side`() = ringToAsk("ring-question-wide")

    @Test
    fun `the alarm that asks about the last one`() = ringToAsk("ring-question-last", alarms = 22)

    @Test
    fun `after switching off the rest`() = ringToAsk("ring-finished") {
        compose.onNodeWithText("Yes, I'm up").performSemanticsAction(SemanticsActions.OnClick)
        compose.waitUntil { sunday.rings().first() == june(9, 6) }
    }

    private fun touchEarly(name: String) {
        sunday.with(MORNING)
        sunday.at(june(8, 5, 40))
        val asks = sunday.alarms.imUp(Where.WIDGET)
        screen(name) { RingScreen(asks, onClose = {}) }
    }

    @Test
    fun `after a touch on the widget shortly before the first alarm`() = touchEarly("ring-early")

    @Test
    @Config(qualifiers = "w918dp-h411dp-land-420dpi")
    fun `after a touch on the widget shortly before the first alarm, on its side`() = touchEarly("ring-early-wide")

    @Test
    fun `what Android draws before the app runs has the app's colour`() {
        val night = Palette.of(Colour.SUNRISE, emptyList()).night
        assertEquals(Integer.toHexString(night), Integer.toHexString(sunday.app.getColor(R.color.night)))
    }

    /** For home screens that cannot ask the app for a picture. If this fails, copy the new ones to res/drawable-xxhdpi. */
    @Test
    fun `the pictures in the list of widgets are how they look`() {
        sunday.with(MORNING)
        val pictures = mapOf(
            Kind.SWITCH to R.drawable.preview_switch, Kind.SUNRISE to R.drawable.preview_sunrise, Kind.CLOCK to R.drawable.preview_clock,
            Kind.DIAL to R.drawable.preview_dial, Kind.WEEK to R.drawable.preview_week, Kind.BUTTON to R.drawable.preview_button,
        )
        assertEquals(Kind.entries.toSet(), pictures.keys)
        RuntimeEnvironment.setQualifiers("+xxhdpi")
        val outdated = pictures.filter { (kind, picture) ->
            val drawn = sunday.widget(kind.usualSize, kind = kind).picture()
            File("$PICTURES/${sunday.app.resources.getResourceEntryName(picture)}.webp").apply { parentFile!!.mkdirs() }
                .outputStream().use { drawn.compress(Bitmap.CompressFormat.WEBP_LOSSY, 92, it) }
            val shipped = BitmapFactory.decodeResource(sunday.app.resources, picture, BitmapFactory.Options().apply { inScaled = false })
            shipped.width != drawn.width || shipped.height != drawn.height || difference(drawn, shipped) > 5
        }
        assertEquals(emptySet(), outdated.keys)
    }

    private val sizes = mapOf(
        "strip" to SizeF(373f, 98f), "tall" to SizeF(373f, 204f), "small" to SizeF(224f, 98f),
        "square" to SizeF(162f, 204f), "tiny" to SizeF(77f, 98f),
    )

    private fun draw(kind: Kind, name: String, size: SizeF, ringing: String? = null, at: Instant = june(7, 21, 10)) =
        sunday.widget(size, at, ringing, kind).captureRoboImage("$PICTURES/widget-${kind.name.lowercase()}-$name.png")

    @Test
    fun widgets() {
        val now = june(7, 21, 10)
        val on = Book().save(MORNING, now, NEW_YORK)
        val books = mapOf("on" to on, "off" to on.switchOff(now, NEW_YORK), "kept-off" to on.keepOff(now), "empty" to Book())
        for (kind in listOf(Kind.SWITCH, Kind.CLOCK, Kind.DIAL, Kind.WEEK)) {
            for ((state, book) in books) for ((shape, size) in sizes) {
                sunday.alarms.change { _, _ -> book }
                draw(kind, "$shape-$state", size)
            }
            sunday.alarms.change { _, _ -> on }
            for ((shape, size) in sizes) {
                draw(kind, "$shape-ringing", size, "6:35 AM alarm", june(8, 6, 35))
                draw(kind, "$shape-under-way", size, null, june(8, 6, 36))
            }
        }
    }

    /** The widgets in every look, with the alarms that this app was made for. */
    @Test
    fun `widgets in every look`() {
        val daily = MORNING.copy(end = 9 * 60, leftOut = setOf(8 * 60), days = DayOfWeek.entries.toSet())
        for (look in Colour.entries - Colour.WALLPAPER) {
            sunday.alarms.change { now, zone -> Book(settings = Settings(colour = look)).save(daily, now, zone) }
            for (kind in Kind.entries) draw(kind, "look-${look.name.lowercase()}", kind.usualSize)
        }
    }
}
