package app.alarmswitch

import android.app.PendingIntent
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Rect
import android.os.Build.VERSION.SDK_INT
import android.os.Parcel
import android.os.SystemClock
import android.util.SizeF
import android.view.MotionEvent
import android.view.View
import android.view.View.MeasureSpec
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.RemoteViews
import androidx.activity.ComponentActivity
import androidx.core.view.descendants
import app.alarmswitch.core.Book
import app.alarmswitch.core.Colour
import app.alarmswitch.core.Palette
import app.alarmswitch.core.Scene
import app.alarmswitch.core.Wording
import app.alarmswitch.core.keepOff
import app.alarmswitch.core.save
import app.alarmswitch.core.scene
import app.alarmswitch.core.setEnabled
import app.alarmswitch.core.switchOff
import app.alarmswitch.core.toggleDay
import app.alarmswitch.widget.Kind
import app.alarmswitch.widget.WidgetDrawing
import app.alarmswitch.widget.picture
import java.io.File
import java.lang.reflect.Proxy
import java.time.Clock
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.util.TimeZone
import java.util.concurrent.TimeUnit
import kotlin.math.roundToInt
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowChoreographer
import org.robolectric.shadows.ShadowLooper
import org.robolectric.util.ReflectionHelpers
import org.robolectric.util.ReflectionHelpers.ClassParameter

/** Plays the widgets' films, picture by picture, with the engines that play them on Android 16 and 17. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36, 37], qualifiers = "w411dp-h914dp-xhdpi")
class MotionTest {
    private val context get() = RuntimeEnvironment.getApplication()
    private val words = Wording(NEW_YORK, use24h = false)

    private fun Book.at(now: Instant) = scene(now, NEW_YORK, words)

    private val palette = Palette.of(Colour.SUNRISE, emptyList())

    private val evening = june(7, 21, 10)
    private val book = Book().save(MORNING, evening, NEW_YORK)
    private val on = book.at(evening)
    private val off = book.switchOff(evening, NEW_YORK).at(evening)
    private val keptOff = book.switchOff(evening, NEW_YORK).keepOff(evening).at(evening)
    private val setsOff = book.setEnabled(book.sets.single().id, false, evening, NEW_YORK).at(evening)
    private val later = book.save(book.sets.single().copy(start = 7 * 60), evening, NEW_YORK).at(evening)
    private val empty = Book().at(evening)

    @Before
    fun stopTheClock() {
        Time.clock = Clock.fixed(evening, NEW_YORK)
        TimeZone.setDefault(TimeZone.getTimeZone(NEW_YORK))
    }

    @After
    fun letItRun() {
        Time.clock = Clock.systemUTC()
    }

    private val strip = SizeF(376f, 96f)
    private val tall = SizeF(376f, 210f)
    private val square = SizeF(170f, 204f)
    private val small = SizeF(170f, 150f)
    private val tiny = SizeF(80f, 90f)
    private val round = SizeF(172f, 172f)

    private fun pixels(dp: Float) = (dp * context.resources.displayMetrics.density).roundToInt()

    private fun FrameLayout.laidOut(size: SizeF) = apply {
        val (width, height) = pixels(size.width) to pixels(size.height)
        measure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY))
        layout(0, 0, width, height)
    }

    /** The [size] is what the home screen has said, and [real] is what it does. */
    private fun still(drawing: WidgetDrawing, size: SizeF, real: SizeF = size): Bitmap {
        val host = FrameLayout(context)
        host.addView(drawing.draw(size).views.apply(context, host))
        return host.laidOut(real).picture()
    }

    /** By the clock that the engine looks at, which stands still in a test until somebody moves it. */
    private val now: Instant get() = Instant.ofEpochMilli(SystemClock.uptimeMillis())

    /** Plays a film and takes pictures of it, [at] these moments in milliseconds. */
    private fun play(film: RemoteViews, size: SizeF, at: List<Int>): List<Bitmap> {
        val host = FrameLayout(context)
        host.addView(film.apply(context, host))
        host.laidOut(size)
        var now = 0
        return at.map { moment ->
            // Frame by frame, as on a phone.
            while (now < moment) {
                val frame = minOf(16, moment - now)
                ShadowLooper.idleMainLooper(frame.toLong(), TimeUnit.MILLISECONDS)
                now += frame
                host.picture()
            }
            host.picture()
        }
    }

    private fun sheet(name: String, pictures: List<Bitmap>, columns: Int) {
        val (width, height) = pictures[0].width + 24 to pictures[0].height + 24
        val sheet = Bitmap.createBitmap(columns * width + 24, (pictures.size + columns - 1) / columns * height + 24, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(sheet).apply { drawColor(0xff3a4a5a.toInt()) }
        pictures.forEachIndexed { i, it -> canvas.drawBitmap(it, 24f + i % columns * width, 24f + i / columns * height, null) }
        File("build/pictures/motion-$name-$SDK_INT.png").also { it.parentFile.mkdirs() }.outputStream().use { sheet.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    /**
     * A film has to begin with exactly what was there, and to end with what stays. In between it is
     * up to whoever looks at the pictures.
     */
    private fun film(
        name: String, from: Scene, to: Scene, size: SizeF, columns: Int = 3, kind: Kind = Kind.SWITCH, palette: Palette = this.palette, most: Float = 13f,
    ) {
        val (before, after) = listOf(from, to).map { kind.drawing(context, it, palette) }
        val film = after.film(before, size, now)
        val pictures = play(film, size, listOf(0, 80, 160, 240, 320, 400, 500, 600, 750, 1000, 1700))
        val (start, end) = listOf(before, after).map { still(it, size) }
        assertTrue(difference(start, end) > 5, "Nothing changes")
        sheet(name, listOf(start) + pictures + end, columns)
        assertTrue(pictures.all { it.getPixel(0, 0) == 0 && it.getPixel(it.width - 1, it.height - 1) == 0 }, "It has corners")
        assertAlike(start, pictures.first(), "It begins with something else", most)
        assertAlike(end, pictures.last(), "It ends with something else", most)
        // Android takes at most half a megabyte for all widgets at once.
        val bytes = Parcel.obtain().also { film.writeToParcel(it, 0) }.dataSize()
        assertTrue(bytes < 75_000, "It has $bytes bytes")
    }

    private fun assertAlike(a: Bitmap, b: Bitmap, message: String, most: Float = 13f) {
        val different = difference(a, b)
        if (different >= most) sheet("unlike", listOf(a, b), 2)
        assertTrue(different < most, "$message: $different")
    }

    @Test
    fun `the switch, wide`() {
        film("strip-on", off, on, strip)
        film("strip-off", on, off, strip)
        film("strip-kept", off, keptOff, strip)
        film("strip-first", empty, on, strip)
        film("strip-sets-off", on, setsOff, strip)
        film("strip-later", on, later, strip)
    }

    @Test
    fun `the switch, tall`() {
        film("tall-on", off, on, tall)
        film("tall-off", on, off, tall)
        film("tall-kept", off, keptOff, tall)
    }

    @Test
    fun `the switch, with a clock`() {
        film("clock-on", off, on, tall, kind = Kind.CLOCK)
        film("clock-off", on, off, tall, kind = Kind.CLOCK)
        film("clock-kept", off, keptOff, tall, kind = Kind.CLOCK)
        film("clock-first", empty, on, tall, kind = Kind.CLOCK)
    }

    @Test
    fun `the switch, small`() {
        film("square-on", off, on, square, 6)
        film("square-off", on, off, square, 6)
        film("square-kept", off, keptOff, square, 6)
        film("small-on", off, on, small, 6)
        film("small-off", on, off, small, 6)
        film("tiny-on", off, on, tiny, 6)
        film("tiny-off", on, off, tiny, 6)
    }

    @Test
    fun `the dial`() {
        film("dial-on", off, on, round, 6, Kind.DIAL)
        film("dial-off", on, off, round, 6, Kind.DIAL)
        film("dial-kept", off, keptOff, round, 6, Kind.DIAL)
        film("dial-first", empty, on, round, 6, Kind.DIAL)
        film("dial-later", on, later, round, 6, Kind.DIAL)
        // A hand that Android has turned is not as sharp as one in a film. Here, there is not much else.
        film("dial-small", off, on, SizeF(80f, 80f), 6, Kind.DIAL, most = 18f)
    }

    @Test
    fun `the week`() {
        fun tapped(day: Int) = book.toggleDay(LocalDate.of(2026, 6, day), evening, NEW_YORK).at(evening)
        film("week-off", on, tapped(8), strip, 2, Kind.WEEK)
        film("week-on", tapped(8), on, strip, 2, Kind.WEEK)
        film("week-extra", on, tapped(13), strip, 2, Kind.WEEK)
        film("week-kept", on, keptOff, strip, 2, Kind.WEEK)
        film("week-tall", keptOff, on, tall, 3, Kind.WEEK)
        film("week-midnight", on, book.at(june(8, 0, 0)), strip, 2, Kind.WEEK)
        film("week-later", on, later, strip, 2, Kind.WEEK)
    }

    @Test
    fun `a long morning, every day`() {
        val blue = Palette.of(Colour.BLUE_HOUR, emptyList())
        for ((name, set) in listOf(
            "long" to MORNING.copy(end = 9 * 60, leftOut = setOf(8 * 60), days = DayOfWeek.entries.toSet()),
            "minutes" to MORNING.copy(end = 9 * 60 - 10, every = 1),
        )) {
            val book = Book().save(set, evening, NEW_YORK)
            val on = book.at(evening)
            val off = book.switchOff(evening, NEW_YORK).at(evening)
            for ((what, from, to) in listOf(Triple("on", off, on), Triple("off", on, off))) {
                film("strip-$name-$what", from, to, strip, palette = blue)
                film("tall-$name-$what", from, to, tall, palette = blue)
                film("dial-$name-$what", from, to, round, 6, Kind.DIAL, blue)
                film("week-$name-$what", from, to, strip, 2, Kind.WEEK, blue)
            }
        }
    }

    @Test
    fun `a film fits although the home screen was wrong about the size`() {
        // At these sizes a text neither breaks in another place nor shrinks when there is a little less room.
        val kinds = listOf(
            Kind.SWITCH to strip, Kind.SWITCH to tall, Kind.SWITCH to square, Kind.SWITCH to SizeF(184f, 150f), Kind.SWITCH to tiny, Kind.CLOCK to tall,
            Kind.DIAL to round, Kind.WEEK to strip, Kind.WEEK to tall,
        )
        // A plain Android 17 gives four percent less height than it has said.
        for ((kind, size) in kinds) for ((wider, higher) in listOf(0f to -9f, -7f to 0f, 0f to 60f)) {
            val real = SizeF(size.width + wider, size.height + higher)
            val stills = listOf(on, off, keptOff).associateWith { kind.drawing(context, it, palette) to still(kind.drawing(context, it, palette), size, real) }
            for ((from, to) in listOf(on to off, off to on, on to keptOff)) {
                val (before, start) = stills.getValue(from)
                val (after, end) = stills.getValue(to)
                fun shown(secondsAgo: Long) = play(after.film(before, size, now.minusSeconds(secondsAgo)), real, listOf(0)).single()
                assertAlike(start, shown(secondsAgo = 0), "It begins with something else: $kind, $size, but really $real")
                assertAlike(end, shown(secondsAgo = 60), "It ends with something else: $kind, $size, but really $real")
            }
        }
    }

    /** Views that can be touched. [tapped] is told what that does. */
    private fun touchable(views: RemoteViews, size: SizeF, tapped: (PendingIntent) -> Unit) = FrameLayout(screen).also { host ->
        val handler = Class.forName("android.widget.RemoteViews\$InteractionHandler")
        val catch = Proxy.newProxyInstance(handler.classLoader, arrayOf(handler)) { _, _, given -> tapped(given[1] as PendingIntent); true }
        host.addView(ReflectionHelpers.callInstanceMethod(
            views, "apply", ClassParameter.from(Context::class.java, screen), ClassParameter.from(ViewGroup::class.java, host), ClassParameter(handler, catch),
        ))
        host.layoutParams = FrameLayout.LayoutParams(pixels(size.width), pixels(size.height))
    }

    private val screen by lazy { Robolectric.buildActivity(ComponentActivity::class.java).setup().get() }

    private fun ViewGroup.buttons(): List<Rect> = descendants.filter { it.isClickable && it.isShown }
        .map { Rect(0, 0, it.width, it.height).also { box -> offsetDescendantRectToMyCoords(it, box) } }.toList()

    @Test
    fun `a tap does the same on a film as on the picture it ends with`() {
        ShadowChoreographer.setPaused(true)
        val sunday = book.toggleDay(LocalDate.of(2026, 6, 14), evening, NEW_YORK).at(evening)
        for (kind in Kind.entries) for (size in listOf(strip, tall, square, small, tiny)) for ((from, to) in listOf(on to off, off to on, on to keptOff, on to empty, on to sunday)) {
            val (before, after) = listOf(from, to).map { kind.drawing(context, it, palette) }
            var tapped: PendingIntent? = null
            val both = listOf(after.draw(size).views, after.film(before, size, now)).map { touchable(it, size) { tapped = it } }
            // Drawing them all the time takes longer than everything else.
            screen.setContentView(object : FrameLayout(screen) { override fun dispatchDraw(canvas: Canvas) = Unit }.apply { both.forEach(::addView) })
            ShadowLooper.idleMainLooper(50, TimeUnit.MILLISECONDS)

            fun tap(host: View, x: Int, y: Int): PendingIntent? {
                tapped = null
                val time = SystemClock.uptimeMillis()
                for (action in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) host.dispatchTouchEvent(MotionEvent.obtain(time, time, action, x + 0.5f, y + 0.5f, 0))
                ShadowLooper.idleMainLooper(17, TimeUnit.MILLISECONDS)
                return tapped
            }
            // On both sides of every edge that one of the two has.
            val boxes = both.flatMap { it.buttons() }
            fun edges(length: Int, sides: (Rect) -> List<Int>) = boxes.flatMap(sides).distinct().flatMap { listOf(it - 1, it) }.filter { it in 0 until length }.distinct()
            var does = 0
            for (y in edges(both[0].height) { listOf(it.top, it.bottom) }) for (x in edges(both[0].width) { listOf(it.left, it.right) }) {
                val (still, moving) = both.map { tap(it, x, y) }
                assertEquals(still, moving, "$kind, $size, $x, $y")
                if (still != null) does++
            }
            assertTrue(does > 0)
        }
    }

    @Test
    fun `a film that is loaded again much later shows its end`() {
        for (kind in Kind.entries) {
            val (before, after) = listOf(on, off).map { kind.drawing(context, it, palette) }
            val size = kind.usualSize
            fun start(secondsAgo: Long) = play(after.film(before, size, now.minusSeconds(secondsAgo)), size, listOf(50)).single()
            assertTrue(difference(start(secondsAgo = 5), still(after, size)) > 20, "$kind does not begin")
            assertTrue(difference(start(secondsAgo = 60), still(after, size)) < 13, "$kind begins again")
        }
    }
}
