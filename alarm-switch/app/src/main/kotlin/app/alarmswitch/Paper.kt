package app.alarmswitch

import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader.TileMode
import app.alarmswitch.core.Palette
import app.alarmswitch.core.faded

/** What something is painted with. The places in it are numbers of a [Paper]. */
internal sealed interface Ink<out N> {
    class Plain(val colour: Int) : Ink<Nothing>

    /** Light that spreads from a point. */
    class Glow<N>(val x: N, val y: N, val radius: N, val fade: Fade) : Ink<N>

    /** From one line to another. */
    class Blend(val x1: Float, val y1: Float, val x2: Float, val y2: Float, val fade: Fade) : Ink<Nothing>
}

/** Colours that turn into each other, and how far along the way each of them is, from 0 to 1. */
internal class Fade(vararg marks: Pair<Float, Int>) {
    val places = FloatArray(marks.size) { marks[it].first }
    val colours = IntArray(marks.size) { marks[it].second }
}

/**
 * Something to draw on: a [Picture], or a film, in which a number [N] can change while it plays. What the
 * app looks like is written down only once, in terms of this, so that a film ends with the very picture
 * that takes its place. Everything is in pixels. [N] is left out where something has its full strength.
 */
internal abstract class Paper<N> {
    abstract val Float.n: N

    /** This number, made larger or smaller, and moved. */
    abstract fun N.scaled(by: Float, plus: Float = 0f): N

    /** A box whose corners may be [round]. With a [line], only that is drawn, along the edge. */
    abstract fun box(left: N, top: N, right: N, bottom: N, ink: Ink<N>, strength: N? = null, round: N? = null, line: Float = 0f)

    abstract fun circle(x: N, y: N, radius: N, ink: Ink<N>, strength: N? = null, line: Float = 0f)

    /** A line with round ends. */
    abstract fun stroke(x1: N, y1: N, x2: N, y2: N, thick: Float, ink: Ink<N>, strength: N? = null)
}

/** For everything that stands still, and for the screens of the app. */
internal class Picture(private val canvas: Canvas) : Paper<Float>() {
    // Without dithering, one would see steps in a night sky.
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG).apply { strokeCap = Paint.Cap.ROUND }

    override val Float.n get() = this
    override fun Float.scaled(by: Float, plus: Float) = this * by + plus

    override fun box(left: Float, top: Float, right: Float, bottom: Float, ink: Ink<Float>, strength: Float?, round: Float?, line: Float) {
        val half = line / 2
        val corner = (round ?: 0f) - half
        if (use(ink, strength, line)) canvas.drawRoundRect(left + half, top + half, right - half, bottom - half, corner, corner, paint)
    }

    override fun circle(x: Float, y: Float, radius: Float, ink: Ink<Float>, strength: Float?, line: Float) {
        if (use(ink, strength, line)) canvas.drawCircle(x, y, radius, paint)
    }

    override fun stroke(x1: Float, y1: Float, x2: Float, y2: Float, thick: Float, ink: Ink<Float>, strength: Float?) {
        if (use(ink, strength, thick)) canvas.drawLine(x1, y1, x2, y2, paint)
    }

    /** False if there would be nothing to see. */
    private fun use(ink: Ink<Float>, strength: Float?, line: Float): Boolean {
        paint.color = (if (ink is Ink.Plain) ink.colour else Palette.WHITE).faded(strength ?: 1f)
        paint.shader = when (ink) {
            is Ink.Plain -> null
            is Ink.Glow -> RadialGradient(ink.x, ink.y, ink.radius, ink.fade.colours, ink.fade.places, TileMode.CLAMP)
            is Ink.Blend -> LinearGradient(ink.x1, ink.y1, ink.x2, ink.y2, ink.fade.colours, ink.fade.places, TileMode.CLAMP)
        }
        paint.style = if (line > 0) Paint.Style.STROKE else Paint.Style.FILL
        paint.strokeWidth = line
        return paint.alpha > 0
    }
}
