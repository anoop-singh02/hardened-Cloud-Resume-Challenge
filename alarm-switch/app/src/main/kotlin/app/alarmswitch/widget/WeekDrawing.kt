package app.alarmswitch.widget

import android.app.PendingIntent
import android.content.Context
import android.content.res.ColorStateList
import android.util.SizeF
import android.widget.RemoteViews
import app.alarmswitch.R
import app.alarmswitch.TapReceiver
import app.alarmswitch.core.DayFace
import app.alarmswitch.core.DayState
import app.alarmswitch.core.Palette
import app.alarmswitch.core.Scene
import app.alarmswitch.core.Where
import app.alarmswitch.ring.RingActivity
import app.alarmswitch.tap
import java.time.Instant

/** The next seven days as windows. The ones that are lit will ring, and a tap switches one of them. */
internal class WeekDrawing(context: Context, scene: Scene, palette: Palette) : WidgetDrawing(context, scene, palette) {
    val week = scene.week

    override val shown get() = week

    override fun film(before: WidgetDrawing, size: SizeF, since: Instant): ByteArray =
        WeekFilm(context, before as WeekDrawing, this).at(size, since)

    override fun draw(size: SizeF, film: ByteArray?): RemoteViews = sheet(R.layout.widget_week, film) {
        views.setColorStateList(android.R.id.background, "setBackgroundTintList", ColorStateList.valueOf(palette.off))
        views.setOnClickPendingIntent(android.R.id.background, openApp(context))
        views.removeAllViews(R.id.days)
        for (day in week.take((size.width / 42).toInt().coerceAtLeast(1))) {
            views.addView(R.id.days, sheet(R.layout.widget_day, film) { window(day) })
        }
    }

    private fun Sheet.window(day: DayFace) {
        val colours = colours(day)
        views.setInt(R.id.window, "setBackgroundResource", if (day.state == DayState.NONE) R.drawable.window_empty else R.drawable.pill)
        ground(R.id.window, colours.ground)
        write(R.id.day, day.name, colours.name)
        write(R.id.digits, word(day), colours.word)
        views.setOnClickPendingIntent(R.id.flip, onTap(day))
        views.setContentDescription(R.id.flip, day.spoken)
        views.setCharSequence(R.id.flip, "setStateDescription", if (day.on) "On" else "Off")
    }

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

    class Colours(val ground: Int, val name: Int, val word: Int)

    private fun colours(day: DayFace) = when (day.state) {
        DayState.RINGS -> Colours(palette.lit, palette.inkSoft, palette.ink)
        DayState.OFF -> Colours(palette.offStep, palette.moonSoft, palette.moonSoft)
        DayState.NONE -> Colours(palette.offTrack, palette.moonSoft, palette.moonSoft)
        DayState.DONE -> Colours(palette.offStep, palette.offDim, palette.offDim)
    }
}
