package app.alarmswitch.widget

import android.content.Context
import android.os.Build.VERSION_CODES.BAKLAVA
import android.util.SizeF
import android.widget.RemoteViews
import androidx.annotation.RequiresApi
import androidx.compose.remote.creation.dsl.RcFloat
import androidx.compose.remote.creation.dsl.div
import androidx.compose.remote.creation.dsl.minus
import androidx.compose.remote.creation.dsl.plus
import androidx.compose.remote.creation.dsl.times
import app.alarmswitch.Ink
import app.alarmswitch.R
import app.alarmswitch.core.DayFace
import app.alarmswitch.core.DayState
import app.alarmswitch.core.Palette.Companion.WHITE
import app.alarmswitch.core.faded
import app.alarmswitch.window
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
            stretched { box(0f.n, 0f.n, after.still.width.n, after.still.height.n, to.night(size)) }
            var turn = 0
            after.windows.forEachIndexed { i, now ->
                val old = before.windows[i]
                val place = box(now.still, R.id.window)
                if (old.day == now.day) window(now, now, place, 1f.n) else change(old, now, place, 0.06f * turn++)
            }
            edge()
        }
    }

    /** One end of the film. */
    private inner class Look(drawing: WeekDrawing, size: SizeF) {
        val still = Still(context, drawing.draw(size), size)
        val windows = still.parts.mapIndexed { i, part -> Window(drawing.week[i], part, WeekDrawing.Room(size).words * still.dp) }
    }

    private class Window(val day: DayFace, val still: Still, val words: Float) {
        val light = if (day.state == DayState.RINGS) 1f else 0f
    }

    private fun Film.change(old: Window, now: Window, place: Film.Box, at: Float) = with(canvas) {
        // It gives way under the finger and springs back.
        val pressed = (ease(at, 0.14f, Ease.OUT) - spring(at + 0.12f, 0.6f, 0.3f)) * -0.09f + 1f
        save {
            scale(pressed, pressed, place.x, place.y)
            window(old, now, place, ease(at + 0.04f, if (now.light > 0) 0.95f else 0.7f, Ease.BOTH).flush())
        }
    }

    /** One that is turning from [old] to [now]. */
    private fun Film.window(old: Window, now: Window, place: Film.Box, turn: RcFloat) = with(canvas) {
        if (old.light == 0f || now.light == 0f) {
            frame(old, place, if (old.day.state == now.day.state) null else turn.scaled(-1f, 1f))
            if (old.day.state != now.day.state) frame(now, place, turn)
        }
        if (old.light + now.light > 0) save {
            val (w, h) = now.still.box(R.id.window)!!.run { width() to height() }
            translate(place.left, place.top)
            scale(place.width / w, place.height / h)
            window(w, h, now.words, to.palette, turn.scaled(now.light - old.light, old.light))
        }
        for (id in TEXTS) inside(now.still, id) { text(old.still, now.still, id, turn) }
    }

    /** See window_off.xml and window_empty.xml. */
    private fun Film.frame(window: Window, place: Film.Box, strength: RcFloat?) = with(place) {
        if (window.light > 0) return@with
        if (to.frame(window.day.state) == R.drawable.window_off) box(left, top, right, bottom, Ink.Plain(WHITE.faded(0.043f)), strength, round)
        box(left, top, right, bottom, Ink.Plain(WHITE.faded(0.11f)), strength, round, line = dp)
    }

    private companion object {
        val TEXTS = listOf(R.id.day, R.id.digits)
    }
}
