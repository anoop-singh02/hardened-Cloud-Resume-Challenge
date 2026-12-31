package app.alarmswitch.widget

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.os.Bundle

// Android knows each kind of widget by the name of its class. One that is renamed vanishes from home screens.

/** All alarms on one switch. */
class SwitchWidget : AlarmWidget()

/** The same, large. */
class SunriseWidget : AlarmWidget()

/** The same below a clock. */
class ClockWidget : AlarmWidget()

/** All alarms on the dial of a clock. Until version 1.3 it was a sun. */
class SunWidget : AlarmWidget()

/** Each of the next seven days by itself. */
class WeekWidget : AlarmWidget()

/** All alarms on one small button. */
class ButtonWidget : AlarmWidget()

abstract class AlarmWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) = Widgets.redraw(context, moving = false)

    override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, id: Int, options: Bundle) =
        Widgets.redraw(context, moving = false)
}
