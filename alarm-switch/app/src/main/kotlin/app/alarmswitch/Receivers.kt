package app.alarmswitch

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.Uri
import app.alarmswitch.core.Event
import app.alarmswitch.core.Where
import app.alarmswitch.core.keepOff
import app.alarmswitch.ring.RingService
import app.alarmswitch.widget.Widgets
import java.time.Instant
import java.time.LocalDate

/** Woken by Android: an alarm is due, the phone restarted, its clock was changed or the app was updated. */
class ClockReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val alarms = Alarms.of(context)
        when (intent.action) {
            RING -> alarms.ring(Instant.ofEpochMilli(intent.getLongExtra(AT, 0)))
            SETTLE -> Widgets.redraw(context, moving = false)
            EVENING -> {
                Notices.evening(context, alarms.book.value)
                alarms.sync()
            }
            // Android forgets every alarm when it restarts.
            Intent.ACTION_LOCKED_BOOT_COMPLETED, Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_TIME_CHANGED -> alarms.catchUp()
            Intent.ACTION_MY_PACKAGE_REPLACED -> {
                alarms.sync()
                alarms.diary.add(
                    Event(Time.now().toEpochMilli(), Event.What.UPDATED, note = "This is version ${BuildConfig.VERSION_NAME}"),
                )
                Notices.updated(context)
                Widgets.advertise(context)
                // It takes a moment to find out, and the first tap should not have to wait for that.
                alarms.aside("Playing films to nobody") { Widgets.canMove(context) }
            }
            else -> alarms.sync()
        }
    }

    companion object {
        const val RING = "app.alarmswitch.RING"
        const val REFRESH = "app.alarmswitch.REFRESH"
        const val EVENING = "app.alarmswitch.EVENING"
        const val SETTLE = "app.alarmswitch.SETTLE"

        /** The moment the alarm was set for, which can be earlier than now after a restart. */
        const val AT = "at"
    }
}

/** Taps on the widget and on notifications. */
class TapReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val alarms = Alarms.of(context)
        // A notification from before an update does not say where it was tapped. It still has to work.
        val where = intent.identifier?.let(Where::valueOf)
        when (intent.action) {
            // Each says which way to go, so that tapping a widget twice before it is redrawn does no harm.
            SWITCH_OFF -> alarms.switch(false, where)
            SWITCH_ON -> alarms.switch(true, where)
            KEEP_OFF -> alarms.change(where) { now, _ -> keepOff(now) }
            DAY_ON, DAY_OFF -> {
                val day = LocalDate.ofEpochDay(intent.data!!.schemeSpecificPart.toLong())
                alarms.switchDay(day, intent.action == DAY_ON, where)
            }
            STOP -> RingService.stop(where)
        }
        if (intent.action == SWITCH_ON || intent.action == LEAVE_OFF) Notices.clearEvening(context)
    }

    companion object {
        const val SWITCH_ON = "app.alarmswitch.SWITCH_ON"
        const val SWITCH_OFF = "app.alarmswitch.SWITCH_OFF"
        const val KEEP_OFF = "app.alarmswitch.KEEP_OFF"
        const val DAY_ON = "app.alarmswitch.DAY_ON"
        const val DAY_OFF = "app.alarmswitch.DAY_OFF"
        const val LEAVE_OFF = "app.alarmswitch.LEAVE_OFF"
        const val STOP = "app.alarmswitch.STOP"
    }
}

/** A tap that reaches [TapReceiver] at once, where it was made and, if it was on one day, on which. */
internal fun tap(context: Context, action: String, where: Where, day: LocalDate? = null): PendingIntent = PendingIntent.getBroadcast(
    context, 0,
    Intent(context, TapReceiver::class.java).setAction(action).setIdentifier(where.name)
        .setData(day?.let { Uri.fromParts("day", "${it.toEpochDay()}", null) })
        .addFlags(Intent.FLAG_RECEIVER_FOREGROUND),
    PendingIntent.FLAG_IMMUTABLE,
)
