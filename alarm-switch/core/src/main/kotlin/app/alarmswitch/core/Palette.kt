package app.alarmswitch.core

import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cbrt
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlinx.serialization.Serializable

/** The looks on offer. Each is another light behind the same horizon. */
@Serializable
enum class Colour(internal val light: Palette?) {
    SUNRISE(Palette.of("FFF3DC FFB65C FF6A45 A92C78 3B1B66 101019 08080D")),
    AURORA(Palette.of("EFFFF6 6BF5BE 16B8A2 0C5F86 0B2850 0B1417 05090B")),
    BLUE_HOUR(Palette.of("F2F8FF 86CBFF 3F7DFF 4630D6 22126B 0D1020 06070F")),
    EMBER(Palette.of("FFEDE4 FF9070 F2383C 7E123F 2E0A35 170C0F 0A0607")),
    ORCHID(Palette.of("FFF1FB FF9FDF C455FF 5530D0 1E1460 130E1D 08060D")),
    MOONLIGHT(Palette.of("FFFFFF DDE1E8 8E94A1 444955 1F232C 121417 08090B")),
    /** Made from the main colour of the wallpaper. */
    WALLPAPER(null),
}

/** Every colour in the app and on the widgets, as ARGB. The sun is up when the alarms are on. When they are off, it is night. */
data class Palette(
    /** The light behind the horizon, from the sun outwards. */
    val sun: Int,
    /** Closest to the sun. In the app also what stands out from everything else. */
    val lit: Int,
    val dawn: Int,
    val haze: Int,
    val deep: Int,
    /** The sky without that light, high up, and the ground below it, which is also the app's background. */
    val sky: Int,
    val night: Int,
) {
    /** Cards on the background, and controls on those. */
    val card: Int = WHITE.faded(0.07f).over(night)
    val control: Int = WHITE.faded(0.13f).over(night)

    /** Text on any of the dark surfaces. */
    val moon: Int = WHITE.faded(0.93f).over(night)
    val moonSoft: Int = WHITE.faded(0.62f).over(night)

    /** Text on what is [lit]. */
    val ink: Int = Oklch.fromArgb(deep).run { Oklch(0.21, minOf(chroma, 0.045), hue).toArgb() }

    /** The large buttons of the alarm screen: easy to find in the dark, but not a lamp. */
    val dusk: Int = Oklch.fromArgb(dawn).run { Oklch(0.495, minOf(chroma, 0.085), hue).toArgb() }

    /** The colour of one in a row of alarms: from where the light is faint, at 0, to right next to the sun, at 1. */
    fun along(way: Float): Int = if (way < 0.5f) dawn.faded(2 * way).over(haze) else lit.faded(2 * way - 1).over(dawn)

    companion object {
        const val WHITE = 0xFFFFFFFF.toInt()

        /** The seven colours of a light, from the sun to the ground. */
        internal fun of(light: String): Palette =
            light.split(' ').map { 0xFF000000.toInt() or it.toInt(16) }.let { Palette(it[0], it[1], it[2], it[3], it[4], it[5], it[6]) }

        /**
         * A light of any colour. [strength] runs from 0 for greys to 1 for full colour. As in a real sky, it turns
         * towards the colour of the night with every step away from the sun.
         */
        fun of(hue: Double, strength: Double = 1.0): Palette {
            val turn = (NIGHT - hue + 540).mod(360.0) - 180
            fun shade(lightness: Double, chroma: Double, away: Double) = Oklch(lightness, chroma * strength, hue + turn * away).toArgb()
            return Palette(
                sun = shade(0.975, 0.025, 0.0),
                lit = shade(0.835, 0.135, 0.0),
                dawn = shade(0.680, 0.190, 0.15),
                haze = shade(0.465, 0.180, 0.50),
                deep = shade(0.280, 0.115, 0.85),
                sky = shade(0.180, 0.022, 0.85),
                night = shade(0.135, 0.012, 0.85),
            )
        }

        private const val NIGHT = 285.0

        /** [wallpaper] holds the wallpaper's main colours, the one that fills most of it first. */
        fun of(colour: Colour, wallpaper: List<Int>): Palette = colour.light ?: matching(wallpaper) ?: Colour.SUNRISE.light!!

        /**
         * Skips past black, white and grey to the first real colour, since a dark photo with one
         * bright glow is remembered for the glow. A wallpaper with no colour at all gives greys.
         */
        fun matching(wallpaper: List<Int>): Palette? {
            val colours = wallpaper.map(Oklch::fromArgb)
            val main = colours.firstOrNull { it.chroma >= 0.04 } ?: colours.maxByOrNull { it.chroma } ?: return null
            return of(main.hue, strength = (main.chroma / 0.05).coerceIn(0.0, 1.0))
        }
    }
}

/** This colour with [share] of its strength. */
fun Int.faded(share: Float): Int = (this and 0xFFFFFF) or ((this ushr 24) * share).roundToInt().coerceIn(0, 255).shl(24)

/** What the eye gets to see of a colour that is see-through and lies on an opaque [ground]. */
fun Int.over(ground: Int): Int {
    val share = (this ushr 24) / 255f
    fun mixed(shift: Int) = ((this shr shift and 0xFF) * share + (ground shr shift and 0xFF) * (1 - share)).roundToInt() shl shift
    return (0xFF shl 24) or mixed(16) or mixed(8) or mixed(0)
}

/** WCAG contrast ratio between two opaque colours, from 1 to 21. */
fun contrast(a: Int, b: Int): Double {
    val (dark, light) = listOf(luminance(a), luminance(b)).sorted()
    return (light + 0.05) / (dark + 0.05)
}

/** How much light a colour gives off, from 0 to 1. */
fun luminance(argb: Int): Double {
    val (r, g, b) = argb.toLinear()
    return 0.2126 * r + 0.7152 * g + 0.0722 * b
}

/** Björn Ottosson's OKLCH: lightness 0..1, chroma from 0, hue in degrees. */
internal data class Oklch(val lightness: Double, val chroma: Double, val hue: Double) {

    /** Colours a screen cannot show keep their lightness and hue and lose just enough chroma. */
    fun toArgb(): Int {
        var c = chroma
        while (c > 0.0005) {
            val rgb = linear(c)
            if (rgb.all { it in -0.0005..1.0005 }) return pack(rgb)
            c *= 0.97
        }
        return pack(linear(0.0))
    }

    private fun linear(c: Double): DoubleArray {
        val a = c * cos(hue * PI / 180)
        val b = c * sin(hue * PI / 180)
        val l = (lightness + 0.3963377774 * a + 0.2158037573 * b).pow(3)
        val m = (lightness - 0.1055613458 * a - 0.0638541728 * b).pow(3)
        val s = (lightness - 0.0894841775 * a - 1.2914855480 * b).pow(3)
        return doubleArrayOf(
            4.0767416621 * l - 3.3077115913 * m + 0.2309699292 * s,
            -1.2684380046 * l + 2.6097574011 * m - 0.3413193965 * s,
            -0.0041960863 * l - 0.7034186147 * m + 1.7076147010 * s,
        )
    }

    companion object {
        fun fromArgb(argb: Int): Oklch {
            val (r, g, b) = argb.toLinear()
            val l = cbrt(0.4122214708 * r + 0.5363325363 * g + 0.0514459929 * b)
            val m = cbrt(0.2119034982 * r + 0.6806995451 * g + 0.1073969566 * b)
            val s = cbrt(0.0883024619 * r + 0.2817188376 * g + 0.6299787005 * b)
            val aa = 1.9779984951 * l - 2.4285922050 * m + 0.4505937099 * s
            val bb = 0.0259040371 * l + 0.7827717662 * m - 0.8086757660 * s
            return Oklch(
                lightness = 0.2104542553 * l + 0.7936177850 * m - 0.0040720468 * s,
                chroma = hypot(aa, bb),
                hue = (atan2(bb, aa) * 180 / PI + 360) % 360,
            )
        }

        private fun pack(rgb: DoubleArray): Int {
            val (r, g, b) = rgb.map { v ->
                val c = v.coerceIn(0.0, 1.0)
                val s = if (c <= 0.0031308) 12.92 * c else 1.055 * c.pow(1 / 2.4) - 0.055
                Math.round(s * 255).toInt()
            }
            return (0xFF shl 24) or (r shl 16) or (g shl 8) or b
        }
    }
}

private fun Int.toLinear(): List<Double> = listOf(16, 8, 0).map { shift ->
    val s = (this shr shift and 0xFF) / 255.0
    if (s <= 0.04045) s / 12.92 else ((s + 0.055) / 1.055).pow(2.4)
}
