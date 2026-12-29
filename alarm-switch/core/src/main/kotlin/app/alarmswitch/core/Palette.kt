package app.alarmswitch.core

import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cbrt
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.pow
import kotlin.math.sin
import kotlinx.serialization.Serializable

/** The colours on offer. The hue is all that differs; every shade is worked out from it. */
@Serializable
enum class Colour(val hue: Double?) {
    MINT(174.0),
    SKY(232.0),
    LILAC(300.0),
    ROSE(8.0),
    AMBER(82.0),
    /** The main colour of the wallpaper. */
    WALLPAPER(null),
}

/**
 * Every colour in the app and on the widget, as ARGB. "Lit" is on, "off" is off.
 *
 * Shades are fixed steps of lightness in OKLCH, a colour space where equal lightness looks
 * equally light in any hue. So text stays readable whichever colour is chosen.
 */
data class Palette(
    /** The switch is on: the lit surface, its staircase, and the text on it. */
    val lit: Int,
    val litStep: Int,
    val ink: Int,
    val inkSoft: Int,
    /** The switch is off. */
    val off: Int,
    val offStep: Int,
    val offTrack: Int,
    val offDim: Int,
    /** The app's background, cards on it, and controls on those. */
    val night: Int,
    val card: Int,
    val control: Int,
    /** Text on any of the dark surfaces. */
    val moon: Int,
    val moonSoft: Int,
    /** The large buttons of the alarm screen: easy to find in the dark, but not a lamp. */
    val dusk: Int,
) {
    companion object {
        /** Dark surfaces are a cool night blue under every colour. Only what is lit changes. */
        private const val NIGHT = 215.0

        /** [strength] runs from 0 for greys to 1 for full colour. */
        fun of(hue: Double, strength: Double = 1.0): Palette {
            fun shade(lightness: Double, chroma: Double) = Oklch(lightness, chroma * strength, hue).toArgb()
            fun night(lightness: Double, chroma: Double) = Oklch(lightness, chroma * strength, NIGHT).toArgb()
            return Palette(
                lit = shade(0.898, 0.083),
                litStep = shade(0.845, 0.094),
                ink = shade(0.222, 0.034),
                inkSoft = shade(0.372, 0.050),
                off = night(0.250, 0.028),
                offStep = night(0.300, 0.036),
                offTrack = night(0.360, 0.044),
                offDim = shade(0.555, 0.034),
                night = night(0.140, 0.014),
                card = night(0.222, 0.022),
                control = night(0.310, 0.032),
                moon = shade(0.915, 0.022),
                moonSoft = shade(0.725, 0.030),
                dusk = shade(0.490, 0.075),
            )
        }

        /** [wallpaper] holds the wallpaper's main colours, the one that fills most of it first. */
        fun of(colour: Colour, wallpaper: List<Int>): Palette =
            colour.hue?.let { of(it) } ?: matching(wallpaper) ?: of(Colour.MINT.hue!!)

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

/** WCAG contrast ratio between two opaque colours, from 1 to 21. */
fun contrast(a: Int, b: Int): Double {
    fun luminance(argb: Int): Double {
        val (r, g, b) = argb.toLinear()
        return 0.2126 * r + 0.7152 * g + 0.0722 * b
    }
    val (dark, light) = listOf(luminance(a), luminance(b)).sorted()
    return (light + 0.05) / (dark + 0.05)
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
