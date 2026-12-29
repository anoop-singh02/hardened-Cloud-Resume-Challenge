package app.alarmswitch

import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.SystemClock
import android.util.SizeF
import android.view.View
import android.view.View.MeasureSpec
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.RemoteViews
import app.alarmswitch.core.Book
import app.alarmswitch.core.Colour
import app.alarmswitch.core.Palette
import app.alarmswitch.core.Wording
import app.alarmswitch.core.Scene
import app.alarmswitch.core.scene
import app.alarmswitch.core.keepOff
import app.alarmswitch.core.save
import app.alarmswitch.core.setEnabled
import app.alarmswitch.core.switchOff
import app.alarmswitch.core.toggleDay
import app.alarmswitch.widget.Kind
import app.alarmswitch.widget.WidgetDrawing
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.util.concurrent.TimeUnit
import kotlin.math.roundToInt
import kotlin.test.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper

/** Plays the widgets' films, picture by picture, with the engine that plays them on a phone. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h914dp-xhdpi")
class MotionTest {
    private val context get() = RuntimeEnvironment.getApplication()
    private val words = Wording(NEW_YORK, use24h = false)

    private fun Book.at(now: Instant) = scene(now, NEW_YORK, words)

    private val palette = Palette.of(Colour.MINT, emptyList())

    private val evening = june(7, 21, 10)
    private val book = Book().save(MORNING, evening, NEW_YORK)
    private val on = book.at(evening)
    private val off = book.switchOff(evening, NEW_YORK).at(evening)
    private val keptOff = book.switchOff(evening, NEW_YORK).keepOff(evening).at(evening)
    private val setsOff = book.setEnabled(book.sets.single().id, false, evening, NEW_YORK).at(evening)
    private val empty = Book().at(evening)

    private val strip = SizeF(376f, 96f)
    private val tall = SizeF(376f, 210f)
    private val small = SizeF(170f, 170f)
    private val tiny = SizeF(80f, 90f)
    private val round = SizeF(172f, 172f)

    private fun View.laidOut(size: SizeF) = apply {
        val density = resources.displayMetrics.density
        val width = (size.width * density).roundToInt()
        val height = (size.height * density).roundToInt()
        measure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY))
        layout(0, 0, width, height)
    }

    private fun View.picture() = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).also { draw(Canvas(it)) }

    private fun still(drawing: WidgetDrawing, size: SizeF): Bitmap {
        val host = FrameLayout(context)
        host.addView(drawing.draw(size).apply(context, host))
        return host.laidOut(size).picture()
    }

    /** By the clock that the engine looks at, which stands still in a test until somebody moves it. */
    private val now: Instant get() = Instant.ofEpochMilli(SystemClock.uptimeMillis())

    /** Plays a film and takes pictures of it, [at] these moments in milliseconds. */
    private fun play(film: ByteArray, size: SizeF, at: List<Int>): List<Bitmap> {
        val host = FrameLayout(context)
        host.addView(RemoteViews(RemoteViews.DrawInstructions.Builder(listOf(film)).build()).apply(context, host))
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
        File("build/pictures/motion-$name.png").also { it.parentFile.mkdirs() }.outputStream().use { sheet.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    /**
     * A film has to begin with exactly what was there, and to end with what stays. In between it is
     * up to whoever looks at the pictures.
     */
    private fun film(name: String, from: Scene, to: Scene, size: SizeF, columns: Int = 3, kind: Kind = Kind.SWITCH) {
        val (before, after) = listOf(from, to).map { kind.drawing(context, it, palette) }
        val film = after.film(before, size, now)
        val pictures = play(film, size, listOf(0, 80, 160, 240, 320, 400, 500, 600, 750, 1000, 1700))
        val end = still(after, size)
        sheet(name, pictures + end, columns)
        assertTrue(difference(pictures.first(), still(before, size)) < 13, "It begins with something else")
        assertTrue(difference(pictures.last(), end) < 13, "It ends with something else")
        // Android takes at most half a megabyte for all widgets at once.
        assertTrue(film.size < 60_000, "It has ${film.size} bytes")
    }

    @Test
    fun `the switch, wide`() {
        film("strip-on", off, on, strip)
        film("strip-off", on, off, strip)
        film("strip-kept", off, keptOff, strip)
        film("strip-first", empty, on, strip)
        film("strip-sets-off", on, setsOff, strip)
    }

    @Test
    fun `the switch, tall`() {
        film("tall-on", off, on, tall)
        film("tall-off", on, off, tall)
        film("tall-kept", off, keptOff, tall)
    }

    @Test
    fun `the switch, small`() {
        film("small-on", off, on, small, 6)
        film("small-off", on, off, small, 6)
        film("tiny-on", off, on, tiny, 6)
        film("tiny-off", on, off, tiny, 6)
    }

    @Test
    fun `the sun`() {
        film("sun-on", off, on, round, 6, Kind.SUN)
        film("sun-off", on, off, round, 6, Kind.SUN)
        film("sun-kept", off, keptOff, round, 6, Kind.SUN)
        film("sun-first", empty, on, round, 6, Kind.SUN)
        film("sun-later", on, book.save(MORNING.copy(start = 7 * 60), evening, NEW_YORK).at(evening), round, 6, Kind.SUN)
        film("sun-small", off, on, SizeF(80f, 80f), 6, Kind.SUN)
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
