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
import androidx.compose.remote.creation.dsl.RcPath
import androidx.compose.remote.creation.dsl.RcProfile
import androidx.compose.remote.creation.dsl.RcProfileFlags
import androidx.compose.remote.creation.dsl.RcTimeAttr
import androidx.compose.remote.creation.dsl.arraySpline
import androidx.compose.remote.creation.dsl.clamp
import androidx.compose.remote.creation.dsl.ifElse
import androidx.compose.remote.creation.dsl.minus
import androidx.compose.remote.creation.dsl.plus
import androidx.compose.remote.creation.modifiers.RecordingModifier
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
 * put on top of anything, so it has to have the right [shape] and buttons of its own.
 *
 * It lasts [seconds] and comes to rest, after which it costs nothing. The home screen may load it again
 * much later, for example after a restart. What happened at [since] is old news then, so it starts at the end.
 */
@RequiresApi(BAKLAVA)
internal fun film(end: Still, seconds: Float, since: Instant, shape: Path = end.plate, draw: Film.() -> Unit): RemoteViews {
    val places = end.places()
    val writer = RemoteComposeWriter(PLAYER.profile, HTag(Header.DOC_WIDTH, end.width.toInt()), HTag(Header.DOC_HEIGHT, end.height.toInt()))
    places.forEachIndexed { i, (place, button) ->
        writer.addClickArea(i, button.spoken, place.left.toFloat(), place.top.toFloat(), place.right.toFloat(), place.bottom.toFloat(), null)
    }
    writer.root {
        writer.startCanvas(RecordingModifier().fillMaxSize())
        RcCanvas(writer) {
            // The home screen has the last word on the size.
            scale(width / end.width, height / end.height)
            val film = Film(this, end, seconds, since)
            clipPath(film.path(shape))
            film.draw()
        }
        writer.endCanvas()
    }
    return RemoteViews(RemoteViews.DrawInstructions.Builder(listOf(writer.encodeToByteArray())).build()).apply {
        // There are no views in it that could have names, so its buttons have numbers.
        places.forEachIndexed { i, (_, button) -> setOnClickPendingIntent(i, button.does) }
    }
}

/** What every Android with a player for these understands. */
internal const val FILM_VERSION = 6
private val PLAYER = RcProfile.core(docApiLevel = FILM_VERSION, profileFlags = RcProfileFlags.Baseline)

private const val OLD_NEWS_SECONDS = 30f

internal class Film(val canvas: RcCanvasScope, private val end: Still, seconds: Float, since: Instant) {
    val dp = end.dp

    /** The time since the film appeared. It stops at its end. */
    private val clock: RcFloat = with(canvas) {
        val running = seconds.rf.anim(seconds, RcAnimationCurve.CubicLinear, floatArrayOf(), 0f).flush()
        val hoursAgo = timeAttribute(remoteLong(since.toEpochMilli()), RcTimeAttr.TimeFromNowHr)
        ifElse(hoursAgo * -3600f - OLD_NEWS_SECONDS, seconds.rf, running).flush()
    }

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

    /** Paints over everything. */
    fun fill(colour: Int) {
        colour(colour)
        canvas.drawRect(0f, 0f, end.width, end.height)
    }

    /** A box with round ends. */
    fun pill(box: RectF) = canvas.drawRoundRect(box.left, box.top, box.right, box.bottom, box.height() / 2, box.height() / 2)

    fun colour(colour: Int, strength: RcFloat? = null) = canvas.paint {
        color(colour)
        // A colour can be see-through to begin with.
        if (strength != null) alpha(strength * ((colour ushr 24) / 255f))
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
