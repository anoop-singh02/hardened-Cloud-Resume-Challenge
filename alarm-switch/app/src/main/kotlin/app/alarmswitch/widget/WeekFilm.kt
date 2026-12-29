package app.alarmswitch.widget

import android.content.Context
import android.graphics.Path
import android.graphics.RectF
import android.util.SizeF
import android.view.View
import androidx.compose.remote.creation.dsl.minus
import androidx.compose.remote.creation.dsl.plus
import androidx.compose.remote.creation.dsl.times
import app.alarmswitch.R
import app.alarmswitch.core.DayFace
import app.alarmswitch.core.DayState
import java.time.Instant
import kotlin.math.hypot
import kotlin.math.min

/**
 * The week on its way from how it looked to how it looks now. In a window that goes on, the sun rises.
 * In one that goes off, it sets. If there are several, they go one after the other.
 */
internal class WeekFilm(private val context: Context, private val from: WeekDrawing, private val to: WeekDrawing) {
    private val dp = context.resources.displayMetrics.density

    fun at(size: SizeF, since: Instant): ByteArray {
        val before = Look(from, size)
        val after = Look(to, size)
        return film(after.still.width, after.still.height, dp, 1.6f, since) {
            colour(to.palette.off)
            canvas.drawRect(0f, 0f, after.still.width.toFloat(), after.still.height.toFloat())
            var turn = 0
            after.windows.forEachIndexed { i, now ->
                val old = before.windows[i]
                if (old.day == now.day) window(now) else change(old, now, 0.06f * turn++)
            }
        }
    }

    /** One end of the film. */
    private inner class Look(drawing: WeekDrawing, size: SizeF) {
        val still = Still(context, drawing.draw(size), size)
        val windows = still.inside(R.id.days).mapIndexed { i, part -> Window(drawing.week[i], part) }
    }

    private inner class Window(val day: DayFace, val still: Still) {
        val box: RectF = still.box(R.id.window)!!
        val ground = still.view<View>(R.id.window)!!.backgroundTintList!!.defaultColor
        val round = min(box.width(), box.height()) / 2
        val outline = Path().apply { addRoundRect(box, round, round, Path.Direction.CW) }
    }

    private fun Film.window(window: Window) {
        frame(window)
        words(window)
    }

    private fun Film.frame(window: Window) {
        colour(window.ground)
        if (window.day.state == DayState.NONE) {
            val line = 1.5f * dp
            val inside = RectF(window.box).apply { inset(line, line) }
            // Going round the other way makes it a hole.
            val frame = Path(window.outline).apply { addRoundRect(inside, window.round - line, window.round - line, Path.Direction.CCW) }
            canvas.drawPath(path(frame))
        } else {
            canvas.drawPath(path(window.outline))
        }
    }

    private fun Film.words(window: Window) {
        for (id in TEXTS) {
            colour(window.still.colour(id))
            window.still.words(id).forEach { canvas.drawPath(path(it.outline)) }
        }
    }

    private fun Film.change(old: Window, now: Window, at: Float) = with(canvas) {
        val x = now.box.centerX()
        val y = now.box.centerY()
        // It gives way under the finger and springs back.
        val pressed = (ease(at, 0.14f, Ease.OUT) - spring(at + 0.12f, 0.6f, 0.3f)) * -0.09f + 1f
        save {
            scale(pressed, pressed, x.rf, y.rf)
            if (old.day.on == now.day.on) {
                frame(old)
                save {
                    clipPath(circle(x.rf, y.rf, ease(at + 0.05f, 0.5f, Ease.BOTH) * hypot(now.box.width(), now.box.height()) + 0.5f))
                    colour(to.palette.off)
                    drawRect(now.box.left, now.box.top, now.box.right, now.box.bottom)
                    frame(now)
                }
                for (id in TEXTS) text(old.still, now.still, id)
                return@save
            }
            val (lit, dark) = if (now.day.on) now to old else old to now
            window(dark)
            // Large enough to fill the window once it is up, and round enough to look like a sun until then.
            val radius = hypot(now.box.width(), now.box.height()) * 0.56f
            val below = now.box.height() / 2 + radius
            val way = if (now.day.on) 1f - ease(at + 0.04f, 0.62f, Ease.BOTH) else ease(at + 0.04f, 0.56f, Ease.BOTH)
            save {
                clipPath(path(now.outline))
                clipPath(circle(x.rf, way * below + y, radius.rf))
                window(lit)
            }
        }
    }

    private companion object {
        val TEXTS = listOf(R.id.day, R.id.digits)
    }
}
