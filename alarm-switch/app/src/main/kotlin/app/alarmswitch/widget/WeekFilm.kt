package app.alarmswitch.widget

import android.content.Context
import android.os.Build.VERSION_CODES.BAKLAVA
import android.util.SizeF
import android.widget.RemoteViews
import androidx.annotation.RequiresApi
import androidx.compose.remote.creation.dsl.hypot
import androidx.compose.remote.creation.dsl.minus
import androidx.compose.remote.creation.dsl.plus
import androidx.compose.remote.creation.dsl.times
import app.alarmswitch.R
import app.alarmswitch.core.DayFace
import app.alarmswitch.core.DayState
import java.time.Instant

/**
 * The week on its way from how it looked to how it looks now. In a window that goes on, the sun rises.
 * In one that goes off, it sets. If there are several, they go one after the other.
 */
@RequiresApi(BAKLAVA)
internal class WeekFilm(private val context: Context, private val from: WeekDrawing, private val to: WeekDrawing) {
    fun at(size: SizeF, since: Instant): RemoteViews {
        val before = Look(from, size)
        val after = Look(to, size)
        return film(after.still, 1.6f, since) {
            canvas.clipPath(plate)
            fill(to.palette.off)
            var turn = 0
            after.windows.forEachIndexed { i, now ->
                val old = before.windows[i]
                val place = box(now.still, R.id.window)
                if (old.day == now.day) window(now, place) else change(old, now, place, 0.06f * turn++)
            }
        }
    }

    /** One end of the film. */
    private inner class Look(drawing: WeekDrawing, size: SizeF) {
        val still = Still(context, drawing.draw(size), size)
        val windows = still.parts.mapIndexed { i, part -> Window(drawing.week[i], part) }
    }

    private class Window(val day: DayFace, val still: Still) {
        val ground = still.ground(R.id.window)
    }

    private fun Film.window(window: Window, place: Film.Box) {
        frame(window, place)
        for (id in TEXTS) inside(window.still, id) {
            colour(window.still.colour(id))
            window.still.words(id).forEach { canvas.drawPath(path(it.outline)) }
        }
    }

    private fun Film.frame(window: Window, place: Film.Box) {
        colour(window.ground)
        if (window.day.state == DayState.NONE) line(place, 1.5f * dp) else pill(place)
    }

    private fun Film.change(old: Window, now: Window, place: Film.Box, at: Float) = with(canvas) {
        // It gives way under the finger and springs back.
        val pressed = (ease(at, 0.14f, Ease.OUT) - spring(at + 0.12f, 0.6f, 0.3f)) * -0.09f + 1f
        save {
            scale(pressed, pressed, place.x, place.y)
            val across = hypot(place.width, place.height).flush()
            if (old.day.on == now.day.on) {
                frame(old, place)
                if (old.day.state != now.day.state) save {
                    clipPath(circle(place.x, place.y, (ease(at + 0.05f, 0.5f, Ease.BOTH) * across + 0.5f).flush()))
                    fill(to.palette.off)
                    frame(now, place)
                }
                for (id in TEXTS) inside(now.still, id) { text(old.still, now.still, id) }
                return@save
            }
            val (lit, dark) = if (now.day.on) now to old else old to now
            window(dark, place)
            // Large enough to fill the window once it is up, and round enough to look like a sun until then.
            val radius = (across * 0.56f).flush()
            val below = (place.height * 0.5f + radius).flush()
            val way = if (now.day.on) 1f - ease(at + 0.04f, 0.62f, Ease.BOTH) else ease(at + 0.04f, 0.56f, Ease.BOTH)
            save {
                clipPath(outline(place))
                clipPath(circle(place.x, (way * below + place.y).flush(), radius))
                window(lit, place)
            }
        }
    }

    private companion object {
        val TEXTS = listOf(R.id.day, R.id.digits)
    }
}
