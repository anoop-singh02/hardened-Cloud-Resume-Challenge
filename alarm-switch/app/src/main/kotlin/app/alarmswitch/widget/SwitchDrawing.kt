package app.alarmswitch.widget

import android.content.Context
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.os.Build.VERSION_CODES.BAKLAVA
import android.util.SizeF
import android.util.TypedValue.COMPLEX_UNIT_DIP
import android.util.TypedValue.COMPLEX_UNIT_SP
import android.util.TypedValue.applyDimension
import android.widget.RemoteViews
import androidx.annotation.RequiresApi
import app.alarmswitch.R
import app.alarmswitch.Sky
import app.alarmswitch.TapReceiver
import app.alarmswitch.core.Palette
import app.alarmswitch.core.Palette.Companion.WHITE
import app.alarmswitch.core.Scene
import app.alarmswitch.core.Where
import app.alarmswitch.core.Why
import app.alarmswitch.core.faded
import app.alarmswitch.lamp
import app.alarmswitch.sky
import app.alarmswitch.tap
import java.time.Instant
import java.util.Locale
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * The switch, under a sky in which the sun comes up when it is on. While an alarm rings, it gives way to
 * "Stop", so a tap can only mean that alarm. After it, "I'm up" stays there until the last alarm of the
 * morning, so a second tap cannot flip the switch. With a [clock], that is what large ones show first.
 */
internal class SwitchDrawing(context: Context, scene: Scene, palette: Palette, private val clock: Boolean = false) :
    WidgetDrawing(context, scene, palette) {
    private val face = scene.face
    private val ringing = scene.ringing
    private val turn = Turn(context, scene, palette)

    /** Whether the sun is up. */
    val bright = face.on || ringing != null
    private val strong = WHITE.faded(if (bright) 1f else 0.72f)
    private val soft = WHITE.faded(if (bright) 0.78f else 0.56f)

    override val shown get() = listOf(face.copy(soon = false), ringing)

    @RequiresApi(BAKLAVA)
    override fun film(before: WidgetDrawing, size: SizeF, since: Instant): RemoteViews =
        SwitchFilm(context, before as SwitchDrawing, this).at(size, since)

    override fun draw(size: SizeF): Sheet {
        val form = form(size)
        return sheet(form.layout) {
            val sky = sky(size)
            views.setImageViewBitmap(R.id.picture, picture(size, size.width, size.height) { sky(sky, palette, if (bright) 1f else 0f) })
            button(android.R.id.background, openApp(context))
            when (form) {
                Form.TINY -> tiny(size)
                Form.SMALL -> small(size)
                Form.STRIP -> strip(size)
                Form.CLOCK -> clock(size)
                Form.SQUARE, Form.TALL -> tall(size, form)
            }
            form.lamp?.let { switch(it) }
        }
    }

    /** What there is room for. */
    private enum class Form(val layout: Int, val lamp: Lamp?) {
        TINY(R.layout.widget_tiny, null),
        SMALL(R.layout.widget_small, Lamp(88f, 46f, left = 20f)),
        SQUARE(R.layout.widget_square, Lamp(88f, 46f, left = 18f)),
        STRIP(R.layout.widget_strip, Lamp(88f, 46f, left = 12f)),
        TALL(R.layout.widget_tall, Lamp(104f, 54f, left = 12f, below = 26f)),
        CLOCK(R.layout.widget_clock, Lamp(88f, 46f, left = 12f)),
    }

    /** The picture of a switch, which has room around it for its light. In dp. */
    class Lamp(width: Float, height: Float, left: Float, below: Float = 20f) {
        val track = RectF(left, 20f, left + width, 20f + height)
        val width = track.right + 20
        val height = track.bottom + below
    }

    private fun form(size: SizeF) = when {
        clock && size.width >= 240 && size.height >= 150 -> Form.CLOCK
        size.width < 110 || size.width < 240 && size.height < 80 -> Form.TINY
        size.width < 300 && size.height >= 186 -> Form.SQUARE
        size.width < 300 && size.height >= 80 -> Form.SMALL
        size.height < 150 -> Form.STRIP
        else -> Form.TALL
    }

    fun lamp(size: SizeF): Lamp? = form(size).lamp

    fun sky(size: SizeF): Sky {
        val (w, h) = size.width to size.height
        fun sky(x: Float, rim: Float, planet: Float, reach: Float, stars: Int, vararg clear: RectF, sun: Float = 0f, high: Float = 0f) =
            Sky(w * dp, h * dp, dp, x * dp, rim * dp, planet * dp, reach * dp, sun * dp, high * dp, stars, clear.map { it.scaled(dp) })
        // No star is where the layouts have words or the switch, with a little room around it. WordsTest checks that.
        fun switch(left: Float, top: Float) = with(lamp(size)!!.track) { RectF(left - 5, top - 5, left + width() + 5, top + height() + 5) }
        // Where the switch is on, its knob is right above the horizon, as if it were the sun.
        return when (form(size)) {
            Form.TINY -> sky(w / 2, 0.66f * h, planet = 1.6f * w, reach = 0.85f * w, stars = 9, sun = min(0.17f * h, 0.2f * w), high = 0.30f * h)
            Form.SMALL -> sky(
                w / 2, max(0.86f * h, h / 2 + 40), planet = 640f, reach = min(0.6f * w, 0.9f * h), stars = 14,
                RectF(12f, h / 2 - 68, w - 12, h / 2 + 20), switch(w / 2 - 44, if (h < 140) h / 2 - 8 else h / 2 + 3),
            )
            Form.SQUARE -> sky(
                83f, h - 15, planet = 420f, reach = 0.72f * h, stars = 16,
                RectF(12f, 16f, min(136f, w - 12), 90f), RectF(12f, 86f, w - 12, 126f), switch(18f, h - 66),
            )
            Form.STRIP -> sky(
                w - 43, 0.8f * h, planet = 760f, reach = min(165f, 0.43f * w), stars = 18,
                RectF(18f, h / 2 - 28, w - 113, h / 2 + 28), switch(w - 108, h / 2 - 23),
            )
            Form.TALL -> sky(
                0.62f * w, 0.8f * h, planet = 620f, reach = min(0.92f * h, 220f), stars = 34,
                RectF(18f, 20f, 210f, 146f), RectF(18f, 112f, w - 12, 146f), RectF(18f, h - 64, 142f, h - 12), switch(w - 124, 20f), sun = 17f,
            )
            Form.CLOCK -> sky(
                w - 43, 0.9f * h, planet = 900f, reach = min(0.8f * h, 190f), stars = 34,
                RectF(18f, 16f, 280f, h), RectF(18f, h - 70, w - 113, h), switch(w - 108, h - 66),
            )
        }
    }

    // The words

    private val detail = if (ringing != null) "Ringing now" else face.detail

    private fun Sheet.strip(size: SizeF) {
        write(R.id.headline, ringing ?: face.headline, strong)
        write(R.id.detail, detail, soft)
        show(R.id.detail, size.height >= 55 && size.width >= 300)
    }

    private fun Sheet.small(size: SizeF) {
        val short = if (face.on || ringing != null) detail else face.backShort.ifEmpty { detail }
        val roomy = size.height >= 140
        val lines = if (roomy) lines(short, 13f, size.width - 28) else 1
        write(R.id.headline, ringing ?: face.headline, strong)
        write(R.id.detail, short, soft)
        show(R.id.detail, roomy)
        high(R.id.detail, 17f * lines)
        // With one line more, the words move up, but the switch stays where it is.
        views.setViewPadding(R.id.words, 0, 0, 0, (17f * (lines - 1) * dp).roundToInt())
    }

    private fun Sheet.clock(size: SizeF) {
        val roomy = size.height >= 170
        // The phone keeps these right, and knows whether its owner counts up to 12 or to 24.
        val date = android.text.format.DateFormat.getBestDateTimePattern(Locale.ENGLISH, if (roomy || size.width >= 320) "EEEEMMMMd" else "EEEMMMd")
        for ((id, twelve, whole) in listOf(Triple(R.id.time, "h:mm", "HH:mm"), Triple(R.id.date, date, date))) {
            views.setCharSequence(id, "setFormat12Hour", twelve)
            views.setCharSequence(id, "setFormat24Hour", whole)
        }
        views.setTextColor(R.id.time, WHITE)
        views.setTextColor(R.id.date, WHITE.faded(0.72f))
        views.setViewLayoutMargin(R.id.date, RemoteViews.MARGIN_END, if (roomy) 20f else 124f, COMPLEX_UNIT_DIP)
        strip(size)
        show(R.id.detail, roomy)
        // As high as it can be if the home screen gives the widget a little less room than it has said. If this
        // were up to the layout, the time would have another size as soon as a film begins.
        val most = min(0.96f * size.height - (if (roomy) 98 else 80), 110f)
        val height = min(most, heightOf("00:00", size.width - 40, weight = 400, spacing = -0.045f))
        high(R.id.time, height)
        // The larger a digit is, the more room it leaves on its left. Without that, all lines begin at the same place.
        views.setViewLayoutMargin(R.id.time, RemoteViews.MARGIN_START, -0.04f * height, COMPLEX_UNIT_DIP)
    }

    private fun Sheet.tall(size: SizeF, form: Form) {
        val (above, large) = when {
            ringing != null -> "Ringing now" to ringing.substringBefore(' ')
            face.why == Why.SETS_OFF -> "All sets" to "Off"
            face.on -> "${face.day}, ${face.count}" to face.digits
            else -> face.day to face.digits
        }
        val off = if (form == Form.SQUARE) face.backShort.ifEmpty { face.back } else face.back
        val below = when {
            ringing != null -> ringing.substringAfter(' ')
            face.on -> face.until.ifEmpty { face.half }
            else -> if (face.why == Why.SKIPPED) "Off. $off" else off
        }
        write(R.id.day, above, soft)
        // A time at which nothing rings is not the first thing to see.
        write(R.id.digits, large, if (bright) strong else soft)
        show(R.id.digits, large.isNotEmpty())
        val (most, room) = if (form == Form.SQUARE) 48f to size.width - 34 else 72f to size.width - 157
        high(R.id.digits, min(most, heightOf(large, room, weight = 500, spacing = -0.035f)))
        write(R.id.detail, below, strong)
        if (form == Form.SQUARE) high(R.id.detail, 18f * lines(below, 13.5f, size.width - 36))

        // Off means only the next morning, so offer the other thing it could have meant, if there is room under the words.
        val offer = "Keep off".takeIf { form == Form.TALL && ringing == null && face.why == Why.SKIPPED && size.height >= 200 }
        if (form == Form.TALL) pill(R.id.keep_off, offer, WHITE.faded(0.9f), palette.control, tap(context, TapReceiver.KEEP_OFF, Where.WIDGET))
    }

    private fun Sheet.tiny(size: SizeF) {
        val word = if (face.why == Why.EMPTY) "Set up" else if (face.on) "On" else "Off"
        write(R.id.headline, turn.word ?: word, strong)
        // It is in the middle of what is below the horizon.
        views.setViewPadding(R.id.words, 0, (0.68f * size.height * dp).roundToInt(), 0, 0)
        high(R.id.headline, min(20f, 0.32f * size.height - 3))
        button(android.R.id.background, turn.onTap, turn.spoken)
    }

    private fun Sheet.high(id: Int, height: Float) = views.setViewLayoutHeight(id, height, COMPLEX_UNIT_DIP)

    /** How many lines a text takes. If this is a little wrong, its letters will be a little smaller. */
    private fun lines(text: String, size: Float, width: Float): Int {
        val paint = Paint().apply {
            textSize = applyDimension(COMPLEX_UNIT_SP, size, context.resources.displayMetrics)
            typeface = Typeface.create(Typeface.DEFAULT, 450, false)
        }
        return if (paint.measureText(text) < width * dp) 1 else 2
    }

    /**
     * How high a line is whose letters are so large that it just fits into this [width]. Android looks for that size by
     * itself, but forgets a part of the [spacing] there, and then has no room for the last letter.
     */
    private fun heightOf(text: String, width: Float, weight: Int, spacing: Float): Float {
        val paint = Paint().apply {
            textSize = 100f
            letterSpacing = spacing
            typeface = Typeface.create(Typeface.DEFAULT, weight, false)
        }
        return 0.95f * width / paint.measureText(text).coerceAtLeast(1f) * paint.fontMetrics.run { descent - ascent }
    }

    /**
     * The switch only shows how things are. A tap on it is caught by the view around it, because a
     * switch that listens for itself also flips when a swipe between two pages of the home screen
     * starts on it, and when the home screen restarts and puts back how it was some time ago.
     */
    private fun Sheet.switch(lamp: Lamp) {
        turn.put(this)
        show(R.id.flip, turn.word == null && face.why != Why.EMPTY)
        val switch = picture(lamp, lamp.width, lamp.height) {
            val place = if (face.on) 1f else 0f
            lamp(lamp.track.scaled(dp), dp, palette, place, light = place)
        }
        views.setImageViewBitmap(R.id.toggle, switch)
        views.setCharSequence(R.id.flip, "setStateDescription", if (face.on) "On" else "Off")
        button(R.id.flip, turn.onTap, face.spoken)
    }
}

internal fun RectF.scaled(by: Float) = RectF(left * by, top * by, right * by, bottom * by)
