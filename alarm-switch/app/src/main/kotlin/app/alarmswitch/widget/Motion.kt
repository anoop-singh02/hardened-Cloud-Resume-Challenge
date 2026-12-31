package app.alarmswitch.widget

import android.graphics.Path
import android.graphics.PathIterator
import android.graphics.RectF
import android.os.Build.VERSION_CODES.BAKLAVA
import android.widget.RemoteViews
import androidx.annotation.RequiresApi
import androidx.compose.remote.core.operations.Header
import androidx.compose.remote.creation.RemoteComposeWriter
import androidx.compose.remote.creation.RemoteComposeWriter.HTag
import androidx.compose.remote.creation.dsl.RcAnimationCurve
import androidx.compose.remote.creation.dsl.RcCanvas
import androidx.compose.remote.creation.dsl.RcCanvasScope
import androidx.compose.remote.creation.dsl.RcFloat
import androidx.compose.remote.creation.dsl.RcPaintStyle
import androidx.compose.remote.creation.dsl.RcPath
import androidx.compose.remote.creation.dsl.RcProfile
import androidx.compose.remote.creation.dsl.RcProfileFlags
import androidx.compose.remote.creation.dsl.RcStrokeCap
import androidx.compose.remote.creation.dsl.RcTileMode
import androidx.compose.remote.creation.dsl.RcTimeAttr
import androidx.compose.remote.creation.dsl.arraySpline
import androidx.compose.remote.creation.dsl.clamp
import androidx.compose.remote.creation.dsl.ifElse
import androidx.compose.remote.creation.dsl.max
import androidx.compose.remote.creation.dsl.min
import androidx.compose.remote.creation.dsl.minus
import androidx.compose.remote.creation.dsl.plus
import androidx.compose.remote.creation.dsl.times
import androidx.compose.remote.creation.modifiers.RecordingModifier
import app.alarmswitch.Ink
import app.alarmswitch.Paper
import app.alarmswitch.core.Palette
import app.alarmswitch.core.faded
import java.time.Instant
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * A widget that moves until it looks like [end]. From the start a tap does what it does there.
 *
 * It is a drawing that the home screen plays by itself: written here, sent there as bytes, and nothing
 * of this app runs while it plays. Android wants such a drawing to be the whole widget. It cannot be
 * put on top of anything, so it has to [draw] its own shape, and it has buttons of its own.
 *
 * It lasts [seconds] and comes to rest, after which it costs nothing. The home screen may load it again
 * much later, for example after a restart. What happened at [since] is old news then, so it starts at the end.
 */
@RequiresApi(BAKLAVA)
internal fun film(end: Still, seconds: Float, since: Instant, draw: Film.() -> Unit): RemoteViews {
    val places = end.places()
    val writer = RemoteComposeWriter(PLAYER.profile, HTag(Header.DOC_WIDTH, end.width.toInt()), HTag(Header.DOC_HEIGHT, end.height.toInt()))
    places.forEachIndexed { i, (place, button) ->
        writer.addClickArea(i, button.spoken, place.left.toFloat(), place.top.toFloat(), place.right.toFloat(), place.bottom.toFloat(), null)
    }
    writer.root {
        writer.startCanvas(RecordingModifier().fillMaxSize())
        RcCanvas(writer) { Film(this, end, seconds, since).draw() }
        writer.endCanvas()
    }
    val bytes = writer.encodeToByteArray()
    check(bytes.size < MOST_BYTES) { "It would have ${bytes.size} bytes" }
    return RemoteViews(RemoteViews.DrawInstructions.Builder(listOf(bytes)).build()).apply {
        // There are no views in it that could have names, so its buttons have numbers.
        places.forEachIndexed { i, (_, button) -> setOnClickPendingIntent(i, button.does) }
    }
}

/** What every Android with a player for these understands. */
internal const val FILM_VERSION = 6
private val PLAYER = RcProfile.core(docApiLevel = FILM_VERSION, profileFlags = RcProfileFlags.Baseline)

private const val OLD_NEWS_SECONDS = 30f

/** Half a megabyte can be on its way to a home screen at once. With hundreds of alarms, all widgets together could be more. */
private const val MOST_BYTES = 150_000

internal class Film(val canvas: RcCanvasScope, private val end: Still, seconds: Float, since: Instant) : Paper<RcFloat>() {
    val dp = end.dp

    // How large the widget is, and how much larger than the home screen has said. That can be less than nothing.
    private val width = canvas.width
    private val height = canvas.height
    private val wider = (width - end.width).flush()
    private val higher = (height - end.height).flush()

    /** One, unless it is larger. */
    private val growth = max(max(width / end.width, height / end.height), 1f).flush()

    /** The shape of a widget. */
    val plate: RcPath get() = outline(Box(0f.n, 0f.n, width, height), end.round.n)

    /** The thin line around it. See widget_edge.xml. */
    fun edge() = box(0f.n, 0f.n, width, height, Ink.Plain(Palette.WHITE.faded(0.08f)), round = end.round.n, line = dp)

    /** A box whose edges move with the size of the widget. */
    class Box(val left: RcFloat, val top: RcFloat, val right: RcFloat, val bottom: RcFloat) {
        val x: RcFloat by lazy { ((left + right) * 0.5f).flush() }
        val y: RcFloat by lazy { ((top + bottom) * 0.5f).flush() }
        val width: RcFloat by lazy { (right - left).flush() }
        val height: RcFloat by lazy { (bottom - top).flush() }

        /** For ends that are as round as can be. */
        val round: RcFloat by lazy { (min(width, height) * 0.5f).flush() }
    }

    /** Where a view really is. */
    fun box(still: Still, id: Int): Box = with(canvas) {
        val said = still.box(id) ?: RectF()
        val pulls = still.pulls(id)
        Box(right(said.left.rf, pulls.left), down(said.top.rf, pulls.top), right(said.right.rf, pulls.right), down(said.bottom.rf, pulls.bottom))
    }

    private fun right(from: RcFloat, pull: Float) = if (pull == 0f) from else (wider * pull + from).flush()
    private fun down(from: RcFloat, pull: Float) = if (pull == 0f) from else (higher * pull + from).flush()

    /** Draws what is in a view, where that really is. */
    fun inside(still: Still, id: Int, draw: () -> Unit) {
        val pull = still.pull(id)
        if (pull.x == 0f && pull.y == 0f) return draw()
        canvas.save {
            translate(wider * pull.x, higher * pull.y)
            draw()
        }
    }

    /** Draws something that fills the widget. */
    fun stretched(draw: () -> Unit) = canvas.save {
        scale(width / end.width, height / end.height)
        draw()
    }

    /** Draws only what is inside of a circle around a point in a view. If it covers the widget, it does so at any size. */
    fun around(still: Still, id: Int, x: RcFloat, y: RcFloat, radius: RcFloat, draw: () -> Unit) = canvas.save {
        val pull = still.pull(id)
        clipPath(circle(right(x, pull.x), down(y, pull.y), (radius * growth).flush()))
        draw()
    }

    /** The time since the film appeared. It stops at its end. */
    private val clock: RcFloat = with(canvas) {
        val running = seconds.rf.anim(seconds, RcAnimationCurve.CubicLinear, floatArrayOf(), 0f).flush()
        val hoursAgo = timeAttribute(remoteLong(since.toEpochMilli()), RcTimeAttr.TimeFromNowHr)
        ifElse(hoursAgo * -3600f - OLD_NEWS_SECONDS, seconds.rf, running).flush()
    }

    // What is worked out once does not have to be sent again.
    private val scales = mutableMapOf<Triple<RcFloat, Float, Float>, RcFloat>()
    private val curves = mutableMapOf<Any, RcFloat>()

    /** From 0 to 1, evenly. */
    fun part(from: Float, lasts: Float): RcFloat = with(canvas) { clamp((clock - from) / lasts, 0f.rf, 1f.rf) }

    fun ease(from: Float, lasts: Float, how: Ease): RcFloat = follow(how, from, lasts) { how.samples() }

    /** From 0 to 1 like something with weight on a spring: it goes too far by [bounce], and settles. */
    fun spring(from: Float, lasts: Float, bounce: Float = 0.14f): RcFloat = follow(bounce, from, lasts) { springCurve(bounce) }

    private fun follow(key: Any, from: Float, lasts: Float, curve: () -> FloatArray): RcFloat =
        arraySpline(curves.getOrPut(key) { canvas.remoteFloatArray(curve()) }, part(from, lasts))

    fun path(path: Path): RcPath = canvas.remotePathData {
        val at = FloatArray(8)
        val parts = path.pathIterator
        while (parts.hasNext()) {
            when (parts.next(at, 0)) {
                PathIterator.VERB_MOVE -> moveTo(at[0], at[1])
                PathIterator.VERB_LINE -> lineTo(at[2], at[3])
                PathIterator.VERB_QUAD -> quadTo(at[2], at[3], at[4], at[5])
                PathIterator.VERB_CONIC -> conicTo(at[2], at[3], at[4], at[5], at[6])
                PathIterator.VERB_CUBIC -> cubicTo(at[2], at[3], at[4], at[5], at[6], at[7])
                PathIterator.VERB_CLOSE -> close()
            }
        }
    }

    /** A box with round corners. */
    fun outline(box: Box, round: RcFloat = box.round): RcPath {
        val (left, top) = box.left.toFloat() to box.top.toFloat()
        val (right, bottom) = box.right.toFloat() to box.bottom.toFloat()
        val (fromLeft, fromTop) = (box.left + round).toFloat() to (box.top + round).toFloat()
        val (toRight, toBottom) = (box.right - round).toFloat() to (box.bottom - round).toFloat()
        // With this weight it is a quarter of a circle.
        val quarter = sqrt(0.5f)
        return canvas.remotePathData {
            moveTo(fromLeft, top)
            lineTo(toRight, top)
            conicTo(right, top, right, fromTop, quarter)
            lineTo(right, toBottom)
            conicTo(right, bottom, toRight, bottom, quarter)
            lineTo(fromLeft, bottom)
            conicTo(left, bottom, left, toBottom, quarter)
            lineTo(left, fromTop)
            conicTo(left, top, fromLeft, top, quarter)
            close()
        }
    }

    /** The outline of a circle, whose middle and size may change while the film runs. */
    fun circle(x: RcFloat, y: RcFloat, radius: RcFloat): RcPath {
        fun h(by: Float) = (radius * by + x).toFloat()
        fun v(by: Float) = (radius * by + y).toFloat()
        val c = 0.5522848f
        return canvas.remotePathData {
            moveTo(h(1f), v(0f))
            cubicTo(h(1f), v(c), h(c), v(1f), h(0f), v(1f))
            cubicTo(h(-c), v(1f), h(-1f), v(c), h(-1f), v(0f))
            cubicTo(h(-1f), v(-c), h(-c), v(-1f), h(0f), v(-1f))
            cubicTo(h(c), v(-1f), h(1f), v(-c), h(1f), v(0f))
            close()
        }
    }

    override val Float.n get() = with(canvas) { rf }
    override fun RcFloat.scaled(by: Float, plus: Float) = scales.getOrPut(Triple(this, by, plus)) { (this * by + plus).flush() }

    override fun box(left: RcFloat, top: RcFloat, right: RcFloat, bottom: RcFloat, ink: Ink<RcFloat>, strength: RcFloat?, round: RcFloat?, line: Float) {
        use(ink, strength, line)
        if (round == null && line == 0f) return canvas.drawRect(left, top, right, bottom)
        val half = line / 2
        val corner = ((round ?: 0f.n) - half).flush()
        canvas.drawRoundRect(left + half, top + half, right - half, bottom - half, corner, corner)
    }

    override fun circle(x: RcFloat, y: RcFloat, radius: RcFloat, ink: Ink<RcFloat>, strength: RcFloat?, line: Float) {
        use(ink, strength, line)
        canvas.drawCircle(x, y, radius)
    }

    override fun stroke(x1: RcFloat, y1: RcFloat, x2: RcFloat, y2: RcFloat, thick: Float, ink: Ink<RcFloat>, strength: RcFloat?) {
        use(ink, strength, thick)
        canvas.drawLine(x1, y1, x2, y2)
    }

    /** Draws an outline, all of it with the same colour. */
    fun fill(path: Path, colour: Int, strength: RcFloat? = null) {
        use(Ink.Plain(colour), strength)
        canvas.drawPath(path(path))
    }

    private fun use(ink: Ink<RcFloat>, strength: RcFloat?, line: Float = 0f) = canvas.paint {
        // A colour can be see-through to begin with. A gradient has that in itself.
        val full = if (ink is Ink.Plain) (ink.colour ushr 24) / 255f else 1f
        color(if (ink is Ink.Plain) ink.colour else Palette.WHITE)
        alpha(strength?.scaled(full) ?: full.n)
        when (ink) {
            is Ink.Plain -> clearShader()
            is Ink.Glow -> radialGradient(ink.x, ink.y, ink.radius, ink.fade.colours, ink.fade.places, RcTileMode.Clamp)
            is Ink.Blend -> linearGradient(ink.x1, ink.y1, ink.x2, ink.y2, ink.fade.colours, ink.fade.places, RcTileMode.Clamp)
        }
        style(if (line > 0) RcPaintStyle.Stroke else RcPaintStyle.Fill)
        if (line > 0) {
            strokeWidth(line)
            strokeCap(RcStrokeCap.Round)
        }
    }
}

/** How something moves when it does not bounce. The numbers are those of a cubic Bézier curve. */
internal enum class Ease(private val x1: Float, private val y1: Float, private val x2: Float, private val y2: Float) {
    OUT(0.05f, 0.7f, 0.1f, 1f),
    BOTH(0.35f, 0f, 0.1f, 1f),
    ;

    /** How far it has come at [time], both from 0 to 1. */
    fun at(time: Float): Float = bezier(y1, y2, search { bezier(x1, x2, it) < time })

    /** When it has come as far as [share]. */
    fun whenAt(share: Float): Float = search { at(it) < share }

    fun samples() = FloatArray(SAMPLES) { at(it / (SAMPLES - 1f)) }

    private fun bezier(a: Float, b: Float, t: Float) = 3 * (1 - t) * (1 - t) * t * a + 3 * (1 - t) * t * t * b + t * t * t

    private fun search(tooLow: (Float) -> Boolean): Float {
        var low = 0f
        var high = 1f
        repeat(20) {
            val middle = (low + high) / 2
            if (tooLow(middle)) low = middle else high = middle
        }
        return (low + high) / 2
    }
}

private const val SAMPLES = 33

/** The way of a weight on a spring from 0 to 1, until it is as good as at rest. */
internal fun springCurve(bounce: Float): FloatArray {
    val log = -ln(bounce)
    val damping = log / sqrt((PI * PI).toFloat() + log * log)
    val speed = -ln(0.005f) / damping
    val swing = speed * sqrt(1 - damping * damping)
    return FloatArray(SAMPLES) {
        val t = it / (SAMPLES - 1f)
        if (it == SAMPLES - 1) 1f else 1 - exp(-damping * speed * t) * (cos(swing * t) + damping * speed / swing * sin(swing * t))
    }
}
