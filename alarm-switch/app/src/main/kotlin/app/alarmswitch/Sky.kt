package app.alarmswitch

import android.graphics.RectF
import app.alarmswitch.core.Palette
import app.alarmswitch.core.Palette.Companion.WHITE
import app.alarmswitch.core.faded
import app.alarmswitch.core.over
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/**
 * What this app looks like: a night with a curved horizon and, while the alarms are on, a light behind it.
 * The widgets, the main page and the icon are all windows onto this. Its lengths are in pixels.
 */
internal class Sky(
    val width: Float,
    val height: Float,
    val dp: Float,
    /** Where the sun comes up: this far from the left, and from the top. */
    val x: Float,
    val rim: Float,
    /** The radius of the planet below. */
    val planet: Float,
    /** How far the light reaches. */
    val reach: Float,
    /** The radius of the sun, or nothing where the knob of a switch stands for it. */
    val sun: Float = 0f,
    /** How far above the horizon the sun stands. If it does, a moon takes its place when the alarms are off. */
    val high: Float = 0f,
    stars: Int = 0,
    /** Where words or a switch are. Next to a word a star would look like a full stop, and at the edge of a switch like a bump. */
    clear: List<RectF> = emptyList(),
) {
    class Star(val x: Float, val y: Float, val radius: Float, val strength: Float)

    /** Always the same ones, so that nothing jumps when they are drawn again. */
    val stars: List<Star> = buildList {
        var seed = 7L
        fun next(): Float {
            seed = seed * 16807 % 2147483647
            return seed / 2147483647f
        }
        repeat(stars) {
            val (across, down, size) = List(3) { next() }
            val star = Star(across * width, down * minOf(height, rim), (0.45f + 0.5f * size) * dp, 0.10f + 0.55f * size * size * size)
            // Right at the edge of the moon, it would look like a bump.
            val atTheMoon = high > 0 && hypot(star.x - x, star.y - (rim - high)) < 1.3f * sun
            if (!atTheMoon && clear.none { it.contains(star.x, star.y) }) add(star)
        }
    }
}

/** [light] runs from 0, when it is night, to 1. */
internal fun <N> Paper<N>.sky(sky: Sky, palette: Palette, light: N) = with(sky) {
    val night = Fade(0f to palette.sky, 1f to palette.night)
    fun everywhere(ink: Ink<N>, strength: N? = null) = box(0f.n, 0f.n, width.n, height.n, ink, strength)
    everywhere(Ink.Blend(0f, 0f, 0f, height, night))
    for (star in stars) {
        circle(star.x.n, star.y.n, star.radius.n, Ink.Plain(WHITE), light.scaled(-0.45f * star.strength, 0.75f * star.strength))
    }

    // One that is wide and faint, and one close to the sun. Both grow as it rises.
    fun glow(radius: Float, fade: Fade) =
        everywhere(Ink.Glow(x.n, rim.n, light.scaled(0.5f * radius, 0.5f * radius), fade), light)
    with(palette) {
        glow(2.3f * reach, Fade(0f to haze.faded(0.60f), 0.30f to haze.faded(0.40f), 0.62f to deep.faded(0.33f), 1f to deep.faded(0f)))
        glow(reach, Fade(0f to sun, 0.07f to lit, 0.27f to dawn.faded(0.88f), 0.60f to haze.faded(0.47f), 1f to haze.faded(0f)))
    }

    if (high > 0) moon(x.n, (rim - high).n, sun, light.scaled(-1f, 1f))
    if (sun > 0) {
        val y = light.scaled(-high - 1.4f * sun, rim + 1.4f * sun)
        if (high > 0) sun(x.n, y, sun, palette, light, halo = 2.6f)
        else circle(x.n, y, sun.n, Ink.Glow(x.n, y, sun.n, Fade(0f to WHITE, 0.7f to palette.sun, 1f to palette.sun)), light)
    }

    fun planet(ink: Ink<N>, strength: N? = null, line: Float = 0f) = circle(x.n, (rim + planet).n, planet.n, ink, strength, line)
    planet(Ink.Blend(0f, rim, 0f, rim + max(30 * dp, height - rim), night))
    planet(Ink.Plain(WHITE.faded(0.12f)), line = 1.5f * dp)
    val (side, end) = palette.dawn.faded(0.6f) to palette.haze.faded(0f)
    planet(
        Ink.Blend(x - 1.7f * reach, 0f, x + 1.7f * reach, 0f, Fade(0f to end, 0.28f to side, 0.5f to palette.sun, 0.72f to side, 1f to end)),
        light, line = 1.5f * dp,
    )
}

/**
 * The switch. Its knob is the moon when it is off and the sun when it is on. On the way, [place] runs from
 * the left to the right and [light] from off to on, both from 0 to 1. The [halo] is that many times as wide
 * as the knob, and reaches beyond the [track].
 */
internal fun <N> Paper<N>.lamp(track: RectF, dp: Float, palette: Palette, place: N, light: N, halo: Float = 2.35f) {
    val round = track.height() / 2
    fun track(ink: Ink<N>, strength: N, line: Float = 0f) =
        box(track.left.n, track.top.n, track.right.n, track.bottom.n, ink, strength, round.n, line)
    // No star shines through it. That would look like a speck of dust.
    track(Ink.Plain(WHITE.faded(0.07f).over(palette.sky)), light.scaled(-1f, 1f))
    track(Ink.Plain(BLACK.faded(0.35f)), light)
    track(Ink.Blend(track.left, 0f, track.right, 0f, Fade(0f to palette.haze.faded(0.13f), 1f to palette.dawn.faded(0.67f))), light)
    track(Ink.Plain(WHITE), light.scaled(0.07f, 0.13f), line = dp)
    val x = place.scaled(track.width() - 2 * round, track.left + round)
    val y = track.centerY().n
    moon(x, y, round - 5 * dp)
    sun(x, y, round - 5 * dp, palette, light, halo)
}

internal const val BLACK = 0xFF000000.toInt()

/** A ball that something shines on from the upper left. A little smaller than the sun, which can cover it. */
private fun <N> Paper<N>.moon(x: N, y: N, radius: Float, strength: N? = null) {
    val aside = -0.35f * radius
    val fade = Fade(0f to 0xFFB6BCCA.toInt(), 1f to 0xFF737989.toInt())
    circle(x, y, (0.96f * radius).n, Ink.Glow(x.scaled(1f, aside), y.scaled(1f, aside), (1.6f * radius).n, fade), strength)
}

/** A ball that shines by itself. */
private fun <N> Paper<N>.sun(x: N, y: N, radius: Float, palette: Palette, light: N, halo: Float) = with(palette) {
    val fade = Fade(0f to lit.faded(0.53f), 1f / halo to lit.faded(0.53f), 1.56f / halo to dawn.faded(0.23f), 1f to dawn.faded(0f))
    circle(x, y, (halo * radius).n, Ink.Glow(x, y, (halo * radius).n, fade), light)
    circle(x, y, radius.n, Ink.Glow(x, y, radius.n, Fade(0f to WHITE, 0.5f to sun, 1f to lit)), light)
}

/**
 * A window of this size, as round as can be, behind which the sun is up, or on its way there. It is bright
 * only below its [words], which are white and end this far from the top.
 */
internal fun <N> Paper<N>.window(width: Float, height: Float, words: Float, palette: Palette, light: N) = with(palette) {
    val fade = Fade(0f to sun, 0.13f to lit, 0.34f to dawn, 0.62f to haze, 1f to deep)
    val reach = (height - words) / 0.55f
    val y = light.scaled(-0.6f * height, 1.6f * height + 0.07f * reach)
    box(0f.n, 0f.n, width.n, height.n, Ink.Glow((width / 2).n, y, reach.n, fade), light, round = (min(width, height) / 2).n)
}
