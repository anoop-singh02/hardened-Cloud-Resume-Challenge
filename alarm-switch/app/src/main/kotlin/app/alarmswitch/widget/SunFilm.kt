package app.alarmswitch.widget

import android.content.Context
import android.util.SizeF
import androidx.compose.remote.creation.dsl.RcFloat
import androidx.compose.remote.creation.dsl.RcPaintStyle
import androidx.compose.remote.creation.dsl.RcStrokeCap
import androidx.compose.remote.creation.dsl.minus
import androidx.compose.remote.creation.dsl.plus
import androidx.compose.remote.creation.dsl.times
import app.alarmswitch.R
import app.alarmswitch.core.Step
import java.time.Instant
import kotlin.math.hypot
import kotlin.math.min

/**
 * The sun on its way from how it looked to how it looks now. Going off is an eclipse: the rays draw in
 * and something dark slides over the sun, until only a moon is left. Going on is the same backwards,
 * and then the rays shoot out one after the other, in the order in which the alarms ring.
 */
internal class SunFilm(private val context: Context, private val from: SunDrawing, private val to: SunDrawing) {
    fun at(size: SizeF, since: Instant): ByteArray {
        val width = min(size.width, size.height)
        val before = Look(from, SizeF(width, width))
        val after = Look(to, SizeF(width, width))
        val dp = context.resources.displayMetrics.density
        return film(after.still.width, after.still.height, dp, if (from.shines != to.shines) 1.6f else 1.2f, since) {
            // Android has no smooth way to leave the corners empty, except by not touching them.
            canvas.save {
                clipPath(circle(after.sun.middle.rf, after.sun.middle.rf, after.sun.middle.rf))
                if (from.shines != to.shines) eclipse(before, after) else change(before, after)
            }
        }
    }

    /** One end of the film. */
    private inner class Look(val drawing: SunDrawing, size: SizeF) {
        val still = Still(context, drawing.draw(size), size)
        val sun = Sun(still.width.toFloat(), drawing.face.steps, drawing.shines)
        val size = still.width.toFloat()
    }

    // Between sun and moon

    private fun Film.eclipse(before: Look, after: Look) = with(canvas) {
        val rises = after.drawing.shines
        val (day, night) = if (rises) after to before else before to after
        val palette = after.drawing.palette
        val middle = day.sun.middle
        colour(palette.off)
        drawRect(0f, 0f, day.size, day.size)

        val swell = if (rises) spring(0.12f, 0.8f, 0.22f) else 1f - ease(0.05f, 0.5f, Ease.BOTH)
        val radius = (swell * (day.sun.radius - night.sun.radius) + night.sun.radius).flush()
        val body = circle(middle.rf, middle.rf, radius)
        colour(palette.lit)
        drawPath(body)
        colour(palette.moon, if (rises) 1f - ease(0.02f, 0.4f, Ease.BOTH) else ease(0.1f, 0.45f, Ease.BOTH))
        drawPath(body)
        words(day, if (rises) ease(0.06f, 0.3f, Ease.BOTH) else 1f - ease(0.22f, 0.25f, Ease.BOTH))

        // The shade comes from the upper right, and goes back there.
        val rest = night.sun
        val far = (day.sun.radius + rest.shade) * 1.04f / hypot(rest.shadeX - middle, rest.shadeY - middle)
        val away = if (rises) ease(0f, 0.62f, Ease.BOTH) else 1f - ease(0f, 0.6f, Ease.BOTH)
        val way = (away * (far - 1f) + 1f).flush()
        save {
            clipPath(circle(way * (rest.shadeX - middle) + middle, way * (rest.shadeY - middle) + middle, rest.shade.rf))
            colour(palette.off)
            drawRect(0f, 0f, day.size, day.size)
            words(night)
        }

        val count = day.sun.rays.size
        rays(day.sun.thick) {
            night.sun.rays.forEach { ray(night, it) }
            day.sun.rays.forEachIndexed { i, ray ->
                if (ray.state == Step.State.OFF) return@forEachIndexed
                if (rises) {
                    val at = 0.18f + 0.5f * i / count
                    colour(day.drawing.colour(ray), part(at, 0.07f))
                    ray(ray, spring(at, 0.55f, 0.28f))
                } else {
                    val at = 0.32f * (count - 1 - i) / count
                    colour(day.drawing.colour(ray), 1f - part(at + 0.14f, 0.08f))
                    ray(ray, 1f - ease(at, 0.22f, Ease.BOTH))
                }
            }
        }
    }

    // When it stays a sun or a moon

    private fun Film.change(before: Look, after: Look) = with(canvas) {
        val palette = after.drawing.palette
        colour(palette.off)
        drawRect(0f, 0f, after.size, after.size)
        colour(if (after.drawing.shines) palette.lit else palette.moon)
        drawPath(path(after.sun.body))
        for (id in TEXTS) text(before.still, after.still, id)

        val old = before.sun.rays
        val new = after.sun.rays
        if (old.size == new.size) rays(after.sun.thick) {
            new.forEachIndexed { i, ray ->
                val was = old[i]
                val same = was.state == ray.state
                if (!same) {
                    ray(before, was)
                    colour(after.drawing.colour(ray), ease(0.1f, 0.5f, Ease.BOTH))
                } else {
                    colour(after.drawing.colour(ray))
                }
                if (was.x2 == ray.x2 && was.y2 == ray.y2) drawLine(ray.x1, ray.y1, ray.x2, ray.y2)
                else {
                    val way = 1f - spring(0.4f * i / new.size, 0.55f, 0.2f)
                    drawLine(ray.x1.rf, ray.y1.rf, way * (was.x2 - ray.x2) + ray.x2, way * (was.y2 - ray.y2) + ray.y2)
                }
            }
        } else {
            val leave = 1f - ease(0f, 0.3f, Ease.BOTH)
            rays(before.sun.thick) { old.forEach { colour(before.drawing.colour(it), leave); ray(it, leave) } }
            rays(after.sun.thick) {
                new.forEachIndexed { i, ray ->
                    val at = 0.2f + 0.4f * i / new.size
                    colour(after.drawing.colour(ray), part(at, 0.07f))
                    ray(ray, spring(at, 0.55f, 0.2f))
                }
            }
        }
    }

    // Parts

    private fun Film.words(look: Look, strength: RcFloat? = null) {
        for (id in TEXTS) {
            colour(look.still.colour(id), strength)
            look.still.words(id).forEach { canvas.drawPath(path(it.outline)) }
        }
    }

    private fun Film.rays(thick: Float, draw: () -> Unit) {
        canvas.paint {
            style(RcPaintStyle.Stroke)
            strokeCap(RcStrokeCap.Round)
            strokeWidth(thick)
        }
        draw()
        canvas.paint { style(RcPaintStyle.Fill) }
    }

    private fun Film.ray(look: Look, ray: Sun.Ray) {
        colour(look.drawing.colour(ray))
        canvas.drawLine(ray.x1, ray.y1, ray.x2, ray.y2)
    }

    /** A ray that has come out by [share]. */
    private fun Film.ray(ray: Sun.Ray, share: RcFloat) = with(canvas) {
        drawLine(ray.x1.rf, ray.y1.rf, share * (ray.x2 - ray.x1) + ray.x1, share * (ray.y2 - ray.y1) + ray.y1)
    }

    private companion object {
        val TEXTS = listOf(R.id.day, R.id.digits, R.id.detail)
    }
}
