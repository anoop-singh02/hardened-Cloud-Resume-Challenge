package app.alarmswitch.widget

import android.app.PendingIntent
import android.content.Context
import android.os.Build.VERSION_CODES.BAKLAVA
import android.util.SizeF
import android.util.TypedValue.COMPLEX_UNIT_DIP
import android.widget.RemoteViews
import androidx.annotation.RequiresApi
import app.alarmswitch.Fade
import app.alarmswitch.Ink
import app.alarmswitch.R
import app.alarmswitch.TapReceiver
import app.alarmswitch.core.DayFace
import app.alarmswitch.core.DayState
import app.alarmswitch.core.Palette
import app.alarmswitch.core.Palette.Companion.WHITE
import app.alarmswitch.core.Scene
import app.alarmswitch.core.Where
import app.alarmswitch.core.faded
import app.alarmswitch.ring.RingActivity
import app.alarmswitch.tap
import app.alarmswitch.window
import java.time.Instant
import kotlin.math.min
import kotlin.math.roundToInt

/** The next seven days as windows. Behind the ones that will ring, the sun comes up. A tap switches one of them. */
internal class WeekDrawing(context: Context, scene: Scene, palette: Palette) : WidgetDrawing(context, scene, palette) {
    val week = scene.week

    override val shown get() = week.map { it.copy(asks = false) }

    @RequiresApi(BAKLAVA)
    override fun film(before: WidgetDrawing, size: SizeF, since: Instant): RemoteViews =
        WeekFilm(context, before as WeekDrawing, this).at(size, since)

    override fun draw(size: SizeF): Sheet = sheet(R.layout.widget_week) {
        views.setImageViewBitmap(R.id.picture, picture(size, size.width, size.height) { box(0f, 0f, size.width * dp, size.height * dp, night(size)) })
        button(android.R.id.background, openApp(context))
        fun edge(dp: Float) = (dp * this@WeekDrawing.dp).roundToInt()
        val room = Room(size)
        views.setViewPadding(R.id.days, edge(8f), edge(room.above), edge(8f), edge(room.above))
        views.removeAllViews(R.id.days)
        for (day in week.take(room.days)) add(R.id.days, sheet(R.layout.widget_day) { window(day, room) })
    }

    /** What there is room for in a widget of this size. In dp. */
    class Room(size: SizeF) {
        // On a phone that lies on its side, a row can be so low that every bit counts.
        private val low = size.height < 65
        val above = if (low) 3f else 10f
        val days = (size.width / 42).toInt().coerceIn(1, 7)

        // One window, and the two words in it. Most of its light is below them.
        val width = (size.width - 16) / days - 5
        val height = size.height - 2 * above
        val day = if (low) 17f else 19f
        val digits = if (low) 20f else 23f
        val top = min(0.145f * height, (height - day - digits) / 2)
        val words = top + day + digits / 2 + 8
    }

    fun night(size: SizeF) = Ink.Blend(0f, 0f, 0f, size.height * dp, Fade(0f to palette.sky, 1f to palette.night))

    private fun Sheet.window(day: DayFace, room: Room) = with(room) {
        views.setInt(R.id.window, "setBackgroundResource", frame(day.state))
        if (day.state == DayState.RINGS) {
            views.setImageViewBitmap(R.id.picture, picture("$width $height", width, height) { window(width * dp, height * dp, words * dp, palette, 1f) })
        }
        val (soft, strong) = when (day.state) {
            DayState.RINGS -> 0.88f to 1f
            DayState.OFF, DayState.NONE -> 0.62f to 0.62f
            DayState.DONE -> 0.5f to 0.5f
        }
        write(R.id.day, day.name, WHITE.faded(soft))
        write(R.id.digits, word(day), WHITE.faded(strong))
        views.setViewLayoutHeight(R.id.day, this.day, COMPLEX_UNIT_DIP)
        views.setViewLayoutHeight(R.id.digits, digits, COMPLEX_UNIT_DIP)
        views.setViewPadding(R.id.words, 0, (top * dp).roundToInt(), 0, 0)
        views.setCharSequence(R.id.flip, "setStateDescription", if (day.on) "On" else "Off")
        button(R.id.flip, onTap(day), day.spoken)
    }

    /** What a window looks like without any light in it. */
    fun frame(state: DayState): Int = if (state == DayState.NONE) R.drawable.window_empty else R.drawable.window_off

    private fun word(day: DayFace) = when (day.state) {
        DayState.RINGS -> day.digits
        DayState.OFF -> "Off"
        DayState.NONE -> if (day.digits.isEmpty()) "–" else "+"
        DayState.DONE -> "Done"
    }

    private fun onTap(day: DayFace): PendingIntent = when {
        day.asks -> RingActivity.ask(context, Where.WIDGET)
        // Nothing is left to be switched today.
        day.digits.isEmpty() || day.state == DayState.DONE -> openApp(context)
        else -> tap(context, if (day.on) TapReceiver.DAY_OFF else TapReceiver.DAY_ON, Where.WIDGET, day.date)
    }
}
