package app.alarmswitch.widget

import android.app.PendingIntent
import android.content.Context
import android.os.Build.VERSION_CODES.BAKLAVA
import android.util.SizeF
import android.util.TypedValue.COMPLEX_UNIT_DIP
import android.widget.RemoteViews
import androidx.annotation.RequiresApi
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
import kotlin.math.roundToInt

/** The next seven days as windows. The ones that are lit will ring, and a tap switches one of them. */
internal class WeekDrawing(context: Context, scene: Scene, palette: Palette) : WidgetDrawing(context, scene, palette) {
    val week = scene.week

    override val shown get() = week

    @RequiresApi(BAKLAVA)
    override fun film(before: WidgetDrawing, size: SizeF, since: Instant): RemoteViews =
        WeekFilm(context, before as WeekDrawing, this).at(size, since)

    override fun draw(size: SizeF): Sheet = sheet(R.layout.widget_week) {
        ground(android.R.id.background, palette.off)
        button(android.R.id.background, openApp(context))
        val density = context.resources.displayMetrics.density
        fun edge(dp: Int) = (dp * density).roundToInt()
        // On a phone that lies on its side, a row can be so low that every bit counts.
        val low = size.height < 65
        val above = edge(if (low) 3 else 10)
        views.setViewPadding(R.id.days, edge(8), above, edge(8), above)
        views.removeAllViews(R.id.days)
        for (day in week.take((size.width / 42).toInt().coerceAtLeast(1))) add(R.id.days, sheet(R.layout.widget_day) { window(day, low) })
    }

    override fun preview(): RemoteViews = draw(Kind.WEEK.usualSize).views

    private fun Sheet.window(day: DayFace, low: Boolean) {
        val colours = colours(day)
        views.setInt(R.id.window, "setBackgroundResource", if (day.state == DayState.NONE) R.drawable.window_empty else R.drawable.pill)
        ground(R.id.window, colours.ground)
        write(R.id.day, day.name, colours.name)
        write(R.id.digits, word(day), colours.word)
        if (low) {
            views.setViewLayoutHeight(R.id.day, 17f, COMPLEX_UNIT_DIP)
            views.setViewLayoutHeight(R.id.digits, 20f, COMPLEX_UNIT_DIP)
        }
        views.setCharSequence(R.id.flip, "setStateDescription", if (day.on) "On" else "Off")
        button(R.id.flip, onTap(day), day.spoken)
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
