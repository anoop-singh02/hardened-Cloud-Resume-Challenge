package app.alarmswitch.widget

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.util.SizeF
import android.util.TypedValue.COMPLEX_UNIT_DIP
import android.view.View
import android.widget.RemoteViews
import app.alarmswitch.R
import app.alarmswitch.core.Palette
import app.alarmswitch.core.Scene
import app.alarmswitch.core.Step
import app.alarmswitch.core.Why
import app.alarmswitch.ui.PASSED
import java.time.Instant
import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * A sun with a ray for each alarm, as long as it is loud. A tap anywhere turns it off, and a moon is
 * left. Like the switch, it gives way to "Stop" and "I'm up" while a morning is under way.
 */
internal class SunDrawing(context: Context, scene: Scene, palette: Palette) : WidgetDrawing(context, scene, palette) {
    val face = scene.face
    private val ringing = scene.ringing
    val shines = face.on || ringing != null

    override val shown get() = listOf(face, ringing)

    override fun film(before: WidgetDrawing, size: SizeF, since: Instant): ByteArray =
        SunFilm(context, before as SunDrawing, this).at(size, since)

    override fun draw(size: SizeF, film: ByteArray?): RemoteViews = sheet(R.layout.widget_sun, film) {
        val width = min(size.width, size.height)
        fun box(id: Int, w: Float, h: Float) {
            views.setViewLayoutWidth(id, w * width, COMPLEX_UNIT_DIP)
            views.setViewLayoutHeight(id, h * width, COMPLEX_UNIT_DIP)
        }
        box(R.id.flip, 1f, 1f)
        box(R.id.day, 0.42f, 0.092f)
        box(R.id.digits, if (shines) 0.47f else 0.42f, 0.24f)
        box(R.id.detail, 0.42f, 0.092f)
        // The words keep clear of the moon.
        val aside = if (shines) 0f else 2 * Sun.SHADE_X * width * context.resources.displayMetrics.density
        views.setViewPadding(R.id.words, aside.roundToInt(), 0, 0, 0)
        views.setImageViewBitmap(R.id.stairs, if (still) picture(width) else null)

        val (above, word, below) = words()
        // Between a finger and a thumb there is only room for one word.
        val roomy = width >= 120
        fun line(id: Int, text: String, colour: Int, fits: Boolean = true) {
            write(id, text, colour)
            views.setViewVisibility(id, if (fits && text.isNotEmpty()) View.VISIBLE else View.GONE)
        }
        line(R.id.day, above, if (shines) palette.inkSoft else palette.moonSoft, roomy)
        line(R.id.digits, word, if (shines) palette.ink else palette.moon)
        line(R.id.detail, below, if (shines) palette.inkSoft else palette.moonSoft, roomy)

        views.setOnClickPendingIntent(R.id.flip, turn.onTap)
        views.setContentDescription(R.id.flip, turn.spoken)
    }

    private val turn = Turn(context, scene)

    /** The three lines in the middle. */
    private fun words(): Triple<String, String, String> = when {
        ringing != null -> Triple(ringing.removeSuffix(" alarm"), "Stop", "")
        face.begun -> Triple("Next ${face.digits}", "I'm up", face.count)
        face.on -> Triple(face.day, face.digits, face.until.ifEmpty { face.half })
        face.why == Why.EMPTY -> Triple("", "Set up", "No alarms yet")
        // The moon leaves less room than the sun.
        else -> Triple("", "Off", face.backShort.ifEmpty { "All alarms" })
    }

    private fun picture(width: Float): Bitmap {
        val pixels = (width * context.resources.displayMetrics.density).roundToInt().coerceIn(1, 1400)
        val bitmap = Bitmap.createBitmap(pixels, pixels, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        val sun = Sun(pixels.toFloat(), face.steps, shines)

        paint.color = palette.off
        canvas.drawCircle(sun.middle, sun.middle, sun.middle, paint)
        paint.color = if (shines) palette.lit else palette.moon
        canvas.drawPath(sun.body, paint)

        paint.style = Paint.Style.STROKE
        paint.strokeCap = Paint.Cap.ROUND
        paint.strokeWidth = sun.thick
        for (ray in sun.rays) {
            paint.color = colour(ray)
            canvas.drawLine(ray.x1, ray.y1, ray.x2, ray.y2, paint)
        }
        return bitmap
    }

    fun colour(ray: Sun.Ray): Int = when (ray.state) {
        Step.State.RINGS -> palette.lit
        Step.State.PASSED -> palette.lit.faded(PASSED * 0.6f)
        Step.State.OFF -> palette.offTrack
    }
}

/** Where everything on a sun that is [size] pixels wide goes. */
internal class Sun(size: Float, steps: List<Step>, shines: Boolean) {
    val middle = size / 2
    val radius = size * if (shines) FULL else NEW

    /** What covers the sun when it is off, and leaves a moon. */
    val shade = size * SHADE
    val shadeX = middle + size * SHADE_X
    val shadeY = middle + size * SHADE_Y

    /** The sun, or what can be seen of it. */
    val body: Path = Path().apply {
        addCircle(middle, middle, radius, Path.Direction.CW)
        if (!shines) op(Path().apply { addCircle(shadeX, shadeY, shade, Path.Direction.CW) }, Path.Op.DIFFERENCE)
    }

    class Ray(val state: Step.State, val x1: Float, val y1: Float, val x2: Float, val y2: Float)

    // A few alarms alone would not look like a sun, so each gets several rays.
    private val each = if (steps.isEmpty()) 0 else ceil(FEWEST / steps.size).toInt().coerceAtLeast(1)
    private val count = steps.size * each

    val thick = if (count == 0) 0f else min(size * 0.032f, (2 * PI * FOOT / count * 0.55).toFloat() * size)

    /** Clockwise from the top, in the order in which they ring. */
    val rays: List<Ray> = List(count) { i ->
        val step = steps[i / each]
        val angle = 2 * PI * i / count - PI / 2
        val end = if (step.state == Step.State.OFF) FOOT else FOOT + 0.012f + LONGEST * step.loudness / 100
        fun x(at: Float) = middle + size * at * cos(angle).toFloat()
        fun y(at: Float) = middle + size * at * sin(angle).toFloat()
        // Android draws nothing at all for a line without any length.
        Ray(step.state, x(FOOT), y(FOOT), x(end + 0.0005f), y(end + 0.0005f))
    }

    companion object {
        const val SHADE_X = 0.052f
        private const val SHADE_Y = -0.030f
        private const val SHADE = 0.282f
        private const val FULL = 0.298f
        private const val NEW = 0.290f
        private const val FOOT = 0.352f
        private const val LONGEST = 0.095f
        private const val FEWEST = 12f
    }
}
