package app.alarmswitch.widget

import android.content.Context
import android.graphics.RectF
import android.util.SizeF
import android.widget.Switch
import androidx.compose.remote.creation.dsl.RcFloat
import androidx.compose.remote.creation.dsl.minus
import androidx.compose.remote.creation.dsl.plus
import androidx.compose.remote.creation.dsl.times
import app.alarmswitch.R
import app.alarmswitch.Stairs
import app.alarmswitch.core.Step
import app.alarmswitch.ui.PASSED
import java.time.Instant
import kotlin.math.hypot
import kotlin.math.max

/**
 * The switch widget on its way from how it looked to how it looks now.
 *
 * When it goes on, light spreads out from the knob, and what the light reaches comes alive. When it
 * goes off, the light drains back into the knob. For anything else, only what has changed moves.
 */
internal class SwitchFilm(private val context: Context, private val from: SwitchDrawing, private val to: SwitchDrawing) {
    private val DP = context.resources.displayMetrics.density
    private val flips = from.bright != to.bright

    fun at(size: SizeF, since: Instant): ByteArray {
        val before = Look(from, size)
        val after = Look(to, size)
        return film(after.still.width, after.still.height, DP, if (flips) 1.5f else 1.2f, since) {
            if (flips) flip(before, after) else change(before, after)
        }
    }

    /** One end of the film. */
    private inner class Look(val drawing: SwitchDrawing, size: SizeF) {
        val still = Still(context, drawing.draw(size), size)
        val lit = drawing.bright
        val ground = if (lit) drawing.palette.lit else drawing.palette.off
        val step = if (lit) drawing.palette.litStep else drawing.palette.offStep
        val steps = drawing.face.steps
        val heights = drawing.heights(size)
        val width = still.width.toFloat()
        val height = still.height.toFloat()

        val toggle = still.view<Switch>(R.id.toggle)?.let { Toggle(still.box(R.id.toggle)!!, it.isChecked) }
        val icon = still.box(R.id.icon)

        /** What there is to tap besides the plate, and what it looks like. If two are equal, they look the same. */
        val button: Any? = toggle ?: pill(R.id.pill) ?: icon?.let { Icon(it, drawing.icon) }
        val offer: Pill? = pill(R.id.keep_off)

        private fun pill(id: Int) = still.box(id)?.let { Pill(id, it, still.words(id).map { word -> word.text }, still.ground(id), still.colour(id)) }

        /** Where the light comes from. */
        val lamp: Pair<Float, Float>? = when (button) {
            is Toggle -> button.knob to button.box.centerY()
            is Pill -> button.box.centerX() to button.box.centerY()
            is Icon -> button.box.centerX() to button.box.centerY()
            else -> null
        }
    }

    private inner class Toggle(val box: RectF, val on: Boolean) {
        val knob = if (on) box.right - box.height() / 2 else box.left + box.height() / 2
        val radius = box.height() / 2 - 5 * DP
        override fun equals(other: Any?) = other is Toggle && other.box == box && other.on == on
        override fun hashCode() = box.hashCode()
    }

    private data class Pill(val id: Int, val box: RectF, val words: List<String>, val ground: Int, val ink: Int)

    private data class Icon(val box: RectF, val drawing: Int)

    // Between dark and lit

    private fun Film.flip(before: Look, after: Look) {
        val lamp = Lamp(this, before, after)
        val (dark, lit) = if (after.lit) before to after else after to before
        world(dark, dark === after, lamp)
        canvas.save {
            clipPath(circle(lamp.x, lamp.y.rf, lamp.radius))
            world(lit, lit === after, lamp)
        }
    }

    /** The knob on its way, and the circle of light around it. */
    private inner class Lamp(film: Film, before: Look, after: Look) {
        private val start = before.lamp ?: after.lamp ?: (after.width / 2 to after.height / 2)
        private val end = after.lamp ?: start
        private val on = after.lit
        val y = end.second

        /** Far enough to cover everything, wherever the knob is. */
        private val reach = listOf(start.first, end.first).maxOf { hypot(max(it, after.width - it), max(y, after.height - y)) } + 2 * DP
        private val begins = if (on) 0.08f else 0f
        private val lasts = if (on) 0.62f else 0.52f

        val left: RcFloat
        val right: RcFloat
        val x: RcFloat
        val radius: RcFloat

        init {
            with(film.canvas) {
                val half = (after.toggle ?: before.toggle)?.radius ?: 0f
                // Its front leaves first and its back follows, so the knob stretches on the way.
                val front = film.spring(0f, 0.55f, 0.10f)
                val back = film.spring(0.05f, 0.65f, 0.10f)
                val way = end.first - start.first
                left = ((if (way > 0) back else front) * way + (start.first - half)).flush()
                right = ((if (way > 0) front else back) * way + (start.first + half)).flush()
                x = ((left + right) * 0.5f).flush()
                val spread = film.ease(begins, lasts, Ease.BOTH)
                radius = ((if (on) spread else 1f - spread) * reach + 0.5f).flush()
            }
        }

        /** When the edge of the light gets to a point. */
        fun reaches(px: Float, py: Float): Float {
            val share = (hypot(px - end.first, py - y) / reach).coerceIn(0f, 1f)
            return begins + lasts * Ease.BOTH.whenAt(if (on) share else 1 - share)
        }
    }

    /** Everything on the widget at one of its two ends. What [arrives] rises as the light passes. */
    private fun Film.world(look: Look, arrives: Boolean, lamp: Lamp) = with(canvas) {
        colour(look.ground)
        drawRect(0f, 0f, look.width, look.height)

        val floor = look.height * (1 - Stairs.FLAT)
        val tops = look.heights.mapIndexed { i, share ->
            val top = look.height * (1 - share)
            if (!look.lit || look.steps[i].state == Step.State.PASSED) return@mapIndexed top
            val at = lamp.reaches(look.width * (i + 0.5f) / look.heights.size, top)
            if (arrives) (spring(max(0f, at - 0.05f), 0.6f, 0.22f) * (top - floor) + floor).toFloat()
            else (ease(max(0f, at - 0.24f), 0.26f, Ease.BOTH) * (floor - top) + top).toFloat()
        }
        stairs(look, tops)

        when (val button = look.button) {
            is Toggle -> toggle(look, button, lamp.left, lamp.right)
            null -> Unit
            else -> button(look, button)
        }
        look.offer?.let { button(look, it) }

        for (id in TEXTS) for (word in look.still.words(id)) {
            colour(look.still.colour(id))
            if (!arrives) { drawPath(path(word.outline)); continue }
            val at = max(0f, lamp.reaches(word.middle, word.baseline - word.size / 3) - 0.06f)
            rising(word, spring(at, 0.55f, 0.14f))
        }
    }

    // When it stays dark or lit

    private fun Film.change(before: Look, after: Look) = with(canvas) {
        colour(after.ground)
        drawRect(0f, 0f, after.width, after.height)
        steps(before, after)
        swap(before, after, before.button, after.button)
        swap(before, after, before.offer, after.offer)
        for (id in TEXTS) text(before.still, after.still, id)
    }

    private fun Film.steps(before: Look, after: Look) = with(canvas) {
        if (before.steps.size == after.steps.size) {
            val tops = after.heights.mapIndexed { i, share ->
                val old = after.height * (1 - before.heights[i])
                val new = after.height * (1 - share)
                if (old == new) new else (spring(i * 0.012f, 0.6f, 0.18f) * (new - old) + old).toFloat()
            }
            stairs(after, tops)
            // The alarm that has just rung fades away.
            steps(tops, after) { after.steps[it].state == Step.State.PASSED && before.steps[it].state != Step.State.PASSED }?.let {
                colour(after.step, 1f - ease(0.1f, 0.6f, Ease.BOTH))
                drawPath(it)
            }
        } else {
            val sink = ease(0f, 0.28f, Ease.BOTH)
            stairs(before, before.heights.map { (sink * (it * before.height) + before.height * (1 - it)).toFloat() })
            val wave = 0.35f / after.heights.size.coerceAtLeast(1)
            stairs(after, after.heights.mapIndexed { i, share -> (spring(0.16f + i * wave, 0.6f, 0.2f) * (-share * after.height) + after.height).toFloat() })
        }
    }

    /** One button makes way for another, which opens up from its middle. */
    private fun Film.swap(before: Look, after: Look, old: Any?, new: Any?) = with(canvas) {
        if (old == new) { if (new != null) button(after, new); return@with }
        if (old != null) button(before, old)
        val middle = (new ?: old)!!.box
        val reach = hypot(max(middle.width(), old?.box?.width() ?: 0f), middle.height()) / 2 + 2 * DP
        val opens = ease(0.08f, 0.5f, Ease.BOTH) * reach + 0.5f
        save {
            clipPath(circle(middle.centerX().rf, middle.centerY().rf, opens.flush()))
            colour(after.ground)
            drawRect(0f, 0f, after.width, after.height)
            stairs(after, after.heights.map { after.height * (1 - it) })
            if (new != null) button(after, new)
        }
    }

    private val Any.box: RectF get() = when (this) {
        is Toggle -> box
        is Pill -> box
        else -> (this as Icon).box
    }

    // Parts

    private fun Film.stairs(look: Look, tops: List<Float>) {
        fun draw(strength: Float, which: (Int) -> Boolean) {
            val outline = steps(tops, look, which) ?: return
            canvas.paint { color(look.step.faded(strength)) }
            canvas.drawPath(outline)
        }
        draw(1f) { look.steps[it].state != Step.State.PASSED }
        draw(PASSED) { look.steps[it].state == Step.State.PASSED }
    }

    /** Like [Stairs.path], for steps whose [tops] may move. */
    private fun Film.steps(tops: List<Float>, look: Look, which: (Int) -> Boolean) =
        if (tops.indices.none(which)) null else canvas.remotePathData {
            fun edge(i: Int) = Stairs.edge(i, tops.size, look.width)
            var open = false
            for (i in tops.indices) {
                if (which(i)) {
                    if (!open) moveTo(edge(i), look.height)
                    lineTo(edge(i), tops[i])
                    lineTo(edge(i + 1), tops[i])
                }
                if (open && !which(i) || which(i) && i == tops.lastIndex) {
                    lineTo(edge(if (which(i)) i + 1 else i), look.height)
                    close()
                }
                open = which(i)
            }
        }

    private fun Film.button(look: Look, button: Any) = with(canvas) {
        when (button) {
            is Toggle -> toggle(look, button, (button.knob - button.radius).rf, (button.knob + button.radius).rf)
            is Pill -> {
                colour(button.ground)
                pill(button.box)
                colour(button.ink)
                look.still.words(button.id).forEach { drawPath(path(it.outline)) }
            }
            is Icon -> {
                colour(if (look.lit) look.drawing.palette.ink else look.drawing.palette.moon)
                context.outlines(button.drawing, button.box).forEach { drawPath(path(it.path)) }
            }
        }
    }

    private fun Film.toggle(look: Look, toggle: Toggle, left: RcFloat, right: RcFloat) = with(canvas) {
        val palette = look.drawing.palette
        val large = toggle.box.height() > 50 * DP
        val track = when {
            look.lit -> if (large) R.drawable.switch_track_on_large else R.drawable.switch_track_on
            else -> if (large) R.drawable.switch_track_off_large else R.drawable.switch_track_off
        }
        for (outline in context.outlines(track, toggle.box)) {
            colour((if (look.lit) palette.ink else palette.moon).faded(outline.strength))
            drawPath(path(outline.path))
        }
        colour(if (look.lit) palette.lit else palette.moonSoft)
        val y = toggle.box.centerY()
        val radius = toggle.radius.rf
        drawRoundRect(left, (y - toggle.radius).rf, right, (y + toggle.radius).rf, radius, radius)
    }

    private companion object {
        val TEXTS = listOf(R.id.headline, R.id.day, R.id.digits, R.id.detail)
    }
}
