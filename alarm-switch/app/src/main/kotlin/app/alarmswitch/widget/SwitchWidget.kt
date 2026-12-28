package app.alarmswitch.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.util.SizeF
import app.alarmswitch.Alarms
import app.alarmswitch.Time
import app.alarmswitch.core.face
import app.alarmswitch.ring.RingService
import app.alarmswitch.wording
import java.time.ZoneId

/** The switch on the home screen. */
class SwitchWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) = redraw(context)

    override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, id: Int, options: Bundle) =
        redraw(context)

    companion object {
        fun redraw(context: Context) {
            val manager = AppWidgetManager.getInstance(context) ?: return
            val ids = ids(context, manager)
            if (ids.isEmpty()) return

            val alarms = Alarms.of(context)
            val book = alarms.book.value
            val words = context.wording()
            val drawing = WidgetDrawing(
                context = context,
                face = book.face(Time.now(), ZoneId.systemDefault(), words),
                palette = alarms.palette(),
                ringing = RingService.ringing.value?.let { "${words.clock(it.at)} alarm" },
            )
            ids.forEach { manager.updateAppWidget(it, drawing.at(manager.sizes(it))) }
        }

        fun isPlaced(context: Context): Boolean =
            AppWidgetManager.getInstance(context)?.let { ids(context, it).isNotEmpty() } ?: false

        /** Asks the home screen to add the widget. False if this home screen cannot be asked. */
        fun offer(context: Context): Boolean {
            val manager = AppWidgetManager.getInstance(context) ?: return false
            if (!manager.isRequestPinAppWidgetSupported) return false
            // Called once it is placed, to draw it straight away.
            val placed = PendingIntent.getBroadcast(
                context, 0,
                Intent(context, SwitchWidget::class.java).setAction(AppWidgetManager.ACTION_APPWIDGET_UPDATE),
                PendingIntent.FLAG_IMMUTABLE,
            )
            return manager.requestPinAppWidget(name(context), null, placed)
        }

        private fun ids(context: Context, manager: AppWidgetManager) = manager.getAppWidgetIds(name(context))

        private fun name(context: Context) = ComponentName(context, SwitchWidget::class.java)

        /** Every size the home screen may show this widget at, such as upright and on its side. */
        private fun AppWidgetManager.sizes(id: Int): List<SizeF> {
            val sizes = getAppWidgetOptions(id)
                .getParcelableArrayList(AppWidgetManager.OPTION_APPWIDGET_SIZES, SizeF::class.java)
            return sizes?.filter { it.width > 0 && it.height > 0 }?.distinct()?.takeIf { it.isNotEmpty() }
                ?: listOf(SizeF(360f, 96f))
        }
    }
}
