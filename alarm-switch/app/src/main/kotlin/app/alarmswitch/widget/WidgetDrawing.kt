package app.alarmswitch.widget

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.util.SizeF
import android.view.View
import android.widget.RemoteViews
import androidx.core.graphics.ColorUtils
import app.alarmswitch.R
import app.alarmswitch.Stairs
import app.alarmswitch.TapReceiver
import app.alarmswitch.core.Face
import app.alarmswitch.core.Palette
import app.alarmswitch.core.Step
import app.alarmswitch.core.Where
import app.alarmswitch.core.Why
import app.alarmswitch.ring.RingActivity
import app.alarmswitch.tap
import app.alarmswitch.ui.MainActivity
import app.alarmswitch.ui.PASSED
import kotlin.math.roundToInt

/**
 * What the widget looks like right now. [ringing] names the alarm that is going off, if any.
 * While one is, the switch gives way to "Stop", so a tap can only mean that alarm. After it, "I'm up"
 * stays there until the last alarm of the morning, so a second tap cannot flip the switch.
 */
class WidgetDrawing(
    private val context: Context,
    private val face: Face,
    private val palette: Palette,
    private val ringing: String?,
) {
    private val bright = face.on || ringing != null
    private val ground = if (bright) palette.lit else palette.off
    private val strong = if (bright) palette.ink else palette.moon
    private val soft = if (bright) palette.inkSoft else palette.moonSoft

    /** What a tap does while there is no switch: stops this alarm, or asks about the rest of the morning. */
    private val button: Pair<String, PendingIntent>? = when {
        ringing != null -> "Stop" to tap(context, TapReceiver.STOP, Where.WIDGET)
        face.begun -> "I'm up" to RingActivity.ask(context, Where.WIDGET)
        else -> null
    }

    private val flip = tap(context, if (face.on) TapReceiver.SWITCH_OFF else TapReceiver.SWITCH_ON, Where.WIDGET)

    fun at(sizes: List<SizeF>): RemoteViews =
        if (sizes.size == 1) draw(sizes.single()) else RemoteViews(sizes.take(16).associateWith(::draw))

    fun draw(size: SizeF): RemoteViews = when {
        size.width < 110 -> tiny(size)
        size.width < 240 -> small(size)
        size.height < 150 -> strip(size)
        else -> tall(size)
    }

    private fun strip(size: SizeF) = plate(R.layout.widget_strip, size, reach = 0.56f).apply {
        write(R.id.headline, ringing ?: face.headline, strong)
        write(R.id.detail, if (ringing != null) "Ringing now" else face.detail, soft)
        switch()
    }

    private fun tall(size: SizeF) = plate(R.layout.widget_tall, size, reach = 0.6f).apply {
        val time = ringing?.substringBefore(' ') ?: face.digits
        write(R.id.day, if (ringing != null) "Ringing now" else face.day, soft)
        write(R.id.digits, time, if (bright) palette.ink else palette.offDim)
        setViewVisibility(R.id.digits, if (time.isEmpty()) View.GONE else View.VISIBLE)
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
        setViewVisibility(R.id.keep_off, if (offer) View.VISIBLE else View.GONE)
        setTextColor(R.id.keep_off, palette.moon)
        tint(R.id.keep_off, palette.offTrack)
        setOnClickPendingIntent(R.id.keep_off, tap(context, TapReceiver.KEEP_OFF, Where.WIDGET))
    }

    private fun small(size: SizeF) = plate(R.layout.widget_small, size, reach = 0.5f).apply {
        write(R.id.headline, ringing ?: face.headline, strong)
        write(R.id.detail, if (ringing != null) "Ringing now" else face.detail, soft)
        setViewVisibility(R.id.detail, if (size.height < 140) View.GONE else View.VISIBLE)
        switch()
    }

    private fun tiny(size: SizeF) = plate(R.layout.widget_tiny, size, reach = 0.4f).apply {
        val word = if (face.why == Why.EMPTY) "Set up" else if (face.on) "On" else "Off"
        write(R.id.headline, button?.first ?: word, strong)
        val icon = if (ringing != null) R.drawable.ic_stop else if (face.on) R.drawable.ic_alarm else R.drawable.ic_alarm_off
        setImageViewResource(R.id.icon, icon)
        setColorStateList(R.id.icon, "setImageTintList", ColorStateList.valueOf(strong))
        if (button == null && face.why == Why.EMPTY) return@apply
        setOnClickPendingIntent(android.R.id.background, button?.second ?: flip)
        val spoken = button?.first ?: "Switch ${if (face.on) "off" else "on"}"
        setContentDescription(android.R.id.background, "${ringing ?: "${face.headline}. ${face.detail}"}. $spoken")
    }

    private fun plate(layout: Int, size: SizeF, reach: Float) = RemoteViews(context.packageName, layout).apply {
        tint(android.R.id.background, ground)
        setImageViewBitmap(R.id.stairs, stairs(size, reach))
        setOnClickPendingIntent(
            android.R.id.background,
            PendingIntent.getActivity(
                context, 0, Intent(context, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE,
            ),
        )
    }

    /**
     * The switch only shows how things are. A tap on it is caught by the view around it, because a
     * switch that listens for itself also flips when a swipe between two pages of the home screen
     * starts on it, and when the home screen restarts and puts back how it was some time ago.
     */
    private fun RemoteViews.switch() {
        setViewVisibility(R.id.flip, if (button == null && face.why != Why.EMPTY) View.VISIBLE else View.GONE)
        setViewVisibility(R.id.pill, if (button != null) View.VISIBLE else View.GONE)
        if (button != null) {
            val (word, onTap) = button
            write(R.id.pill, word, if (ringing != null) palette.lit else palette.ink)
            tint(R.id.pill, if (ringing != null) palette.ink else ColorUtils.setAlphaComponent(palette.ink, 0x22))
            setOnClickPendingIntent(R.id.pill, onTap)
        }

        setCompoundButtonChecked(R.id.toggle, face.on)
        setColorStateList(R.id.toggle, "setTrackTintList", onOff(palette.ink, palette.moon))
        setColorStateList(R.id.toggle, "setThumbTintList", onOff(palette.lit, palette.moonSoft))
        setContentDescription(R.id.flip, face.spoken)
        setCharSequence(R.id.flip, "setStateDescription", if (face.on) "On" else "Off")
        setOnClickPendingIntent(R.id.flip, flip)
    }

    private fun stairs(size: SizeF, reach: Float): Bitmap {
        val density = context.resources.displayMetrics.density
        val width = (size.width * density).roundToInt().coerceIn(1, MOST_PIXELS)
        val height = (size.height * density).roundToInt().coerceIn(1, MOST_PIXELS)
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        if (face.steps.isEmpty()) return bitmap

        val heights = Stairs.heights(face.steps, reach)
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

    private fun RemoteViews.write(id: Int, text: String, colour: Int) {
        setTextViewText(id, text)
        setTextColor(id, colour)
    }

    private fun RemoteViews.tint(id: Int, colour: Int) =
        setColorStateList(id, "setBackgroundTintList", ColorStateList.valueOf(colour))

    private fun onOff(on: Int, off: Int) = ColorStateList(
        arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()), intArrayOf(on, off),
    )

    private companion object {
        /** Android rejects a widget whose pictures take more memory than the screen. */
        const val MOST_PIXELS = 1400
    }
}
