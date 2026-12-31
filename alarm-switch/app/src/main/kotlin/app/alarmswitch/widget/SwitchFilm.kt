package app.alarmswitch.widget

import android.content.Context
import android.os.Build.VERSION_CODES.BAKLAVA
import android.util.SizeF
import android.widget.RemoteViews
import androidx.annotation.RequiresApi
import androidx.compose.remote.creation.dsl.RcFloat
import app.alarmswitch.Ink
import app.alarmswitch.R
import app.alarmswitch.lamp
import app.alarmswitch.sky
import java.time.Instant
import kotlin.math.hypot

/**
 * The switch widget on its way from how it looked to how it looks now. When it goes on, its knob slides over
 * and the sun comes up. When it goes off, the sun sets. For anything else, only what has changed moves.
 */
@RequiresApi(BAKLAVA)
internal class SwitchFilm(private val context: Context, private val from: SwitchDrawing, private val to: SwitchDrawing) {
    fun at(size: SizeF, since: Instant): RemoteViews {
        val before = Look(from, size)
        val after = Look(to, size)
        return film(after.still, if (from.bright != to.bright) 1.5f else 1.2f, since) {
            canvas.clipPath(plate)
            val turn = ease(0.04f, if (to.bright) 1.25f else 0.8f, Ease.BOTH).flush()
            val light = turn.scaled(after.light - before.light, before.light)
            stretched { sky(to.sky(size), to.palette, light) }
            switch(before, after, light)
            for (id in TEXTS) {
                val shows = listOf(after.still, before.still).find { it.box(id) != null } ?: continue
                inside(shows, id) { text(before.still, after.still, id, turn) }
            }
            offer(before, after)
            edge()
        }
    }

    /** One end of the film. */
    private inner class Look(drawing: SwitchDrawing, size: SizeF) {
        val still = Still(context, drawing.draw(size), size)
        val light = if (drawing.bright) 1f else 0f

        /** The switch itself, without the room around it. */
        val track = still.box(R.id.toggle)?.let { box ->
            val lamp = drawing.lamp(size)!!
            lamp.track.scaled(still.dp).apply {
                offset(box.centerX() - lamp.width * still.dp / 2, box.centerY() - lamp.height * still.dp / 2)
            }
        }
    }

    private fun Film.switch(before: Look, after: Look, light: RcFloat) {
        val look = if (after.track != null) after else before
        val track = look.track ?: return
        fun draw(place: RcFloat, light: RcFloat) = inside(look.still, R.id.toggle) { lamp(track, dp, to.palette, place, light) }
        if (before.track != null && after.track != null) {
            draw(spring(0f, 0.6f, 0.10f).scaled(after.light - before.light, before.light), light)
        } else {
            // It was not there before, or is about to go.
            val opens = ease(0.1f, 0.6f, Ease.BOTH).let { if (look === after) it else it.scaled(-1f, 1f) }
            val reach = hypot(track.width(), track.height())
            around(look.still, R.id.toggle, track.centerX().n, track.centerY().n, opens.scaled(reach, 0.5f)) { draw(look.light.n, look.light.n) }
        }
    }

    /** "Keep off", which is there only for as long as it makes sense. */
    private fun Film.offer(before: Look, after: Look) {
        val look = listOf(after, before).find { it.still.box(R.id.keep_off) != null } ?: return
        val strength = when {
            before.still.box(R.id.keep_off) == null -> ease(0.35f, 0.5f, Ease.BOTH)
            look === before -> ease(0f, 0.3f, Ease.BOTH).scaled(-1f, 1f)
            else -> 1f.n
        }
        val box = box(look.still, R.id.keep_off)
        box(box.left, box.top, box.right, box.bottom, Ink.Plain(look.still.ground(R.id.keep_off)), strength, box.round)
        inside(look.still, R.id.keep_off) { words(look.still, R.id.keep_off, strength) }
    }

    private companion object {
        val TEXTS = listOf(R.id.time, R.id.date, R.id.day, R.id.headline, R.id.digits, R.id.detail)
    }
}
