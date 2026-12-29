package app.alarmswitch.widget

import android.content.Context
import android.graphics.Matrix
import android.graphics.Path
import android.graphics.PointF
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Region
import android.graphics.RegionIterator
import android.util.SizeF
import android.view.Gravity
import android.view.View
import android.view.View.MeasureSpec
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.RemoteViews
import android.widget.TextView
import androidx.core.graphics.PathParser
import androidx.core.view.children
import androidx.core.view.descendants
import kotlin.math.roundToInt
import org.xmlpull.v1.XmlPullParser

/**
 * A widget as the home screen shows it when nothing moves, laid out here to see where everything
 * ends up. A film begins with one of these and ends with another, so the two cannot drift apart.
 *
 * The home screen may give it a little more or less room than it has said. So this also knows how
 * everything moves with the size, see [pull].
 */
internal class Still private constructor(private val sheet: Sheet, private val views: Views, private val part: ViewGroup) {
    private val root get() = views.root
    val width get() = root.width.toFloat()
    val height get() = root.height.toFloat()
    val dp get() = root.resources.displayMetrics.density

    /** How round the corners of a widget are. See widget_plate.xml. */
    val round get() = root.resources.getDimension(android.R.dimen.system_app_widget_background_radius)

    constructor(context: Context, sheet: Sheet, size: SizeF) : this(sheet, Views(context, sheet.views, size))
    private constructor(sheet: Sheet, views: Views) : this(sheet, views, views.root)

    /** The smaller sheets in it, each of which may have the same names in it. */
    val parts: List<Still> = sheet.parts.groupBy({ it.first }, { it.second }).flatMap { (id, sheets) ->
        part.findViewById<ViewGroup>(id).children.toList().zip(sheets) { view, sheet -> Still(sheet, views, view as ViewGroup) }
    }

    /**
     * What a finger hits, and where. No two places overlap: whatever lies on top has cut a hole into the rest.
     * What reaches an edge of the widget goes on beyond it, in case there is more room than the home screen has said.
     */
    fun places(): List<Pair<Rect, Sheet.Button>> {
        val free = Region(-BEYOND, -BEYOND, root.width + BEYOND, root.height + BEYOND)
        return buttons().asReversed().flatMap { (place, button) ->
            val left = RegionIterator(Region(free).apply { op(place, Region.Op.INTERSECT) })
            free.op(place, Region.Op.DIFFERENCE)
            generateSequence { Rect().takeIf(left::next) }.map { it to button }.toList()
        }
    }

    /** The lowest ones first. */
    private fun buttons(): List<Pair<Rect, Sheet.Button>> =
        sheet.buttons.mapNotNull { (id, button) -> view<View>(id)?.let { beyond(views.place(it)) to button } } + parts.flatMap { it.buttons() }

    private fun beyond(place: Rect) = Rect(
        if (place.left <= 0) -BEYOND else place.left,
        if (place.top <= 0) -BEYOND else place.top,
        if (place.right >= root.width) root.width + BEYOND else place.right,
        if (place.bottom >= root.height) root.height + BEYOND else place.bottom,
    )

    /** One word of a text, as an outline that is in its place already. */
    class Word(val text: String, val outline: Path, val left: Float, val right: Float, val baseline: Float, val size: Float) {
        val middle get() = (left + right) / 2
    }

    /** The view called [id], unless it is hidden. */
    fun <T : View> view(id: Int): T? = part.findViewById<T>(id)?.takeIf { it.isShownIn(root) }

    private fun View.isShownIn(root: View): Boolean =
        this === root || visibility == View.VISIBLE && (parent as? View)?.isShownIn(root) != false

    fun box(id: Int): RectF? = view<View>(id)?.let(::box)

    private fun box(view: View) = RectF(views.place(view))

    /** How far each edge of a view moves for every pixel that the widget is wider or higher. */
    fun pulls(id: Int): RectF = view<View>(id)?.let(views.pulls::get) ?: RectF()

    /** The same for what is in the view: a text that begins at its left edge, or something in the middle. */
    fun pull(id: Int): PointF {
        val pulls = pulls(id)
        val text = view<View>(id) as? TextView
        val left = text != null && text.gravity and Gravity.HORIZONTAL_GRAVITY_MASK == Gravity.LEFT
        return PointF(if (left) pulls.left else pulls.centerX(), pulls.centerY())
    }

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

    /** All views of a widget, laid out for one [size]. */
    private class Views(context: Context, views: RemoteViews, size: SizeF) {
        val root = FrameLayout(context).apply { addView(views.apply(context, this)) }

        val pulls: Map<View, RectF>

        init {
            val density = context.resources.displayMetrics.density
            val width = (size.width * density).roundToInt()
            val height = (size.height * density).roundToInt()
            val wider = layOut(width + MORE, height)
            val higher = layOut(width, height + MORE)
            pulls = layOut(width, height).mapValues { (view, place) ->
                fun pull(now: Int, larger: Int) = (larger - now) / MORE.toFloat()
                val (x, y) = wider.getValue(view) to higher.getValue(view)
                RectF(pull(place.left, x.left), pull(place.top, y.top), pull(place.right, x.right), pull(place.bottom, y.bottom))
            }
        }

        /** Says where every view is when the widget has this size. */
        private fun layOut(width: Int, height: Int): Map<View, Rect> {
            root.measure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY))
            root.layout(0, 0, width, height)
            return root.descendants.associateWith(::place)
        }

        fun place(view: View) = Rect(0, 0, view.width, view.height).also { root.offsetDescendantRectToMyCoords(view, it) }
    }

    companion object {
        /** By how many pixels it grows to see what moves. Seven days can share this, or two halves. */
        private const val MORE = 56

        private const val BEYOND = 2000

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
