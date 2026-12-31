package app.alarmswitch.core

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class PaletteTest {
    private val looks = Colour.entries.filter { it != Colour.WALLPAPER }.associate { it.name to Palette.of(it, emptyList()) }

    /** Whatever a wallpaper may turn out to be. */
    private val fromWallpapers = (0 until 360 step 3).flatMap { hue ->
        listOf(0.0, 0.3, 1.0).map { "hue $hue, strength $it" to Palette.of(hue.toDouble(), it) }
    }

    @Test
    fun `text is readable in every look and with every wallpaper`() {
        for ((name, p) in looks + fromWallpapers) {
            fun atLeast(ratio: Double, a: Int, b: Int, what: String) =
                assertTrue(contrast(a, b) >= ratio, "$what in $name: ${contrast(a, b)}")
            for (ground in listOf(p.night, p.sky, p.card, p.control)) {
                atLeast(7.0, p.moon, ground, "text")
                atLeast(4.5, p.moonSoft, ground, "small text")
            }
            atLeast(4.5, p.lit, p.control, "text that stands out")
            atLeast(7.0, p.ink, p.lit, "text on something lit")
            atLeast(4.5, p.moon, p.haze, "text in the outer light")
            atLeast(10.0, p.moon, p.deep, "text where that ends")
        }
    }

    @Test
    fun `the buttons of the alarm screen are easy to find and do not dazzle`() {
        for ((name, p) in looks + fromWallpapers) {
            assertTrue(contrast(p.dusk, p.night) >= 3, "a button on the ground in $name: ${contrast(p.dusk, p.night)}")
            assertTrue(contrast(p.moon, p.dusk) >= 4.5, "text on a button in $name: ${contrast(p.moon, p.dusk)}")
            assertTrue(luminance(p.dusk) < 0.15, "a button in $name is as bright as ${luminance(p.dusk)}")
        }
    }

    @Test
    fun `the light fades with every step away from the sun, and the night is dark`() {
        for ((name, p) in looks + fromWallpapers) {
            val light = listOf(p.sun, p.lit, p.dawn, p.haze, p.deep, p.sky, p.night).map(::luminance)
            light.zipWithNext { nearer, further -> assertTrue(nearer > further, "$name: $light") }
            assertTrue(light.last() < 0.005, "$name: $light")
        }
    }

    @Test
    fun `a row of alarms gets brighter from the first to the last`() {
        for ((name, p) in looks + fromWallpapers) {
            assertEquals(listOf(p.haze, p.dawn, p.lit), listOf(0f, 0.5f, 1f).map(p::along), name)
            val light = (0..10).map { luminance(p.along(it / 10f)) }
            light.zipWithNext { one, next -> assertTrue(next > one, "$name: $light") }
        }
    }

    @Test
    fun `no two looks are alike`() {
        for ((name, p) in looks) for ((other, q) in looks) if (name != other) {
            val gap = maxOf(apart(p.dawn, q.dawn), apart(p.haze, q.haze))
            assertTrue(gap > 0.1, "$name and $other are only $gap apart")
        }
    }

    /** How different two colours look. */
    private fun apart(a: Int, b: Int): Double {
        val (p, q) = Oklch.fromArgb(a) to Oklch.fromArgb(b)
        fun Oklch.across(axis: (Double) -> Double) = chroma * axis(Math.toRadians(hue))
        return hypot(p.lightness - q.lightness, hypot(p.across(::cos) - q.across(::cos), p.across(::sin) - q.across(::sin)))
    }

    @Test
    fun `matching a wallpaper keeps its hue, and grey stays grey`() {
        fun litFrom(vararg wallpaper: Long) =
            Oklch.fromArgb(Palette.of(Colour.WALLPAPER, wallpaper.map { it.toInt() }).lit)
        val teal = Oklch.fromArgb(0xFF41887C.toInt()).hue
        assertTrue(abs(litFrom(0xFF41887C).hue - teal) < 4)
        // A black wallpaper with a teal glow is a teal wallpaper.
        assertTrue(abs(litFrom(0xFF050A0D, 0xFF888888, 0xFF41887C).hue - teal) < 4)
        assertTrue(litFrom(0xFF808080, 0xFF202020).chroma < 0.005)
        assertEquals(Palette.of(Colour.SUNRISE, emptyList()), Palette.of(Colour.WALLPAPER, emptyList()))
    }

    @Test
    fun `whoever had one of the colours from before gets the new look, and a wallpaper stays one`() {
        fun saved(colour: String) = BookJson.read("""{"settings":{"colour":"$colour","eveningCheck":false}}""")!!.settings
        for (old in listOf("MINT", "SKY", "LILAC", "ROSE", "AMBER")) assertEquals(Settings(eveningCheck = false, colour = Colour.SUNRISE), saved(old))
        assertEquals(Colour.WALLPAPER, saved("WALLPAPER").colour)
        for (colour in Colour.entries) assertEquals(colour, BookJson.read(BookJson.write(Book(settings = Settings(colour = colour))))!!.settings.colour)
    }

    @Test
    fun `colours that are see-through`() {
        assertEquals(0x80FFFFFF.toInt(), Palette.WHITE.faded(0.5f))
        assertEquals(0x40123456, 0x80123456.toInt().faded(0.5f))
        assertEquals(0xFF808080.toInt(), 0x80FFFFFF.toInt().over(0xFF000000.toInt()))
        assertEquals(0xFF123456.toInt(), 0x00FFFFFF.over(0xFF123456.toInt()))
    }

    @Test
    fun `contrast agrees with the WCAG reference values`() {
        assertEquals(21.0, contrast(0xFF000000.toInt(), 0xFFFFFFFF.toInt()), 0.001)
        assertEquals(4.54, contrast(0xFF767676.toInt(), 0xFFFFFFFF.toInt()), 0.01)
    }
}
