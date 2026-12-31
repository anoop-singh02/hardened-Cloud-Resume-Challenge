package app.alarmswitch

import app.alarmswitch.core.Palette
import app.alarmswitch.core.Palette.Companion.WHITE
import app.alarmswitch.core.Step
import app.alarmswitch.core.faded
import java.time.LocalTime
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.sin

/** The face of a clock with a mark for each alarm, where the hour hand is when that rings. All lengths are in pixels. */
internal class Dial(val x: Float, val y: Float, val radius: Float, val dp: Float, steps: List<Step>) {
    /** A line from the edge towards the middle, as long as the alarm is loud. [way] is how far along the row of them it is. */
    class Mark(private val step: Step, private val way: Float, private val dial: Dial) {
        val state = step.state
        val end = EDGE - 0.07f - 0.17f * step.loudness / 100
        private val direction = direction(step.minute / 720f)

        /** Where it is this far from the middle. */
        fun x(at: Float) = dial.x + at * dial.radius * direction.first
        fun y(at: Float) = dial.y + at * dial.radius * direction.second

        fun colour(palette: Palette): Int = palette.along(way)

        /** Whether they look the same, if both of them ring. */
        fun isLike(other: Mark) = step.minute == other.step.minute && step.loudness == other.step.loudness && way == other.way
    }

    val marks: List<Mark> = steps.mapIndexed { i, step -> Mark(step, if (steps.size == 1) 1f else i / (steps.size - 1f), this) }

    /** So thin that there is a gap between any two of them. */
    val thick: Float = min(0.026f, 0.0048f * (steps.zipWithNext { a, b -> (b.minute - a.minute).mod(24 * 60) }.minOrNull() ?: 60)) * radius

    /** A dot for an hour, which a mark can cover. */
    class Hour(val x: Float, val y: Float, val large: Boolean, val covered: Boolean)

    val hours: List<Hour> = List(12) { hour ->
        val (across, down) = direction(hour / 12f)
        val covered = steps.any { (it.minute - hour * 60 + 360).mod(720) - 360 in -12..12 }
        Hour(x + 0.82f * radius * across, y + 0.82f * radius * down, large = hour % 3 == 0, covered)
    }

    /** Where the light comes from: behind the edge, where most of the marks are. */
    val sun: Pair<Float, Float> = run {
        val all = steps.map { direction(it.minute / 720f) }
        val (across, down) = all.map { it.first }.sum() to all.map { it.second }.sum()
        val far = hypot(across, down)
        if (far < 0.1f * steps.size || far == 0f) x to y
        else x + 0.86f * radius * across / far to y + 0.86f * radius * down / far
    }

    companion object {
        /** Where marks begin, as a share of the radius, and where one ends that does not ring. */
        const val EDGE = 0.93f
        const val SHORT = 0.885f

        /** From the middle of a clock, how far to go to the right and down after this much of a whole turn. */
        fun direction(turn: Float): Pair<Float, Float> = (2 * PI * turn - PI / 2).let { cos(it).toFloat() to sin(it).toFloat() }
    }
}

/** All but the hands. [light] runs from 0, when the alarms are off, to 1. */
internal fun <N> Paper<N>.dial(dial: Dial, palette: Palette, light: N) {
    face(dial, palette, light, dial.sun.first.n, dial.sun.second.n) { if (it.covered) light.scaled(-1f, 1f) else null }
    for (mark in dial.marks) {
        if (mark.state == Step.State.OFF) dim(dial, mark, null) else { dim(dial, mark, light.scaled(-1f, 1f)); lit(dial, mark, palette, light) }
    }
}

/** The face with its hours. The light comes from ([x], [y]), and of each hour there is as much to see as [there] says. */
internal fun <N> Paper<N>.face(dial: Dial, palette: Palette, light: N, x: N, y: N, there: (Dial.Hour) -> N?) = with(dial) {
    fun face(ink: Ink<N>, strength: N? = null, line: Float = 0f) = circle(dial.x.n, dial.y.n, (radius - line / 2).n, ink, strength, line)
    face(Ink.Blend(0f, dial.y - radius, 0f, dial.y + radius, Fade(0f to palette.sky, 1f to palette.night)))
    with(palette) {
        face(Ink.Glow(x, y, (1.05f * radius).n, Fade(0f to dawn.faded(0.55f), 0.35f to haze.faded(0.44f), 0.7f to deep.faded(0.31f), 1f to deep.faded(0f))), light)
    }
    face(Ink.Plain(WHITE.faded(0.09f)), line = dp)
    for (hour in hours) {
        val size = if (hour.large) 0.0245f else 0.0165f
        circle(hour.x.n, hour.y.n, (size * radius).n, Ink.Plain(WHITE.faded(if (hour.large) 0.55f else 0.24f)), there(hour))
    }
}

/** A mark that has grown by [share]. */
internal fun <N> Paper<N>.lit(dial: Dial, mark: Dial.Mark, palette: Palette, share: N) {
    val colour = mark.colour(palette).faded(if (mark.state == Step.State.PASSED) 0.35f else 1f)
    val (from, to) = Dial.SHORT to mark.end
    stroke(
        mark.x(Dial.EDGE).n, mark.y(Dial.EDGE).n,
        share.scaled(mark.x(to) - mark.x(from), mark.x(from)), share.scaled(mark.y(to) - mark.y(from), mark.y(from)),
        dial.thick, Ink.Plain(colour), share,
    )
}

/** What a mark looks like when it does not ring. */
internal fun <N> Paper<N>.dim(dial: Dial, mark: Dial.Mark, strength: N?) = stroke(
    mark.x(Dial.EDGE).n, mark.y(Dial.EDGE).n, mark.x(Dial.SHORT).n, mark.y(Dial.SHORT).n, dial.thick, Ink.Plain(WHITE.faded(0.30f)), strength,
)

/** The two hands of a clock around a point, at a time, and what holds them together. */
internal class Hands(private val x: Float, private val y: Float, private val radius: Float, private val at: LocalTime) {
    fun <N> Paper<N>.hour(palette: Palette, light: N) = hand((at.hour % 12 + at.minute / 60f) / 12, HOUR, 0.085f, palette, light)

    fun <N> Paper<N>.minute(palette: Palette, light: N) {
        hand((at.minute + at.second / 60f) / 60, MINUTE, 0.05f, palette, light)
        fun hub(size: Float, colour: Int, strength: N? = null) = circle(x.n, y.n, (size * radius).n, Ink.Plain(colour), strength)
        hub(HUB, 0xFF8A90A0.toInt())
        hub(HUB, palette.lit, light)
        hub(0.03f, palette.night)
    }

    private fun <N> Paper<N>.hand(turn: Float, long: Float, thick: Float, palette: Palette, light: N) {
        val (across, down) = Dial.direction(turn)
        val tip = (long - thick / 2) * radius
        fun line(thick: Float, colour: Int, strength: N? = null) =
            stroke(x.n, y.n, (x + tip * across).n, (y + tip * down).n, thick * radius, Ink.Plain(colour), strength)
        // The words below it are as bright as it is. Without a dark edge, it would make other numbers of them.
        line(thick + 2 * RIM, palette.night)
        line(thick, WHITE, light.scaled(0.28f, 0.72f))
    }

    companion object {
        /** Lengths, as shares of the radius. */
        const val HOUR = 0.46f
        const val MINUTE = 0.70f
        const val HUB = 0.075f

        /** The dark edge around both hands. */
        const val RIM = 0.02f
    }
}
