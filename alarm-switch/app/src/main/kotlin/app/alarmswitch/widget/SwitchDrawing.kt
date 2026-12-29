package app.alarmswitch.widget

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.util.SizeF
import android.view.View
import android.widget.RemoteViews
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

    override fun film(before: WidgetDrawing, size: SizeF, since: Instant): ByteArray =
        SwitchFilm(context, before as SwitchDrawing, this).at(size, since)

    override fun draw(size: SizeF, film: ByteArray?): RemoteViews = when {
        size.width < 110 -> tiny(size, film)
        size.width < 240 -> small(size, film)
        size.height < 150 -> strip(size, film)
        else -> tall(size, film)
    }

    /** How much of the height the loudest step takes up. */
    private fun reach(size: SizeF): Float = when {
        size.width < 110 -> 0.4f
        size.width < 240 -> 0.5f
        size.height < 150 -> 0.56f
        else -> 0.6f
    }

    fun heights(size: SizeF): List<Float> = Stairs.heights(face.steps, reach(size))

    private fun strip(size: SizeF, film: ByteArray?) = plate(R.layout.widget_strip, size, film) {
        write(R.id.headline, ringing ?: face.headline, strong)
        write(R.id.detail, if (ringing != null) "Ringing now" else face.detail, soft)
        switch()
    }

    private fun tall(size: SizeF, film: ByteArray?) = plate(R.layout.widget_tall, size, film) {
        val time = ringing?.substringBefore(' ') ?: face.digits
        write(R.id.day, if (ringing != null) "Ringing now" else face.day, soft)
        write(R.id.digits, time, if (bright) palette.ink else palette.offDim)
        views.setViewVisibility(R.id.digits, if (time.isEmpty()) View.GONE else View.VISIBLE)
        val line = when {
            ringing != null -> ringing.substringAfter(' ')
            !face.on -> if (face.why == Why.SKIPPED) "Off. ${face.back}" else face.back
            face.until.isEmpty() -> "${face.half} ${face.count}".trim()
            else -> "${face.until}, ${face.count}"
        }
        write(R.id.detail, line, strong)
        switch()

        // Off means only the next morning, so offer the other thing it could have meant.
        val offer = ringing == null && face.why == Why.SKIPPED
        views.setViewVisibility(R.id.keep_off, if (offer) View.VISIBLE else View.GONE)
        write(R.id.keep_off, "Keep off", palette.moon)
        ground(R.id.keep_off, palette.offTrack)
        views.setOnClickPendingIntent(R.id.keep_off, tap(context, TapReceiver.KEEP_OFF, Where.WIDGET))
    }

    private fun small(size: SizeF, film: ByteArray?) = plate(R.layout.widget_small, size, film) {
        write(R.id.headline, ringing ?: face.headline, strong)
        write(R.id.detail, if (ringing != null) "Ringing now" else face.detail, soft)
        views.setViewVisibility(R.id.detail, if (size.height < 140) View.GONE else View.VISIBLE)
        switch()
    }

    private fun tiny(size: SizeF, film: ByteArray?) = plate(R.layout.widget_tiny, size, film) {
        val word = if (face.why == Why.EMPTY) "Set up" else if (face.on) "On" else "Off"
        write(R.id.headline, turn.word ?: word, strong)
        icon(R.id.icon, icon, strong)
        views.setOnClickPendingIntent(android.R.id.background, turn.onTap)
        views.setContentDescription(android.R.id.background, turn.spoken)
    }

    private fun plate(layout: Int, size: SizeF, film: ByteArray?, fill: Sheet.() -> Unit) = sheet(layout, film) {
        // Under a film too, so that there is never a hole in the home screen.
        views.setColorStateList(android.R.id.background, "setBackgroundTintList", ColorStateList.valueOf(ground))
        views.setImageViewBitmap(R.id.stairs, if (still) stairs(size) else null)
        views.setOnClickPendingIntent(android.R.id.background, openApp(context))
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
            views.setOnClickPendingIntent(R.id.pill, turn.onTap)
        }

        views.setCompoundButtonChecked(R.id.toggle, face.on)
        colours(R.id.toggle, "setTrackTintList", on = palette.ink, off = palette.moon)
        colours(R.id.toggle, "setThumbTintList", on = palette.lit, off = palette.moonSoft)
        views.setContentDescription(R.id.flip, face.spoken)
        views.setCharSequence(R.id.flip, "setStateDescription", if (face.on) "On" else "Off")
        views.setOnClickPendingIntent(R.id.flip, turn.onTap)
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
