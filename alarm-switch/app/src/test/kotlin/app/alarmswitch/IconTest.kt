package app.alarmswitch

import android.graphics.Bitmap
import android.graphics.RectF
import android.graphics.drawable.AdaptiveIconDrawable
import androidx.core.graphics.applyCanvas
import androidx.core.graphics.createBitmap
import app.alarmswitch.core.Colour
import app.alarmswitch.core.Palette
import app.alarmswitch.core.faded
import java.io.File
import kotlin.math.roundToInt
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

/** The app's icon is a window onto the same sky as its widgets, so the same code has drawn it. */
@RunWith(RobolectricTestRunner::class)
class IconTest {
    private val palette = Palette.of(Colour.SUNRISE, emptyList())

    /** An icon is 108 wide, of which a launcher shows a circle or something like it in the middle, 72 wide. */
    private val sky = Sky(108f, 108f, dp = 0.85f, x = 66f, rim = 72f, planet = 120f, reach = 50f)
    private val track = RectF(25f, 37f, 83f, 69f)

    /** If this fails, copy the new ones to res/drawable. */
    @Test
    fun `the icon looks like the widgets`() {
        val layers = mapOf(
            "ic_launcher_background" to Drawable(108).apply { sky(sky, palette, 1f) },
            "ic_launcher_foreground" to Drawable(108).apply { lamp(track, 0.8f, palette, 1f, 1f, halo = 2.2f) },
        )
        for ((name, layer) in layers) File("$PICTURES/$name.xml").apply { parentFile!!.mkdirs() }.writeText(layer.toString())
        for ((name, layer) in layers) assertEquals(layer.toString(), File("src/main/res/drawable/$name.xml").readText(), name)
    }

    @Test
    fun `what a launcher shows`() {
        val app = RuntimeEnvironment.getApplication()
        val icon = app.getDrawable(app.applicationInfo.icon) as AdaptiveIconDrawable
        assertNotNull(icon.monochrome, "for themed icons")
        icon.setBounds(0, 0, SIZE, SIZE)
        val drawn = createBitmap(SIZE, SIZE).applyCanvas { icon.draw(this) }
        File("$PICTURES/icon.png").outputStream().use { drawn.compress(Bitmap.CompressFormat.PNG, 100, it) }
        val plan = createBitmap(SIZE, SIZE).applyCanvas {
            clipPath(icon.iconMask)
            scale(SIZE / 72f, SIZE / 72f)
            translate(-18f, -18f)
            Picture(this).run { sky(sky, palette, 1f); lamp(track, 0.8f, palette, 1f, 1f, halo = 2.2f) }
        }
        assertTrue(difference(plan, drawn) < 5)
    }

    /** Writes down what is drawn on it, as a drawable that is sharp at any size. */
    private class Drawable(private val size: Int) : Paper<Float>() {
        private val paths = StringBuilder()

        override val Float.n get() = this
        override fun Float.scaled(by: Float, plus: Float) = this * by + plus

        override fun box(left: Float, top: Float, right: Float, bottom: Float, ink: Ink<Float>, strength: Float?, round: Float?, line: Float) {
            val half = line / 2
            val r = (round ?: 0f) - half
            val (x1, y1, x2, y2) = listOf(left + half, top + half, right - half, bottom - half)
            fun corner(x: Float, y: Float) = if (r > 0) "A${s(r)},${s(r)} 0 0 1 ${s(x)},${s(y)}" else ""
            path(
                "M${s(x1 + r)},${s(y1)}H${s(x2 - r)}${corner(x2, y1 + r)}V${s(y2 - r)}${corner(x2 - r, y2)}H${s(x1 + r)}${corner(x1, y2 - r)}V${s(y1 + r)}${corner(x1 + r, y1)}Z",
                ink, strength, line,
            )
        }

        override fun circle(x: Float, y: Float, radius: Float, ink: Ink<Float>, strength: Float?, line: Float) {
            val half = "A${s(radius)},${s(radius)} 0 0 1 "
            path("M${s(x - radius)},${s(y)}$half${s(x + radius)},${s(y)}$half${s(x - radius)},${s(y)}Z", ink, strength, line)
        }

        override fun stroke(x1: Float, y1: Float, x2: Float, y2: Float, thick: Float, ink: Ink<Float>, strength: Float?) =
            path("M${s(x1)},${s(y1)}L${s(x2)},${s(y2)}", ink, strength, thick)

        private fun path(data: String, ink: Ink<Float>, strength: Float?, line: Float) {
            if (strength != null && strength <= 0f) return
            val what = if (line > 0) "strokeColor" else "fillColor"
            fun colour(argb: Int) = "#%08X".format(argb.faded(strength ?: 1f))
            fun gradient(kind: String, vararg places: Pair<String, Float>, fade: Fade) = buildString {
                appendLine("        <aapt:attr name=\"android:$what\">")
                appendLine("            <gradient")
                appendLine("                android:type=\"$kind\"")
                places.forEachIndexed { i, (name, at) -> appendLine("                android:$name=\"${s(at)}\"" + if (i == places.lastIndex) ">" else "") }
                fade.places.zip(fade.colours.toList()) { at, argb -> appendLine("                <item android:offset=\"${s(at)}\" android:color=\"${colour(argb)}\" />") }
                appendLine("            </gradient>")
                appendLine("        </aapt:attr>")
            }
            val plain = (ink as? Ink.Plain)?.let { "android:$what=\"${colour(it.colour)}\"" }
            val width = if (line > 0) "android:strokeWidth=\"${s(line)}\"" else null
            paths.append(listOfNotNull("    <path", plain, width, "android:pathData=\"$data\"").joinToString("\n        "))
            when (ink) {
                is Ink.Plain -> paths.appendLine(" />")
                is Ink.Glow -> paths.appendLine(">").append(gradient("radial", "centerX" to ink.x, "centerY" to ink.y, "gradientRadius" to ink.radius, fade = ink.fade)).appendLine("    </path>")
                is Ink.Blend -> paths.appendLine(">").append(gradient("linear", "startX" to ink.x1, "startY" to ink.y1, "endX" to ink.x2, "endY" to ink.y2, fade = ink.fade)).appendLine("    </path>")
            }
        }

        /** As short as it can be with three digits after the point. */
        private fun s(number: Float) = ((number * 1000).roundToInt() / 1000.0).toBigDecimal().stripTrailingZeros().toPlainString()

        override fun toString() = """<!-- Drawn by IconTest, with the code that draws the widgets. -->
<vector xmlns:android="http://schemas.android.com/apk/res/android"
    xmlns:aapt="http://schemas.android.com/aapt"
    android:width="${size}dp"
    android:height="${size}dp"
    android:viewportWidth="$size"
    android:viewportHeight="$size">
$paths</vector>
"""
    }

    private companion object {
        const val SIZE = 432
    }
}
