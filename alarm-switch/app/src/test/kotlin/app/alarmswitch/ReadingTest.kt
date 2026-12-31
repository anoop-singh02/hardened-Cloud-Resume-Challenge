package app.alarmswitch

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Rect
import android.util.SizeF
import android.view.View.MeasureSpec
import android.widget.FrameLayout
import android.widget.TextView
import androidx.core.graphics.createBitmap
import androidx.core.view.descendants
import app.alarmswitch.core.Book
import app.alarmswitch.core.Colour
import app.alarmswitch.core.Palette
import app.alarmswitch.core.Scene
import app.alarmswitch.core.Wording
import app.alarmswitch.core.contrast
import app.alarmswitch.core.due
import app.alarmswitch.core.keepOff
import app.alarmswitch.core.over
import app.alarmswitch.core.save
import app.alarmswitch.core.scene
import app.alarmswitch.core.switchOff
import app.alarmswitch.core.toggleDay
import app.alarmswitch.widget.Kind
import java.time.Clock
import java.time.DayOfWeek
import java.time.LocalDate
import kotlin.math.roundToInt
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** The words on a widget lie on a sky that changes its colours. They have to stand out from it everywhere. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w427dp-h952dp-xhdpi")
class ReadingTest {
    private val context get() = RuntimeEnvironment.getApplication()
    private val density get() = context.resources.displayMetrics.density

    private val evening = june(7, 21, 10)

    @Before
    fun stopTheClock() {
        Time.clock = Clock.fixed(evening, NEW_YORK)
    }

    @After
    fun letItRun() {
        Time.clock = Clock.systemUTC()
    }

    private val words = Wording(NEW_YORK, use24h = false)
    private val daily = MORNING.copy(end = 9 * 60, leftOut = setOf(8 * 60), days = DayOfWeek.entries.toSet())

    private val scenes: Map<String, Scene> = run {
        val on = Book().save(daily, evening, NEW_YORK)
        val late = Book().save(daily.copy(start = 23 * 60 + 30, end = 30), evening, NEW_YORK)
        val first = june(8, 6)
        mapOf(
            "on" to on.scene(evening, NEW_YORK, words), "off" to on.switchOff(evening, NEW_YORK).scene(evening, NEW_YORK, words),
            "for good" to on.keepOff(evening).scene(evening, NEW_YORK, words), "empty" to Book().scene(evening, NEW_YORK, words),
            "late" to late.scene(evening, NEW_YORK, words), "one day off" to on.toggleDay(LocalDate.of(2026, 6, 9), evening, NEW_YORK).scene(evening, NEW_YORK, words),
            "ringing" to on.scene(first.plusSeconds(20), NEW_YORK, words, on.due(first, first, NEW_YORK)), "begun" to on.scene(first.plusSeconds(120), NEW_YORK, words),
        )
    }

    private fun lookAt(look: String, palette: Palette) {
        val faint = sortedMapOf<String, Double>()
        var read = 0
        for (kind in Kind.entries) for (size in SIZES.getValue(kind)) for ((state, scene) in scenes) {
            val host = FrameLayout(context)
            host.addView(kind.drawing(context, scene, palette).draw(size).views.apply(context, host))
            val (width, height) = (size.width * density).roundToInt() to (size.height * density).roundToInt()
            host.measure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY))
            host.layout(0, 0, width, height)
            val texts = host.descendants.filterIsInstance<TextView>().filter { it.isShownIn(host) && it.text.isNotBlank() }.toList()
            val inks = texts.map { it.currentTextColor }
            texts.forEach { it.setTextColor(Color.TRANSPARENT) }
            val ground = createBitmap(width, height).also { host.draw(Canvas(it)) }
            texts.zip(inks).forEach { (text, ink) ->
                val place = Rect().also { host.offsetDescendantRectToMyCoords(text, it) }
                val letters = createBitmap(text.width, text.height, Bitmap.Config.ALPHA_8)
                text.setTextColor(Color.BLACK)
                val fill = text.background
                text.background = null
                text.draw(Canvas(letters))
                text.background = fill
                val contrasts = mutableListOf<Double>()
                for (y in 0 until text.height) for (x in 0 until text.width) {
                    if (Color.alpha(letters.getPixel(x, y)) < 128 || place.left + x !in 0 until width || place.top + y !in 0 until height) continue
                    val below = ground.getPixel(place.left + x, place.top + y)
                    contrasts += contrast(ink.over(below), below)
                }
                read++
                // A few corners of letters may lie on something brighter.
                val worst = contrasts.sorted()[contrasts.size / 20]
                val large = text.textSize / context.resources.displayMetrics.density >= 24
                if (worst < if (large) 3.0 else 4.5) faint["$look, $kind ${size.width.toInt()} x ${size.height.toInt()}, $state: '${text.text}'"] = worst
            }
        }
        assertTrue(read > 500, "Only $read words")
        assertEquals("", faint.entries.joinToString("\n") { (what, contrast) -> "%s %.2f".format(what, contrast) })
    }

    @Test fun sunrise() = lookAt("Sunrise", Palette.of(Colour.SUNRISE, emptyList()))

    @Test fun aurora() = lookAt("Aurora", Palette.of(Colour.AURORA, emptyList()))

    @Test fun `blue hour`() = lookAt("Blue hour", Palette.of(Colour.BLUE_HOUR, emptyList()))

    @Test fun ember() = lookAt("Ember", Palette.of(Colour.EMBER, emptyList()))

    @Test fun orchid() = lookAt("Orchid", Palette.of(Colour.ORCHID, emptyList()))

    @Test fun moonlight() = lookAt("Moonlight", Palette.of(Colour.MOONLIGHT, emptyList()))

    private companion object {
        val SIZES: Map<Kind, List<SizeF>> = mapOf(
            Kind.SWITCH to listOf(SizeF(300f, 80f), SizeF(360f, 96f), SizeF(387f, 101f), SizeF(224f, 98f), SizeF(162f, 204f), SizeF(77f, 98f), SizeF(290f, 140f)),
            Kind.SUNRISE to listOf(SizeF(300f, 190f), SizeF(360f, 204f), SizeF(387f, 212f), SizeF(300f, 300f)),
            Kind.CLOCK to listOf(SizeF(300f, 190f), SizeF(360f, 204f), SizeF(387f, 212f), SizeF(300f, 300f)),
            Kind.DIAL to listOf(SizeF(172f, 172f), SizeF(130f, 130f), SizeF(78f, 78f), SizeF(300f, 300f)),
            Kind.WEEK to listOf(SizeF(360f, 96f), SizeF(387f, 101f), SizeF(300f, 80f), SizeF(224f, 98f), SizeF(360f, 204f)),
            Kind.BUTTON to listOf(SizeF(76f, 96f), SizeF(77f, 101f), SizeF(64f, 80f)),
        )
    }
}
