package app.alarmswitch.widget

import android.content.Context
import android.graphics.Matrix
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Region
import android.graphics.RegionIterator
import android.util.SizeF
import android.view.View
import android.view.View.MeasureSpec
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.RemoteViews
import android.widget.TextView
import androidx.core.graphics.PathParser
import androidx.core.view.children
import kotlin.math.roundToInt
import org.xmlpull.v1.XmlPullParser

/**
 * A widget as the home screen shows it when nothing moves, laid out here to see where everything
 * ends up. A film begins with one of these and ends with another, so the two cannot drift apart.
 */
internal class Still private constructor(private val sheet: Sheet, private val root: ViewGroup, private val part: ViewGroup) {
    val width get() = root.width.toFloat()
    val height get() = root.height.toFloat()
    val dp get() = root.resources.displayMetrics.density

    /** Its shape, unless it is a sun. See widget_plate.xml. */
    val plate: Path get() {
        val round = root.resources.getDimension(android.R.dimen.system_app_widget_background_radius)
        return Path().apply { addRoundRect(0f, 0f, width, height, round, round, Path.Direction.CW) }
    }

    constructor(context: Context, sheet: Sheet, size: SizeF) : this(sheet, laidOut(context, sheet.views, size))
    private constructor(sheet: Sheet, root: ViewGroup) : this(sheet, root, root)

    /** The smaller sheets in it, each of which may have the same names in it. */
    val parts: List<Still> = sheet.parts.groupBy({ it.first }, { it.second }).flatMap { (id, sheets) ->
        part.findViewById<ViewGroup>(id).children.toList().zip(sheets) { view, sheet -> Still(sheet, root, view as ViewGroup) }
    }

    /** What a finger hits, and where. No two places overlap: whatever lies on top has cut a hole into the rest. */
    fun places(): List<Pair<Rect, Sheet.Button>> {
        val free = Region(0, 0, root.width, root.height)
        return buttons().asReversed().flatMap { (place, button) ->
            val left = RegionIterator(Region(free).apply { op(place, Region.Op.INTERSECT) })
            free.op(place, Region.Op.DIFFERENCE)
            generateSequence { Rect().takeIf(left::next) }.map { it to button }.toList()
        }
    }

    /** The lowest ones first. */
    private fun buttons(): List<Pair<Rect, Sheet.Button>> =
        sheet.buttons.mapNotNull { (id, button) -> view<View>(id)?.let { place(it) to button } } + parts.flatMap { it.buttons() }

    /** One word of a text, as an outline that is in its place already. */
    class Word(val text: String, val outline: Path, val left: Float, val right: Float, val baseline: Float, val size: Float) {
        val middle get() = (left + right) / 2
    }

    /** The view called [id], unless it is hidden. */
    fun <T : View> view(id: Int): T? = part.findViewById<T>(id)?.takeIf { it.isShownIn(root) }

    private fun View.isShownIn(root: View): Boolean =
        this === root || visibility == View.VISIBLE && (parent as? View)?.isShownIn(root) != false

    fun box(id: Int): RectF? = view<View>(id)?.let(::box)

    private fun box(view: View) = RectF(place(view))

    private fun place(view: View) = Rect(0, 0, view.width, view.height).also { root.offsetDescendantRectToMyCoords(view, it) }

    /** The colour of a text. */
    fun colour(id: Int): Int = view<TextView>(id)?.currentTextColor ?: 0

    /** The colour of what is behind it. */
    fun ground(id: Int): Int = view<View>(id)?.backgroundTintList?.defaultColor ?: 0

    /** What a text says in the end, with dots if it was too long, in pieces that match [each]. */
    fun words(id: Int, each: Regex = WORD): List<Word> {
        val view = view<TextView>(id) ?: return emptyList()
        val layout = view.layout ?: return emptyList()
        val box = box(view)
        return (0 until minOf(layout.lineCount, view.maxLines)).flatMap { line ->
            val start = layout.getLineStart(line)
            val baseline = box.top + view.baseline + layout.getLineBaseline(line) - layout.getLineBaseline(0)
            each.findAll(layout.text.subSequence(start, layout.getLineEnd(line))).map { found ->
                val text = found.value
                val left = box.left + view.compoundPaddingLeft + layout.getPrimaryHorizontal(start + found.range.first)
                val outline = Path().also { view.paint.getTextPath(text, 0, text.length, left, baseline, it) }
                Word(text, outline, left, left + view.paint.measureText(text), baseline, view.textSize)
            }
        }
    }

    companion object {
        private fun laidOut(context: Context, views: RemoteViews, size: SizeF): ViewGroup {
            val density = context.resources.displayMetrics.density
            val width = (size.width * density).roundToInt()
            val height = (size.height * density).roundToInt()
            return FrameLayout(context).apply {
                addView(views.apply(context, this))
                measure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY))
                layout(0, 0, width, height)
            }
        }

        val WORD = Regex("""\S+""")
        val LETTER = Regex("""\S""")
    }
}

/** An outline from one of the app's own drawings, and how much of its colour it has. */
internal class Outline(val path: Path, val strength: Float)

/** The outlines in a [drawing], made as large as [box] and put there. */
internal fun Context.outlines(drawing: Int, box: RectF): List<Outline> {
    val outlines = mutableListOf<Outline>()
    val place = Matrix()
    resources.getXml(drawing).use { xml ->
        fun number(name: Int, otherwise: Float) =
            resources.obtainAttributes(xml, intArrayOf(name)).use { it.getFloat(0, otherwise) }
        while (xml.next() != XmlPullParser.END_DOCUMENT) {
            if (xml.eventType != XmlPullParser.START_TAG) continue
            when (xml.name) {
                "vector" -> {
                    val all = RectF(0f, 0f, number(android.R.attr.viewportWidth, 1f), number(android.R.attr.viewportHeight, 1f))
                    place.setRectToRect(all, box, Matrix.ScaleToFit.FILL)
                }
                "group" -> place.preTranslate(0f, number(android.R.attr.translateY, 0f))
                "path" -> {
                    val data = resources.obtainAttributes(xml, intArrayOf(android.R.attr.pathData)).use { it.getString(0) }
                    val path = PathParser.createPathFromPathData(data!!)
                    path.transform(place)
                    outlines += Outline(path, number(android.R.attr.fillAlpha, 1f))
                }
            }
        }
    }
    return outlines
}
