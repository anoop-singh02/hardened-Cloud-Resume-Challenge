package app.alarmswitch

import android.graphics.Path
import app.alarmswitch.core.Step
import kotlin.math.round

/**
 * The mark of this app: one step per alarm, as tall as it is loud. The widget and the screens
 * draw it with the same code.
 */
object Stairs {
    /** What is left of a step that is switched off, as a share of the full height. */
    const val FLAT = 0.045f

    fun heights(steps: List<Step>, reach: Float): List<Float> = steps.map {
        if (it.state == Step.State.OFF) FLAT else (reach * it.loudness / 100f).coerceAtLeast(FLAT)
    }

    /** Where step [i] of [count] begins: between two pixels, so that no hairline shows there. */
    fun edge(i: Int, count: Int, width: Float): Float = round(width * i / count)

    /** One outline for all steps that pass [draw], so no hairlines show between neighbours. */
    inline fun path(heights: List<Float>, width: Float, height: Float, draw: (Int) -> Boolean = { true }): Path {
        val path = Path()
        var open = false
        heights.forEachIndexed { i, share ->
            val left = edge(i, heights.size, width)
            val right = edge(i + 1, heights.size, width)
            val top = height * (1 - share)
            if (draw(i)) {
                if (!open) path.moveTo(left, height)
                path.lineTo(left, top)
                path.lineTo(right, top)
                open = true
            } else if (open) {
                path.lineTo(left, height)
                path.close()
                open = false
            }
        }
        if (open) {
            path.lineTo(width, height)
            path.close()
        }
        return path
    }
}
