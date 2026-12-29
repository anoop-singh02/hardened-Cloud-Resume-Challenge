package app.alarmswitch.core

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class PaletteTest {
    private fun hex(argb: Int) = "#%06X".format(argb and 0xFFFFFF)

    @Test
    fun `mint is the colour that was tried out on the home screen`() {
        fun near(expected: Int, actual: Int) {
            for (shift in listOf(16, 8, 0)) {
                val gap = abs((expected shr shift and 0xFF) - (actual shr shift and 0xFF))
                assertTrue(gap <= 6, "expected about ${hex(expected)}, got ${hex(actual)}")
            }
        }
        val mint = Palette.of(Colour.MINT, wallpaper = emptyList())
        near(0xA5F0DC, mint.lit)
        near(0x85E0C9, mint.litStep)
        near(0x06211E, mint.ink)
        near(0x10252A, mint.off)
    }

    @Test
    fun `text is readable and on never looks like off, in every hue and strength`() {
        for (hue in 0 until 360) for (strength in listOf(0.0, 0.3, 1.0)) {
            val p = Palette.of(hue.toDouble(), strength)
            fun atLeast(ratio: Double, a: Int, b: Int, what: String) =
                assertTrue(contrast(a, b) >= ratio, "$what at hue $hue, strength $strength: ${contrast(a, b)}")
            atLeast(7.0, p.ink, p.lit, "text on lit")
            atLeast(7.0, p.ink, p.litStep, "text on the staircase")
            atLeast(4.5, p.inkSoft, p.litStep, "small text on the staircase")
            atLeast(7.0, p.moon, p.off, "text on off")
            atLeast(4.5, p.moonSoft, p.off, "small text on off")
            atLeast(4.5, p.moonSoft, p.card, "small text on a card")
            atLeast(4.5, p.moon, p.control, "text on a control")
            atLeast(7.0, p.lit, p.off, "on against off")
            atLeast(3.0, p.moonSoft, p.offTrack, "the knob on its track when off")
            atLeast(4.5, p.moon, p.dusk, "text on the large buttons of the alarm screen")
            atLeast(3.0, p.dusk, p.night, "a large button on the alarm screen")
            atLeast(4.0, p.lit, p.dusk, "a large button there gives off far less light than something lit")
        }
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
        assertEquals(Palette.of(Colour.MINT, emptyList()), Palette.of(Colour.WALLPAPER, emptyList()))
    }

    @Test
    fun `contrast agrees with the WCAG reference values`() {
        assertEquals(21.0, contrast(0xFF000000.toInt(), 0xFFFFFFFF.toInt()), 0.001)
        assertEquals(4.54, contrast(0xFF767676.toInt(), 0xFFFFFFFF.toInt()), 0.01)
    }
}
