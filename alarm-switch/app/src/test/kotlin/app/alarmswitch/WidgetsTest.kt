package app.alarmswitch

import android.appwidget.AppWidgetHostView
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.ComponentName
import android.content.Intent
import android.graphics.Bitmap
import android.os.Build
import android.os.Bundle
import android.os.Parcel
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings
import android.util.SizeF
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityManager
import android.widget.FrameLayout
import android.widget.RemoteViews
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.core.graphics.applyCanvas
import androidx.core.graphics.createBitmap
import androidx.core.view.descendants
import app.alarmswitch.core.Colour
import app.alarmswitch.core.DayState
import app.alarmswitch.core.week
import app.alarmswitch.ring.RingActivity
import app.alarmswitch.widget.Kind
import app.alarmswitch.widget.Widgets
import app.alarmswitch.widget.picture
import app.alarmswitch.widget.rehearse
import java.time.Duration
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlin.math.roundToInt
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowBuild
import org.robolectric.shadows.ShadowChoreographer
import org.robolectric.shadows.ShadowLooper
import org.robolectric.util.ReflectionHelpers

/** What happens on the home screen: when its widgets move, when they had better not, and what a tap does. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36, 37])
class WidgetsTest {
    @get:Rule val night = Night(june(7, 21, 10))

    private val screen by lazy { Robolectric.buildActivity(ComponentActivity::class.java).setup().get() }
    private val placed = mutableMapOf<Int, Placed>()

    /** A widget on a home screen, which gets its pictures the way it does from Android and uses the same views again. */
    private inner class Placed(kind: Kind, sizes: List<SizeF>) {
        private val manager = AppWidgetManager.getInstance(night.app)
        val id = shadowOf(manager).createWidget(kind.provider, R.layout.widget_loading)
        val view = AppWidgetHostView(screen)
        var pictures = 0

        /** The last one it was given. */
        var film: RemoteViews? = null

        init {
            placed[id] = this
            val receiver = night.app.packageManager.getReceiverInfo(ComponentName(night.app, kind.provider), 0)
            view.setAppWidget(id, AppWidgetProviderInfo().also { ReflectionHelpers.setField(it, "providerInfo", receiver) })
            view.setPadding(0, 0, 0, 0)
            screen.addContentView(view, FrameLayout.LayoutParams(0, 0))
            show(sizes[0])
            tell(sizes)
            kind.provider.getDeclaredConstructor().newInstance().onUpdate(night.app, manager, intArrayOf(id))
        }

        fun tell(sizes: List<SizeF>) = manager.updateAppWidgetOptions(
            id, Bundle().apply { putParcelableArrayList(AppWidgetManager.OPTION_APPWIDGET_SIZES, ArrayList(sizes)) },
        )

        fun show(size: SizeF) {
            view.layoutParams = FrameLayout.LayoutParams(pixels(size.width), pixels(size.height))
            pass(FRAME)
        }

        fun draw(views: RemoteViews) {
            pictures++
            if (views.isFilm) film = views
            view.updateAppWidget(views)
            pass(FRAME)
        }

        val moves: Boolean get() = view.getChildAt(0)::class.simpleName == "RemoteComposePlayer"

        fun picture(): Bitmap = view.picture()

        /** Has it drawn like any picture, but tiny. That takes much less time, and a film only goes on if it is drawn. */
        fun glance() {
            createBitmap(TINY, TINY).applyCanvas {
                scale(TINY.toFloat() / view.width, TINY.toFloat() / view.height)
                view.draw(this)
            }
        }

        /** A finger comes down here, and nothing else is known about the place: the widget may be a film. */
        fun tap(x: Float = 0.5f, y: Float = 0.5f) {
            val time = SystemClock.uptimeMillis()
            for (action in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
                view.dispatchTouchEvent(MotionEvent.obtain(time, time, action, x * view.width, y * view.height, 0))
            }
            pass(3 * FRAME)
            night.settle()
        }

        /** A finger on one of the seven days. Today is the first. */
        fun tapDay(index: Int) = tap(x = (index + 0.5f) / 7)
    }

    private fun place(kind: Kind, vararg sizes: SizeF = arrayOf(kind.usualSize)) = Placed(kind, sizes.toList())

    private fun RemoteViews.sent(): RemoteViews {
        val parcel = Parcel.obtain()
        writeToParcel(parcel, 0)
        parcel.setDataPosition(0)
        return RemoteViews.CREATOR.createFromParcel(parcel)
    }

    @Before
    fun setUp() {
        // Otherwise the stand-in for Android's drawing plays a film to its end in no time.
        ShadowChoreographer.setPaused(true)
        ShadowChoreographer.setFrameDelay(Duration.ofMillis(FRAME))
        PhoneWidgets.shows = { id, views -> placed[id]?.draw(views.sent()) }
        night.with(MORNING)
    }

    private val FRAME = 16L
    private val TINY = 16

    private fun pixels(dp: Float) = (dp * screen.resources.displayMetrics.density).roundToInt()

    private fun pass(millis: Long) = ShadowLooper.idleMainLooper(millis, TimeUnit.MILLISECONDS)

    private fun switch(on: Boolean) = night.tap(if (on) TapReceiver.SWITCH_ON else TapReceiver.SWITCH_OFF)

    @Test
    fun `every kind moves when the alarms are switched, and then stands still`() {
        val all = Kind.entries.map { place(it) }
        assertTrue(all.none { it.moves })
        for (on in listOf(false, true, false)) {
            switch(on)
            assertTrue(all.all { it.moves })
            pass(3000)
            assertTrue(all.none { it.moves })
        }
    }

    @Test
    fun `the picture that stays is the one the film ended with`() {
        for (widget in Kind.entries.map { place(it) }) {
            switch(false)
            repeat(120) { pass(FRAME); widget.glance() }
            val end = widget.picture()
            assertTrue(widget.moves)
            pass(3000)
            assertFalse(widget.moves)
            assertTrue(difference(end, widget.picture()) < 13)
            switch(true)
            pass(3000)
        }
    }

    @Test
    fun `a film asks to be drawn until it is over, and not once more`() {
        for (widget in Kind.entries.map { place(it) }) for (on in listOf(false, true)) {
            switch(on)
            assertTrue(widget.moves)
            // Once more from the start, because some of it has gone by already.
            widget.view.updateAppWidget(widget.film)
            pass(FRAME)
            fun View.all(): List<View> = listOf(this) + if (this is ViewGroup) (0 until childCount).flatMap { getChildAt(it).all() } else emptyList()
            val views = widget.view.all()
            var seen = widget.picture()
            var pictures = 1
            // What a phone does: it draws only what asks for it.
            fun asks(): Boolean {
                views.forEach { shadowOf(it).clearWasInvalidated() }
                pass(FRAME)
                return views.any { shadowOf(it).wasInvalidated() }
            }
            while (asks()) {
                // Only the last one stays on the screen.
                if (pictures < 80) widget.glance() else seen = widget.picture()
                pictures++
            }
            // Between one and a half seconds and a little more.
            assertTrue(pictures in 90..110, "$pictures pictures")
            pass(3000)
            assertFalse(widget.moves)
            assertTrue(difference(seen, widget.picture()) < 13)
        }
    }

    @Test
    fun `calls that change nothing do not cut a film off`() {
        val widget = place(Kind.DIAL)
        switch(false)
        val pictures = widget.pictures
        repeat(3) { night.alarms.sync() }
        assertTrue(widget.moves)
        assertEquals(pictures, widget.pictures)
    }

    @Test
    fun `a change of mind plays the next film`() {
        val widget = place(Kind.DIAL)
        switch(false)
        val pictures = widget.pictures
        switch(true)
        assertTrue(widget.moves)
        assertEquals(pictures + 1, widget.pictures)
        pass(3000)
        assertFalse(widget.moves)
    }

    @Test
    fun `the end of one film does not cut off the next`() {
        val widget = place(Kind.DIAL)
        switch(false)
        pass(2000)
        switch(true)
        val pictures = widget.pictures
        pass(1500)
        assertTrue(widget.moves)
        assertEquals(pictures, widget.pictures)
        pass(1500)
        assertFalse(widget.moves)
    }

    @Test
    fun `a film can be made on any thread`() {
        val all = Kind.entries.map { place(it) }
        val views = mutableListOf<Pair<Int, RemoteViews>>()
        PhoneWidgets.shows = { id, picture -> views += id to picture.sent() }
        // The app finds out on another thread whether this phone plays films at all.
        assertTrue(Widgets.canMove(night.app))
        thread { night.alarms.switch(false) }.join()
        views.forEach { (id, picture) -> placed[id]!!.draw(picture) }
        assertTrue(all.all { it.moves })
        assertTrue(night.record().none { "failed" in it })
    }

    @Test
    fun `if the home screen is gone when a film ends, the app goes on`() {
        place(Kind.DIAL)
        switch(false)
        PhoneWidgets.broken = true
        pass(3000)
        assertEquals("Something in the app failed. Drawing the widgets: java.lang.IllegalStateException: No paper", night.record().last().substringAfter("  ").substringBefore(" at "))
    }

    @Test
    fun `the list of widgets gets pictures of them after an update`() {
        val manager = AppWidgetManager.getInstance(night.app)
        fun pictures() = Kind.entries.map {
            manager.getWidgetPreview(ComponentName(night.app, it.provider), null, AppWidgetProviderInfo.WIDGET_CATEGORY_HOME_SCREEN)
        }
        assertEquals(Kind.entries.map { null }, pictures())
        night.event(Intent.ACTION_MY_PACKAGE_REPLACED)
        pictures().forEach { assertNotNull(it?.sent()?.apply(night.app, null)) }
    }

    /** A widget in that list, at a size that only the home screen knows. */
    private fun listed(kind: Kind, size: SizeF): View {
        val name = ComponentName(night.app, kind.provider)
        val picture = AppWidgetManager.getInstance(night.app).getWidgetPreview(name, null, AppWidgetProviderInfo.WIDGET_CATEGORY_HOME_SCREEN)
        val view = AppWidgetHostView(screen)
        view.setAppWidget(-1, AppWidgetProviderInfo().also { ReflectionHelpers.setField(it, "providerInfo", night.app.packageManager.getReceiverInfo(name, 0)) })
        view.setPadding(0, 0, 0, 0)
        view.updateAppWidget(picture!!.sent())
        screen.setContentView(view, FrameLayout.LayoutParams(pixels(size.width), pixels(size.height)))
        pass(FRAME)
        return view
    }

    @Test
    fun `nothing is cut off in that list, however much room there is`() {
        night.event(Intent.ACTION_MY_PACKAGE_REPLACED)
        for (width in 100..260 step 8) for (height in listOf(0.95f, 1.3f, 1.9f)) {
            val view = listed(Kind.DIAL, SizeF(width.toFloat(), width * height))
            val sun = view.findViewById<View>(R.id.flip)
            val room = minOf(view.width, view.height)
            assertTrue(sun.width == sun.height && sun.width <= room + pixels(1f), "$width: $room, ${sun.width} x ${sun.height}")
            assertTrue(sun.width > 0.88f * minOf(room, pixels(186f)), "$width: $room, only ${sun.width}")
        }
        for (kind in listOf(Kind.SWITCH, Kind.WEEK)) for (width in 320..420 step 10) {
            val words = (listed(kind, SizeF(width.toFloat(), 90f)) as ViewGroup).descendants.filterIsInstance<TextView>().filter { it.isShown }.toList()
            assertTrue(words.size > 1 && words.all { it.layout.getEllipsisCount(0) == 0 }, "$kind, $width: ${words.map { it.text }}")
        }
    }

    @Test
    fun `it knows how it looked although the app has been started anew`() {
        val widget = place(Kind.WEEK)
        night.startApp()
        forgetFilms()
        switch(false)
        assertTrue(widget.moves)
    }

    private fun forgetFilms() = ReflectionHelpers.setField(Widgets, "playing", null)

    @Test
    fun `a widget that shows nothing new stands still`() {
        val dial = place(Kind.DIAL)
        val week = place(Kind.WEEK)
        // Thursday is of no interest to the dial.
        week.tapDay(4)
        assertTrue(week.moves)
        assertFalse(dial.moves)
    }

    @Test
    fun `nothing moves on a phone that is not in use`() {
        val widget = place(Kind.SWITCH)
        shadowOf(night.app.getSystemService(PowerManager::class.java)).turnScreenOn(false)
        switch(false)
        assertFalse(widget.moves)
    }

    @Test
    fun `nothing moves for someone who has switched animations off`() {
        val widget = place(Kind.SWITCH)
        Settings.Global.putFloat(night.app.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f)
        switch(false)
        assertFalse(widget.moves)
    }

    @Test
    fun `nothing moves before Android 16`() {
        val widget = place(Kind.SWITCH)
        val sdk = Build.VERSION.SDK_INT
        ReflectionHelpers.setStaticField(Build.VERSION::class.java, "SDK_INT", Build.VERSION_CODES.VANILLA_ICE_CREAM)
        try {
            switch(false)
        } finally {
            ReflectionHelpers.setStaticField(Build.VERSION::class.java, "SDK_INT", sdk)
        }
        assertFalse(widget.moves)
    }

    @Test
    fun `nothing moves for someone who finds their way by touch`() {
        val widget = place(Kind.WEEK)
        shadowOf(night.app.getSystemService(AccessibilityManager::class.java)).setTouchExplorationEnabled(true)
        switch(false)
        assertFalse(widget.moves)
        assertEquals("Off", widget.view.findViewById<ViewGroup>(R.id.days).getChildAt(1).stateDescription)
    }

    @Test
    fun `a new colour or size is simply there`() {
        val widget = place(Kind.DIAL)
        night.alarms.change { _, _ -> copy(settings = settings.copy(colour = Colour.EMBER)) }
        assertFalse(widget.moves)
        val pictures = widget.pictures
        widget.tell(listOf(SizeF(250f, 250f)))
        widget.show(SizeF(250f, 250f))
        Kind.DIAL.provider.getDeclaredConstructor().newInstance()
            .onAppWidgetOptionsChanged(night.app, AppWidgetManager.getInstance(night.app), widget.id, Bundle())
        assertTrue(widget.pictures > pictures)
        assertFalse(widget.moves)
    }

    @Test
    fun `nothing moves from the first alarm of a morning to the last`() {
        val all = Kind.entries.map { place(it) }
        repeat(25) {
            night.nextRing()
            assertTrue(all.none { it.moves })
            night.tap(TapReceiver.STOP)
            assertTrue(all.none { it.moves })
        }
    }

    @Test
    fun `with an alarm in every minute of the day, a film would be too large to be sent`() {
        night.with(MORNING.copy(every = 1, end = MORNING.start - 1))
        val all = Kind.entries.map { place(it) }
        val before = all.map { it.picture() }
        switch(false)
        // Only the dial has a mark for every alarm.
        assertEquals(Kind.entries - Kind.DIAL, Kind.entries.filter { all[it.ordinal].moves })
        pass(3000)
        all.zip(before).forEach { (widget, picture) -> assertTrue(difference(picture, widget.picture()) > 20) }
        assertTrue(night.record().none { "failed" in it })
    }

    @Test
    fun `if a film cannot be made, the new picture is there all the same`() {
        val widget = place(Kind.WEEK)
        // As if an older version had shown fewer days.
        night.alarms.memory.shown = night.alarms.memory.shown!!.let { (scene, colours) -> scene.copy(week = scene.week.take(2)) to colours }
        val before = widget.picture()
        switch(false)
        assertFalse(widget.moves)
        assertTrue(difference(before, widget.picture()) > 20)
    }

    /** Switches the alarms off on a phone that has trouble with films, and looks whether every widget shows that. */
    private fun switchOffPlainly() {
        val all = Kind.entries.map { place(it) }
        val before = all.map { it.picture() }
        switch(false)
        assertTrue(all.none { it.moves })
        all.zip(before).forEach { (widget, picture) -> assertTrue(difference(picture, widget.picture()) > 20) }
        assertTrue(night.record().none { "failed" in it })
    }

    @Test
    fun `on a phone without films, the new picture is there all the same`() {
        PhoneFilms.trouble = NoSuchMethodError("What film?")
        switchOffPlainly()
    }

    @Test
    fun `on a phone that does not show films, too`() {
        PhoneFilms.shows = false
        switchOffPlainly()
    }

    @Test
    fun `on a phone that gives up in the middle of a film, too`() {
        PhoneFilms.plays = false
        switchOffPlainly()
    }

    @Test
    fun `on a phone where making a film ends the app, that happens once`() {
        val widget = place(Kind.DIAL)
        PhoneFilms.trouble = StackOverflowError()
        assertFailsWith<StackOverflowError> { night.event(Intent.ACTION_MY_PACKAGE_REPLACED) }
        assertTrue(night.rings().isNotEmpty())
        night.startApp()
        switch(false)
        switch(true)
        assertFalse(widget.moves)
        assertTrue(night.record().none { "failed" in it })
    }

    @Test
    fun `each version of the app and of Android finds out by itself whether films can be played`() {
        val widget = place(Kind.DIAL)
        night.event(Intent.ACTION_MY_PACKAGE_REPLACED)
        assertNull(night.alarms.memory.rehearsal!!.wrong)
        // From now on it could not be found out any more.
        PhoneFilms.shows = false
        assertTrue(Widgets.canMove(night.app))
        ShadowBuild.setFingerprint("The next Android")
        assertFalse(Widgets.canMove(night.app))
        PhoneFilms.shows = true
        switch(false)
        assertFalse(widget.moves)
        ShadowBuild.setFingerprint("The one after it")
        pass(3000)
        switch(true)
        assertTrue(widget.moves)
    }

    @Test
    fun `films look right to the app on all kinds of phones`() {
        for (screen in listOf("w411dp-h914dp-xxhdpi", "w360dp-h780dp-560dpi", "w448dp-h997dp-xhdpi", "w840dp-h900dp-hdpi")) {
            for ((letters, time) in listOf(0.85f to "12", 1f to "24", 1.3f to "12", 2f to "24")) {
                RuntimeEnvironment.setQualifiers(screen)
                RuntimeEnvironment.setFontScale(letters)
                Settings.System.putString(night.app.contentResolver, Settings.System.TIME_12_24, time)
                assertNull(rehearse(night.app), "$screen, $letters")
            }
        }
    }

    @Test
    fun `if Android does not take a film, the new picture is there all the same`() {
        val takes = PhoneWidgets.shows
        PhoneWidgets.shows = { id, views -> if (views.isFilm) throw IllegalArgumentException("No films") else takes(id, views) }
        switchOffPlainly()
    }

    @Test
    fun `a film has the size that can be seen, and after it there are all sizes again`() {
        val (upright, wide) = SizeF(373f, 98f) to SizeF(640f, 80f)
        val widget = place(Kind.SWITCH, upright, wide)
        for ((on, held, size) in listOf(Triple(false, "+port", upright), Triple(true, "+land", wide))) {
            RuntimeEnvironment.setQualifiers(held)
            widget.show(size)
            switch(on)
            assertTrue(widget.moves)
            repeat(120) { pass(FRAME); widget.glance() }
            val end = widget.picture()
            pass(3000)
            assertFalse(widget.moves)
            assertTrue(difference(end, widget.picture()) < 13)
            for (other in listOf(upright, wide)) {
                widget.show(other)
                assertEquals(0f, difference(place(Kind.SWITCH, other).picture(), widget.picture()))
            }
        }
    }

    @Test
    fun `with a bit less room than the home screen has said, it is still the right picture`() {
        // Two by two fields of an upright phone, and of one on its side.
        val (upright, wide) = SizeF(138f, 256f) to SizeF(260f, 120f)
        val widget = place(Kind.DIAL, upright, wide)
        for (size in listOf(upright, wide)) for (share in listOf(1f, 0.96f)) {
            val real = SizeF(size.width, size.height * share)
            widget.show(real)
            val alone = place(Kind.DIAL, size).also { it.show(real) }
            assertEquals(0f, difference(alone.picture(), widget.picture()), "$real")
        }
    }

    @Test
    fun `with a bit less height, the sun is not cut off`() {
        for (size in listOf(SizeF(376f, 256f), SizeF(260f, 120f))) {
            val sun = place(Kind.DIAL, size).picture()
            // These rows are gone if the home screen gives it four percent less height than it has said.
            for (y in 0 until (sun.height * 0.02f).toInt()) for (row in listOf(y, sun.height - 1 - y)) {
                assertTrue((0 until sun.width).all { sun.getPixel(it, row) == sun.getPixel(0, 0) }, "$size, row $row")
            }
        }
    }

    @Test
    fun `pictures for several sizes take no more memory than one of each`() {
        val (upright, wide) = SizeF(376f, 210f) to SizeF(640f, 120f)
        fun memory(kind: Kind, vararg sizes: SizeF): Int {
            place(kind, *sizes)
            return memory
        }
        PhoneWidgets.shows = { _, views -> memory = ReflectionHelpers.callInstanceMethod(views, "estimateMemoryUsage") }
        for (kind in listOf(Kind.SWITCH, Kind.DIAL)) {
            assertTrue(memory(kind, upright) > 0)
            assertEquals(memory(kind, upright) + memory(kind, wide), memory(kind, upright, wide))
        }
    }

    private var memory = 0

    @Test
    fun `a tap while it still moves counts`() {
        for ((kind, x) in listOf(Kind.SWITCH to 0.86f, Kind.DIAL to 0.5f, Kind.WEEK to 1.5f / 7)) {
            val widget = place(kind)
            for (state in listOf(DayState.OFF, DayState.RINGS, DayState.OFF, DayState.RINGS)) {
                widget.tap(x)
                assertEquals(state, states()[1], "$kind")
                assertTrue(widget.moves)
                pass(300)
            }
            pass(3000)
        }
    }

    private fun states() = night.alarms.book.value.week(Time.now(), NEW_YORK).map { it.state }

    @Test
    fun `a tap on a day switches that day and no other`() {
        val widget = place(Kind.WEEK)
        val before = states()
        assertEquals(DayState.RINGS, before[2])
        widget.tapDay(2)
        assertEquals(before.toMutableList().also { it[2] = DayState.OFF }, states())
        assertEquals(24 + 1, night.rings().count { it < june(8, 12) })
        assertTrue(night.rings().none { it in june(9, 0)..june(10, 0) })
        widget.tapDay(2)
        assertEquals(before, states())
        // Saturday has no alarms, and gets the usual ones for once.
        widget.tapDay(6)
        assertEquals(DayState.RINGS, states()[6])
    }

    @Test
    fun `a second tap on the same picture does not switch the day back`() {
        val widget = place(Kind.WEEK)
        // The home screen has not drawn the new picture yet.
        PhoneWidgets.shows = { _, _ -> }
        repeat(2) { widget.tapDay(2) }
        assertEquals(DayState.OFF, states()[2])
    }

    @Test
    fun `while a morning is under way, a tap on today asks and changes nothing`() {
        val widget = place(Kind.WEEK)
        night.nextRing()
        night.tap(TapReceiver.STOP)
        night.at(june(8, 6, 1))
        night.alarms.sync()
        val rings = night.rings()
        shadowOf(night.app).clearNextStartedActivities()
        widget.tapDay(0)
        assertEquals(RingActivity::class.java.name, shadowOf(screen).nextStartedActivity?.component?.className)
        assertEquals(rings, night.rings())
        // Tomorrow is not what a sleepy thumb is after.
        widget.tapDay(1)
        assertEquals(DayState.OFF, states()[1])
    }

    @Test
    fun `an old picture of today cannot switch off the rest of a morning`() {
        val widget = place(Kind.WEEK)
        night.at(june(8, 5, 0))
        night.alarms.sync()
        // The picture from before the first alarm is still there, and says that a tap switches today off.
        PhoneWidgets.shows = { _, _ -> }
        night.nextRing()
        widget.tapDay(0)
        assertNotNull(app.alarmswitch.ring.RingService.ringing.value)
        night.tap(TapReceiver.STOP)
        widget.tapDay(0)
        night.at(june(8, 6, 3))
        widget.tapDay(0)
        assertEquals(24, night.rings().count { it < june(8, 12) })
    }

    @Test
    fun `today without any alarms left only opens the app`() {
        val widget = place(Kind.WEEK)
        assertEquals(DayState.NONE, states()[0])
        val book = night.alarms.book.value
        shadowOf(night.app).clearNextStartedActivities()
        widget.tapDay(0)
        assertEquals(book, night.alarms.book.value)
        assertNotNull(shadowOf(screen).nextStartedActivity)
    }

    @Test
    fun `a narrow week shows fewer days`() {
        fun days(width: Float) = place(Kind.WEEK, SizeF(width, 96f)).view.findViewById<ViewGroup>(R.id.days).childCount
        assertEquals(listOf(7, 7, 5, 3, 1), listOf(373f, 298f, 224f, 149f, 30f).map(::days))
    }

    @Test
    fun `what the record says about a day switched from the widget`() {
        val widget = place(Kind.WEEK)
        widget.tapDay(2)
        assertEquals("9:10:00 PM  25 alarms switched off on the widget: Tuesday, 6:00 to 8:00 AM.", night.record().last())
    }
}
