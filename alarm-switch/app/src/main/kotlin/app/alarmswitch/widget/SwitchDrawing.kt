package app.alarmswitch.widget

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.os.Build.VERSION_CODES.BAKLAVA
import android.util.SizeF
import android.util.TypedValue
import android.util.TypedValue.COMPLEX_UNIT_DIP
import android.util.TypedValue.COMPLEX_UNIT_SP
import android.view.View
import android.widget.RemoteViews
import androidx.annotation.RequiresApi
import app.alarmswitch.R
import app.alarmswitch.Stairs
import app.alarmswitch.TapReceiver
import app.alarmswitch.core.Palette
import app.alarmswitch.core.Scene
import app.alarmswitch.core.Step
import app.alarmswitch.core.Where
import app.alarmswitch.core.Why
import app.alarmswitch.tap
import app.alarmswitch.ui.PASSED
import java.time.Instant
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * The switch. While an alarm rings, it gives way to "Stop", so a tap can only mean that alarm. After it,
 * "I'm up" stays there until the last alarm of the morning, so a second tap cannot flip the switch.
 */
internal class SwitchDrawing(context: Context, scene: Scene, palette: Palette) : WidgetDrawing(context, scene, palette) {
    val face = scene.face
    private val ringing = scene.ringing
    val bright = face.on || ringing != null
    private val ground = if (bright) palette.lit else palette.off
    private val strong = if (bright) palette.ink else palette.moon
    private val soft = if (bright) palette.inkSoft else palette.moonSoft

    private val turn = Turn(context, scene)

    /** Stands for the switch where there is no room for one. */
    val icon = if (ringing != null) R.drawable.ic_stop else if (face.on) R.drawable.ic_alarm else R.drawable.ic_alarm_off

    override val shown get() = listOf(face, ringing)

    @RequiresApi(BAKLAVA)
    override fun film(before: WidgetDrawing, size: SizeF, since: Instant): RemoteViews =
        SwitchFilm(context, before as SwitchDrawing, this).at(size, since)

    override fun draw(size: SizeF): Sheet = when (form(size)) {
        Form.TINY -> tiny(size)
        Form.SMALL -> small(size)
        Form.STRIP -> strip(size)
        Form.TALL -> tall(size)
    }

    override fun preview(): RemoteViews = draw(Kind.SWITCH.usualSize).views

    /** What there is room for. [reach] is how much of the height the loudest step takes up. */
    private enum class Form(val reach: Float) { TINY(0.4f), SMALL(0.5f), STRIP(0.56f), TALL(0.6f) }

    private fun form(size: SizeF) = when {
        size.width < 110 || size.width < 240 && size.height < 80 -> Form.TINY
        size.width < 240 || size.width < 300 && size.height in 80f..<150f -> Form.SMALL
        size.height < 150 -> Form.STRIP
        else -> Form.TALL
    }

    fun heights(size: SizeF): List<Float> = Stairs.heights(face.steps, form(size).reach)

    /** The second line. */
    private val detail = if (ringing != null) "Ringing now" else face.detail

    private fun strip(size: SizeF) = plate(R.layout.widget_strip, size) {
        write(R.id.headline, ringing ?: face.headline, strong)
        write(R.id.detail, detail, soft)
        views.setViewVisibility(R.id.detail, if (size.height < 55 || size.width < 300) View.GONE else View.VISIBLE)
        switch()
    }

    private fun tall(size: SizeF) = plate(R.layout.widget_tall, size) {
        val (day, large) = when {
            ringing != null -> "Ringing now" to ringing.substringBefore(' ')
            face.why == Why.SETS_OFF -> "All sets" to "Off"
            else -> face.day to face.digits
        }
        write(R.id.day, day, soft)
        write(R.id.digits, large, if (bright) palette.ink else palette.offDim)
        views.setViewVisibility(R.id.digits, if (large.isEmpty()) View.GONE else View.VISIBLE)
        val line = when {
            ringing != null -> ringing.substringAfter(' ')
            !face.on -> if (face.why == Why.SKIPPED) "Off. ${face.back}" else face.back
            face.until.isEmpty() -> "${face.half} ${face.count}".trim()
            else -> "${face.until}, ${face.count}"
        }
        write(R.id.detail, line, strong)
        switch()

        // Off means only the next morning, so offer the other thing it could have meant, if there is room under the words.
        val offer = ringing == null && face.why == Why.SKIPPED && size.height >= 192
        views.setViewVisibility(R.id.keep_off, if (offer) View.VISIBLE else View.GONE)
        write(R.id.keep_off, "Keep off", palette.moon)
        ground(R.id.keep_off, palette.offTrack)
        button(R.id.keep_off, tap(context, TapReceiver.KEEP_OFF, Where.WIDGET))
    }

    private fun small(size: SizeF) = plate(R.layout.widget_small, size) {
        write(R.id.headline, ringing ?: face.headline, strong)
        write(R.id.detail, detail, soft)
        views.setViewVisibility(R.id.detail, if (size.height < 140) View.GONE else View.VISIBLE)
        views.setViewLayoutHeight(R.id.detail, 17f * lines(size.width - 28), COMPLEX_UNIT_DIP)
        switch()
    }

    /** How many lines the second line takes. If this is a little wrong, its letters will be a little smaller. */
    private fun lines(width: Float): Int {
        val metrics = context.resources.displayMetrics
        val paint = Paint().apply {
            textSize = TypedValue.applyDimension(COMPLEX_UNIT_SP, 13f, metrics)
            typeface = Typeface.create(Typeface.DEFAULT, 500, false)
        }
        return if (paint.measureText(detail) < width * metrics.density) 1 else 2
    }

    private fun tiny(size: SizeF) = plate(R.layout.widget_tiny, size) {
        val word = if (face.why == Why.EMPTY) "Set up" else if (face.on) "On" else "Off"
        write(R.id.headline, turn.word ?: word, strong)
        icon(R.id.icon, icon, strong)
        val side = min(36f, size.height - 22)
        views.setViewLayoutWidth(R.id.icon, side, COMPLEX_UNIT_DIP)
        views.setViewLayoutHeight(R.id.icon, side, COMPLEX_UNIT_DIP)
        button(android.R.id.background, turn.onTap, turn.spoken)
    }

    private fun plate(layout: Int, size: SizeF, fill: Sheet.() -> Unit) = sheet(layout) {
        ground(android.R.id.background, ground)
        views.setImageViewBitmap(R.id.stairs, once(size) { stairs(size) })
        button(android.R.id.background, openApp(context))
        fill()
    }

    /**
     * The switch only shows how things are. A tap on it is caught by the view around it, because a
     * switch that listens for itself also flips when a swipe between two pages of the home screen
     * starts on it, and when the home screen restarts and puts back how it was some time ago.
     */
    private fun Sheet.switch() {
        views.setViewVisibility(R.id.flip, if (turn.word == null && face.why != Why.EMPTY) View.VISIBLE else View.GONE)
        views.setViewVisibility(R.id.pill, if (turn.word != null) View.VISIBLE else View.GONE)
        if (turn.word != null) {
            write(R.id.pill, turn.word, if (ringing != null) palette.lit else palette.ink)
            ground(R.id.pill, if (ringing != null) palette.ink else palette.ink.faded(0.133f))
            button(R.id.pill, turn.onTap)
        }

        views.setCompoundButtonChecked(R.id.toggle, face.on)
        colours(R.id.toggle, "setTrackTintList", on = palette.ink, off = palette.moon)
        colours(R.id.toggle, "setThumbTintList", on = palette.lit, off = palette.moonSoft)
        views.setCharSequence(R.id.flip, "setStateDescription", if (face.on) "On" else "Off")
        button(R.id.flip, turn.onTap, face.spoken)
    }

    private fun stairs(size: SizeF): Bitmap {
        val density = context.resources.displayMetrics.density
        val width = (size.width * density).roundToInt().coerceIn(1, MOST_PIXELS)
        val height = (size.height * density).roundToInt().coerceIn(1, MOST_PIXELS)
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        if (face.steps.isEmpty()) return bitmap

        val heights = heights(size)
        val canvas = Canvas(bitmap)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = if (bright) palette.litStep else palette.offStep }
        fun draw(passed: Boolean) = canvas.drawPath(
            Stairs.path(heights, width.toFloat(), height.toFloat()) { (face.steps[it].state == Step.State.PASSED) == passed },
            paint,
        )
        draw(passed = false)
        paint.alpha = (255 * PASSED).roundToInt()
        draw(passed = true)
        return bitmap
    }

    private companion object {
        /** Android rejects a widget whose pictures take more memory than the screen. */
        const val MOST_PIXELS = 1400
    }
}
