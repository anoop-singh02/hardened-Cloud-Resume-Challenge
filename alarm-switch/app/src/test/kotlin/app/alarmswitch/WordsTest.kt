package app.alarmswitch

import android.graphics.Rect
import android.graphics.RectF
import android.util.SizeF
import android.view.View
import android.view.View.MeasureSpec
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.Switch
import android.widget.TextView
import androidx.core.view.descendants
import app.alarmswitch.core.AlarmSet
import app.alarmswitch.core.Book
import app.alarmswitch.core.Colour
import app.alarmswitch.core.Palette
import app.alarmswitch.core.Scene
import app.alarmswitch.core.Wording
import app.alarmswitch.core.due
import app.alarmswitch.core.keepOff
import app.alarmswitch.core.pauseUntil
import app.alarmswitch.core.scene
import app.alarmswitch.core.setEnabled
import app.alarmswitch.core.switchOff
import app.alarmswitch.widget.Kind
import app.alarmswitch.widget.SwitchDrawing
import java.time.Clock
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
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

/** Nothing on a widget may be cut off or lie on top of something else, however large it is and whatever it says. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w427dp-h952dp-xxhdpi")
class WordsTest {
    private val context get() = RuntimeEnvironment.getApplication()

    /** Times and dates get no longer than late on a Wednesday in September. */
    @Before
    fun stopTheClock() {
        val late = LocalDateTime.of(2026, 9, 23, 22, 44).atZone(ZoneId.systemDefault())
        Time.clock = Clock.fixed(late.toInstant(), late.zone)
    }

    @After
    fun letItRun() {
        Time.clock = Clock.systemUTC()
    }

    @Test
    fun `every word fits`() = look(1f, use24h = false)

    @Test
    fun `every word fits with 24 hours`() = look(1f, use24h = true)

    @Test
    fun `every word fits with large letters`() = look(1.3f, use24h = false)

    @Test
    fun `every word fits with the largest letters`() = look(2f, use24h = false)

    private fun look(letters: Float, use24h: Boolean) {
        RuntimeEnvironment.setFontScale(letters)
        val scenes = SPANS.flatMap { (from, to) -> scenes(from, to, use24h) }.distinct()
        assertTrue(scenes.size > 20)
        val wrong = sortedMapOf<String, MutableList<String>>()
        for ((kind, sizes) in SIZES) for ((i, size) in sizes.withIndex()) {
            // The home screen makes a widget once. After that it only changes what is in it.
            val kept = FrameLayout(context)
            for (scene in scenes) {
                val drawing = kind.drawing(context, scene, PALETTE)
                if (kept.childCount == 0) kept.addView(drawing.draw(size).views.apply(context, kept))
                else drawing.draw(size).views.reapply(context, kept.getChildAt(0))
                val new = FrameLayout(context).apply { addView(drawing.draw(size).views.apply(context, this)) }
                kept.layOut(size)
                new.layOut(size)
                val found = wrong(new) + if (texts(kept) == texts(new)) emptyList() else listOf("a kept one differs: ${texts(kept) - texts(new)} instead of ${texts(new) - texts(kept)}")
                for (what in found) wrong.getOrPut("$kind: $what") { mutableListOf() } += "${size.width.toInt()} x ${size.height.toInt()}"
            }
            // Pictures and texts take memory that Java does not know of, and it would not clear them away before there is none left.
            if (i % 10 == 0) System.gc()
        }
        assertEquals("", wrong.entries.joinToString("\n") { (what, where) -> "$what at ${where.distinct()}" })
    }

    /** Next to a word it would look like a full stop, and at the edge of a switch like a bump. */
    @Test
    fun `no star is near the words or the switch`() {
        val off = SPANS.flatMap { (from, to) -> scenes(from, to, use24h = false) }.distinct().filter { !it.face.on && it.ringing == null }
        var stars = 0
        val near = sortedMapOf<String, MutableList<String>>()
        for ((kind, sizes) in SIZES) for ((i, size) in sizes.withIndex()) {
            for (scene in off) {
                val drawing = kind.drawing(context, scene, PALETTE) as? SwitchDrawing ?: continue
                val host = FrameLayout(context).apply { addView(drawing.draw(size).views.apply(context, this)) }
                host.layOut(size)
                val sky = drawing.sky(size).stars
                stars += sky.size
                for ((name, place) in host.things()) {
                    place.inset(-4f, -4f)
                    if (sky.any { place.contains(it.x, it.y) }) near.getOrPut("$kind: $name") { mutableListOf() } += "$size"
                }
            }
            if (i % 10 == 0) System.gc()
        }
        assertTrue(off.size > 5 && stars > 500 * off.size, "There are only $stars for ${off.size}")
        assertEquals("", near.entries.joinToString("\n") { (what, where) -> "$what at ${where.distinct()}" })
    }

    /** All that a widget may have to say about alarms at these times. */
    private fun scenes(from: Int, to: Int, use24h: Boolean): List<Scene> {
        val words = Wording(NEW_YORK, use24h)
        val book = Book(sets = listOf(AlarmSet(id = 1, start = from, end = to, days = DayOfWeek.entries.toSet())))
        val before = june(7, 21, 10)
        val off = book.switchOff(before, NEW_YORK)
        val first = june(if (from > 21 * 60) 7 else 8, from / 60, from % 60)
        val weekdays = book.copy(sets = book.sets.map { it.copy(days = Wording.WEEKDAYS) })
        return listOf(
            book, off, off.keepOff(before), book.pauseUntil(LocalDate.of(2026, 9, 23), before), book.setEnabled(1, false, before, NEW_YORK),
            // Wednesday has the longest name of all days.
            weekdays.pauseUntil(LocalDate.of(2026, 6, 10), before), Book(), Book(sets = book.sets.map { it.copy(days = emptySet(), onceOn = LocalDate.of(2026, 6, 8)) }).switchOff(before, NEW_YORK),
        ).map { it.scene(before, NEW_YORK, words) } + listOf(
            book.scene(first.plusSeconds(120), NEW_YORK, words),
            book.scene(first.plusSeconds(20), NEW_YORK, words, book.due(first, first, NEW_YORK)),
        )
    }

    private fun View.layOut(size: SizeF) {
        val density = context.resources.displayMetrics.density
        // The home screen may give it a little less height than it has said.
        val (width, height) = (size.width * density).roundToInt() to ((size.height - 2) * density).roundToInt()
        measure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY))
        layout(0, 0, width, height)
    }

    /** Every text that can be seen in a widget, where it is and how large. */
    private fun texts(host: ViewGroup): Set<String> = host.shown<TextView>().filter { it.text.isNotEmpty() }
        .map { "${it.name} '${it.text}' ${it.textSize} ${host.place(it)}" }.toSet()

    private fun wrong(host: ViewGroup): List<String> = buildList {
        val texts = host.shown<TextView>().filter { it !is Switch && it.text.isNotEmpty() }
        for (text in texts) {
            val layout = text.layout
            if ((0 until layout.lineCount).any { layout.getEllipsisCount(it) > 0 }) add("'${text.text}' ends in dots")
            val place = host.place(text.words(), text)
            generateSequence(text as View) { view -> (view.parent as? View)?.takeIf { view !== host } }.forEach { around ->
                val room = host.place(around)
                if (around is ViewGroup && around.clipToPadding) {
                    room.set(room.left + around.paddingLeft, room.top + around.paddingTop, room.right - around.paddingRight, room.bottom - around.paddingBottom)
                }
                room.inset(-1.5f, -1.5f)
                if (!room.contains(place)) add("'${text.text}' does not fit into ${around.name}")
            }
        }
        val things = host.things()
        for ((i, a) in things.withIndex()) for (b in things.drop(i + 1)) {
            if (RectF(a.second).intersect(RectF(b.second).apply { inset(1.5f, 1.5f) })) add("${a.first} and ${b.first} lie on top of each other")
        }
    }

    /** Every text and switch, with its name and place. */
    private fun ViewGroup.things(): List<Pair<String, RectF>> = shown<TextView>().filter { it is Switch || it.text.isNotEmpty() }
        .map { it.name to if (it is Switch || it.background != null) place(it) else place(it.ink(), it) }

    private inline fun <reified T : View> ViewGroup.shown(): List<T> = descendants.filterIsInstance<T>().filter { it.isShownIn(this) }.toList()

    private val View.name get() = if (id == View.NO_ID) "what is around it" else resources.getResourceEntryName(id)

    /** What the letters of a text take up. */
    private fun TextView.words(): RectF {
        val above = baseline - layout.getLineBaseline(0)
        val lines = 0 until layout.lineCount
        return RectF(
            totalPaddingLeft + lines.minOf(layout::getLineLeft), above + layout.getLineTop(0).toFloat(),
            totalPaddingLeft + lines.maxOf(layout::getLineRight), above + layout.getLineBottom(layout.lineCount - 1).toFloat(),
        )
    }

    /** What is black where a text is. Digits, for example, do not reach below the line. */
    private fun TextView.ink(): RectF {
        val above = baseline - layout.getLineBaseline(0)
        return (0 until layout.lineCount).map { line ->
            val ink = Rect().also { paint.getTextBounds(layout.text, layout.getLineStart(line), layout.getLineEnd(line), it) }
            RectF(ink).apply { offset(totalPaddingLeft + layout.getLineLeft(line), above + layout.getLineBaseline(line).toFloat()) }
        }.reduce { all, line -> all.apply { union(line) } }
    }

    private fun ViewGroup.place(view: View) = place(RectF(0f, 0f, view.width.toFloat(), view.height.toFloat()), view)

    private fun ViewGroup.place(part: RectF, view: View): RectF {
        val corner = Rect().also { offsetDescendantRectToMyCoords(view, it) }
        return RectF(part).apply { offset(corner.left.toFloat(), corner.top.toFloat()) }
    }

    private companion object {
        val PALETTE = Palette.of(Colour.SUNRISE, emptyList())

        /** First and last alarms, among them the shortest and the longest times. */
        val SPANS = listOf(6 * 60 to 9 * 60, 10 * 60 to 12 * 60 + 55, 23 * 60 + 30 to 30)

        /** From one cell to a whole page, and on both sides of where the widgets take another form. */
        val SIZES = mapOf(
            Kind.SWITCH to grid(listOf(48, 109, 110, 160, 239, 240, 299, 300, 400), listOf(48, 54, 55, 79, 80, 139, 140, 149, 150, 185, 186, 199, 200)),
            // All others that show a switch differ from it only in how large they usually are, except for the time of day.
            Kind.CLOCK to grid(listOf(239, 240, 299, 300, 400), listOf(149, 150, 169, 170, 204, 300)),
            Kind.DIAL to grid(listOf(48, 80, 119, 120, 172, 260), listOf(48, 80, 119, 125, 180, 390)),
            Kind.WEEK to grid(listOf(56, 110, 180, 294, 330, 400), listOf(48, 64, 65, 200)),
        )

        fun grid(widths: List<Int>, heights: List<Int>) = widths.flatMap { width -> heights.map { SizeF(width.toFloat(), it.toFloat()) } }
    }
}
