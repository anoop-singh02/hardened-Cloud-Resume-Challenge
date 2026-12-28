package app.alarmswitch

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import app.alarmswitch.core.keepOff
import app.alarmswitch.ring.RingService
import java.time.Instant

/** Woken by Android: an alarm is due, the phone restarted, its clock was changed or the app was updated. */
class ClockReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val alarms = Alarms.of(context)
        when (intent.action) {
            RING -> alarms.ring(Instant.ofEpochMilli(intent.getLongExtra(AT, 0)))
            EVENING -> {
                Notices.evening(context, alarms.book.value)
                alarms.sync()
            }
            // Android forgets every alarm when it restarts.
            Intent.ACTION_LOCKED_BOOT_COMPLETED, Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_TIME_CHANGED -> alarms.catchUp()
            Intent.ACTION_MY_PACKAGE_REPLACED -> {
                alarms.sync()
                Notices.updated(context)
            }
            else -> alarms.sync()
        }
    }

    companion object {
        const val RING = "app.alarmswitch.RING"
        const val REFRESH = "app.alarmswitch.REFRESH"
        const val EVENING = "app.alarmswitch.EVENING"

        /** The moment the alarm was set for, which can be earlier than now after a restart. */
        const val AT = "at"
    }
}

/** Taps on the widget and on notifications. */
class TapReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val alarms = Alarms.of(context)
        when (intent.action) {
            // The switch says which way it was flipped. Tapping a stale widget twice does no harm.
            SWITCH -> alarms.switch(intent.getBooleanExtra(RemoteViews.EXTRA_CHECKED, true))
            SWITCH_OFF -> alarms.switch(false)
            SWITCH_ON -> alarms.switch(true)
            KEEP_OFF -> alarms.change { now, _ -> keepOff(now) }
            STOP -> RingService.stop()
            FINISH -> alarms.finish()
        }
        if (intent.action == SWITCH_ON || intent.action == LEAVE_OFF) Notices.clearEvening(context)
    }

    companion object {
        const val SWITCH = "app.alarmswitch.SWITCH"
        const val SWITCH_ON = "app.alarmswitch.SWITCH_ON"
        const val SWITCH_OFF = "app.alarmswitch.SWITCH_OFF"
        const val KEEP_OFF = "app.alarmswitch.KEEP_OFF"
        const val LEAVE_OFF = "app.alarmswitch.LEAVE_OFF"
        const val STOP = "app.alarmswitch.STOP"
        const val FINISH = "app.alarmswitch.FINISH"
    }
}
