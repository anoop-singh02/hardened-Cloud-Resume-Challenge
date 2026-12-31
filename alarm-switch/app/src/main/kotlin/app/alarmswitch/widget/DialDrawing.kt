package app.alarmswitch.widget

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.drawable.Icon
import android.os.Build.VERSION_CODES.BAKLAVA
import android.util.SizeF
import android.util.TypedValue.COMPLEX_UNIT_DIP
import android.widget.RemoteViews
import androidx.annotation.RequiresApi
import app.alarmswitch.Dial
import app.alarmswitch.Hands
import app.alarmswitch.Picture
import app.alarmswitch.R
import app.alarmswitch.core.Palette
import app.alarmswitch.core.Palette.Companion.WHITE
import app.alarmswitch.core.Scene
import app.alarmswitch.core.Why
import app.alarmswitch.core.faded
import app.alarmswitch.core.over
import app.alarmswitch.dial
import java.time.Instant
import java.time.LocalTime
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * A clock with a mark for each alarm. A tap anywhere switches all of them. Like the switch, it gives way to
 * "Stop" and "I'm up" while a morning is under way.
 */
internal class DialDrawing(context: Context, scene: Scene, palette: Palette) : WidgetDrawing(context, scene, palette) {
    private val face = scene.face
    private val ringing = scene.ringing
    private val turn = Turn(context, scene, palette)

    val steps = face.steps
    val bright = face.on || ringing != null
    private val light = if (bright) 1f else 0f

    override val shown get() = listOf(face.copy(soon = false), ringing)

    @RequiresApi(BAKLAVA)
    override fun film(before: WidgetDrawing, size: SizeF, since: Instant): RemoteViews =
        DialFilm(context, before as DialDrawing, this).at(size, since)

    override fun draw(size: SizeF): Sheet {
        // The home screen may give it a little less height than it has said, and a circle must not be cut off.
        val width = floor(min(size.width, size.height * 0.96f) * dp) / dp
        return draw(width, width)
    }

    override fun preview(usual: SizeF): RemoteViews =
        RemoteViews(PREVIEWS.associate { SizeF(it, it) to draw(it, PREVIEWS.last()).views })

    /** Its picture is [drawn] as large as this, but shown as wide as the widget is. */
    private fun draw(width: Float, drawn: Float): Sheet = sheet(R.layout.widget_dial) {
        val radius = width / 2
        fun box(id: Int, w: Float, h: Float, middle: Float = 0f) {
            views.setViewLayoutWidth(id, w * radius, COMPLEX_UNIT_DIP)
            views.setViewLayoutHeight(id, h * radius, COMPLEX_UNIT_DIP)
            views.setViewLayoutMargin(id, if (middle < 0) RemoteViews.MARGIN_BOTTOM else RemoteViews.MARGIN_TOP, abs(middle * radius), COMPLEX_UNIT_DIP)
        }
        box(R.id.flip, 2f, 2f)
        views.setImageViewBitmap(
            R.id.picture,
            picture(drawn, drawn, drawn) { (drawn * dp / 2).let { dial(Dial(it, it, it, dp, steps), palette, light) } },
        )
        hands(radius)

        // Between a finger and a thumb there is only room for one word.
        val roomy = width >= 120
        val (above, word, below) = words()
        fun line(id: Int, text: String, colour: Int, fits: Boolean = roomy) {
            write(id, text, colour)
            show(id, fits && text.isNotEmpty())
        }
        box(R.id.day, 0.95f, 0.20f, middle = -0.40f)
        line(R.id.day, above, soft)
        // As dark as the clock is there.
        views.setColorStateList(R.id.day, "setBackgroundTintList", ColorStateList.valueOf(palette.night.faded(0.3f).over(palette.sky)))
        if (roomy) box(R.id.digits, 0.98f, 0.20f, middle = 0.36f) else box(R.id.digits, 0.98f, 0.34f, middle = 0.42f)
        line(R.id.digits, word, strong, fits = roomy || !bright)
        box(R.id.detail, 0.80f, 0.165f, middle = 0.545f)
        line(R.id.detail, below, soft)

        if (roomy) box(R.id.pill, 1.08f, 0.40f, middle = 0.44f) else box(R.id.pill, 1.30f, 0.56f, middle = 0.42f)
        val around = (0.09f * radius * dp).roundToInt()
        views.setViewPadding(R.id.pill, around, around, around, around)
        turn.put(this)
        button(R.id.flip, turn.onTap, turn.spoken)
    }

    private val strong = WHITE.faded(if (bright) 1f else 0.72f)
    private val soft = WHITE.faded(if (bright) 0.78f else 0.56f)

    /** What stands above the middle, and the two lines below it. */
    private fun words(): Triple<String, String, String> = when {
        ringing != null -> Triple(ringing.removeSuffix(" alarm"), "", "")
        face.begun -> Triple("Next ${face.digits}", "", "")
        // The marks tell mornings from evenings.
        face.on -> Triple("", listOf(face.digits, face.until.removePrefix("to ").substringBefore(' ')).filter { it.isNotEmpty() }.joinToString(" – "), face.day)
        face.why == Why.EMPTY -> Triple("", "Set up", "No alarms yet")
        else -> Triple("", "Off", face.backShort.ifEmpty { "All alarms" })
    }

    /** The phone moves them, so the app can sleep. */
    private fun Sheet.hands(radius: Float) {
        // Android turns each picture around its middle.
        fun hand(what: String, length: Float, width: Float, draw: Picture.(Hands) -> Unit) {
            val (w, h) = (width * radius + 2) to (2 * (length + Hands.RIM) * radius + 2)
            val hands = Hands(w * dp / 2, h * dp / 2, radius * dp, LocalTime.MIDNIGHT)
            views.setIcon(R.id.hands, what, Icon.createWithBitmap(picture(what to radius, w, h) { draw(hands) }))
        }
        hand("setHourHand", Hands.HOUR, 0.085f + 2 * Hands.RIM) { with(it) { hour(palette, light) } }
        hand("setMinuteHand", Hands.MINUTE, 2 * Hands.HUB) { with(it) { minute(palette, light) } }
        // This is not only the usual one. It also has a clock tell the time that is not on a screen yet.
        views.setString(R.id.hands, "setTimeZone", null)
    }

    private companion object {
        /** From two narrow columns to two wide ones. */
        val PREVIEWS = listOf(92f, 102f, 113f, 125f, 138f, 152f, 168f, 186f)
    }
}
