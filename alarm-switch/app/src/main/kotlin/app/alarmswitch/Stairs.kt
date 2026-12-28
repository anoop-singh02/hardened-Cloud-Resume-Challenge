package app.alarmswitch

import android.graphics.Path
import app.alarmswitch.core.Step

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

    /** One outline for all steps that pass [draw], so no hairlines show between neighbours. */
    inline fun path(heights: List<Float>, width: Float, height: Float, draw: (Int) -> Boolean = { true }): Path {
        val path = Path()
        val step = width / heights.size
        var open = false
        heights.forEachIndexed { i, share ->
            val left = i * step
            val right = left + step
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
