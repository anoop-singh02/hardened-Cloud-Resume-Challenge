package app.alarmswitch

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import app.alarmswitch.core.Event
import app.alarmswitch.core.Where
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
                alarms.diary.add(
                    Event(Time.now().toEpochMilli(), Event.What.UPDATED, note = "This is version ${BuildConfig.VERSION_NAME}"),
                )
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
        // A notification from before an update does not say where it was tapped. It still has to work.
        val where = intent.identifier?.let(Where::valueOf)
        when (intent.action) {
            // Each says which way to go, so that tapping a widget twice before it is redrawn does no harm.
            SWITCH_OFF -> alarms.switch(false, where)
            SWITCH_ON -> alarms.switch(true, where)
            KEEP_OFF -> alarms.change(where) { now, _ -> keepOff(now) }
            STOP -> RingService.stop(where)
        }
        if (intent.action == SWITCH_ON || intent.action == LEAVE_OFF) Notices.clearEvening(context)
    }

    companion object {
        const val SWITCH_ON = "app.alarmswitch.SWITCH_ON"
        const val SWITCH_OFF = "app.alarmswitch.SWITCH_OFF"
        const val KEEP_OFF = "app.alarmswitch.KEEP_OFF"
        const val LEAVE_OFF = "app.alarmswitch.LEAVE_OFF"
        const val STOP = "app.alarmswitch.STOP"
    }
}

/** A tap that reaches [TapReceiver] at once, and where it was made. */
internal fun tap(context: Context, action: String, where: Where): PendingIntent = PendingIntent.getBroadcast(
    context, 0,
    Intent(context, TapReceiver::class.java).setAction(action).setIdentifier(where.name)
        .addFlags(Intent.FLAG_RECEIVER_FOREGROUND),
    PendingIntent.FLAG_IMMUTABLE,
)
