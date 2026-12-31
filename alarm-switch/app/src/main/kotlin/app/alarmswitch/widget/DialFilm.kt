package app.alarmswitch.widget

import android.content.Context
import android.os.Build.VERSION_CODES.BAKLAVA
import android.util.SizeF
import android.widget.RemoteViews
import androidx.annotation.RequiresApi
import androidx.compose.remote.creation.dsl.RcFloat
import app.alarmswitch.Dial
import app.alarmswitch.Hands
import app.alarmswitch.R
import app.alarmswitch.Time
import app.alarmswitch.core.Step
import app.alarmswitch.dim
import app.alarmswitch.face
import app.alarmswitch.lit
import java.time.Instant
import java.time.ZoneId

/**
 * The dial on its way from how it looked to how it looks now. The marks of alarms that go on shoot out one after
 * the other, in the order in which they ring, and those that go off draw in again.
 */
@RequiresApi(BAKLAVA)
internal class DialFilm(private val context: Context, private val from: DialDrawing, private val to: DialDrawing) {
    fun at(size: SizeF, since: Instant): RemoteViews {
        val before = Look(from, size)
        val after = Look(to, size)
        return film(after.still, 1.6f, since) {
            inside(after.still, R.id.flip) {
                val turn = ease(0.04f, if (to.bright) 1.2f else 0.8f, Ease.BOTH).flush()
                fun between(a: Float, b: Float) = if (a == b) a.n else turn.scaled(b - a, a)
                val light = between(before.light, after.light)
                // If only one of them shines, its light comes from the same place all the time.
                val (start, end) = if (from.bright == to.bright) before to after else (if (to.bright) after else before).let { it to it }
                face(
                    after.dial, to.palette, light,
                    between(start.dial.sun.first, end.dial.sun.first), between(start.dial.sun.second, end.dial.sun.second),
                ) { hour -> after.dial.hours.indexOf(hour).let { between(before.dot(it), after.dot(it)) } }
                marks(before, after)
                for (id in TEXTS) text(before.still, after.still, id, turn, Still.WORD)
                with(Hands(after.dial.x, after.dial.y, after.dial.radius, Time.now().atZone(ZoneId.systemDefault()).toLocalTime())) {
                    hour(to.palette, light)
                    minute(to.palette, light)
                }
            }
        }
    }

    /** One end of the film. */
    private inner class Look(drawing: DialDrawing, size: SizeF) {
        val still = Still(context, drawing.draw(size), size)
        val light = if (drawing.bright) 1f else 0f
        val dial = still.box(R.id.flip)!!.let { Dial(it.centerX(), it.centerY(), it.width() / 2, still.dp, drawing.steps) }

        /** How much there is to see of an hour's dot. */
        fun dot(hour: Int) = if (dial.hours[hour].covered) 1 - light else 1f

        fun shines(mark: Dial.Mark) = light > 0 && mark.state != Step.State.OFF
    }

    private fun Film.marks(before: Look, after: Look) {
        val old = before.dial.marks
        val new = after.dial.marks
        // If there are very many, neighbours go together. That makes the film shorter to send.
        val together = 1 + new.size / 60
        val ways = mutableMapOf<Pair<Int, Boolean>, RcFloat>()
        for ((i, mark) in old.withIndex()) {
            if (new.any(mark::isLike)) continue
            val goes = ease(0.25f * (old.size - 1 - i) / old.size, 0.3f, Ease.BOTH).scaled(-1f, 1f)
            if (before.shines(mark)) lit(before.dial, mark, to.palette, goes) else dim(before.dial, mark, goes)
        }
        for ((i, mark) in new.withIndex()) {
            val was = old.find(mark::isLike)
            val (shone, shines) = (was != null && before.shines(was)) to after.shines(mark)
            if (was != null && shone == shines) {
                if (shines) lit(after.dial, mark, to.palette, 1f.n) else dim(after.dial, mark, null)
                continue
            }
            val comes = ways.getOrPut(i / together to shines) {
                val at = i / together * together / new.size.toFloat()
                if (shines) ease(0.15f + 0.6f * at, 0.5f, Ease.OUT) else ease(0.3f * (1 - at), 0.35f, Ease.BOTH)
            }
            val goes = comes.scaled(-1f, 1f)
            if (was != null) {
                dim(after.dial, mark, if (shines) goes else comes)
                lit(after.dial, if (shines) mark else was, to.palette, if (shines) comes else goes)
            } else {
                if (shines) lit(after.dial, mark, to.palette, comes) else dim(after.dial, mark, comes)
            }
        }
    }

    private companion object {
        val TEXTS = listOf(R.id.day, R.id.digits, R.id.detail)
    }
}
