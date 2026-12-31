package app.alarmswitch

import android.app.AlarmManager
import android.app.AlarmManager.AlarmClockInfo
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import app.alarmswitch.core.ALARMS_AHEAD
import app.alarmswitch.core.OsPlan
import app.alarmswitch.ui.MainActivity
import java.time.Instant

/** Tells Android when to wake the app. */
internal class Scheduler(private val app: Context) {
    private val clock = app.getSystemService(AlarmManager::class.java)
    private val open = PendingIntent.getActivity(
        app, 0, Intent(app, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE,
    )

    fun apply(plan: OsPlan) {
        for (slot in 0 until ALARMS_AHEAD) {
            val alarm = plan.rings.getOrNull(slot)
            if (alarm != null) ring(slot, alarm.at, alarm.at) else cancel(ClockReceiver.RING, slot)
        }

        // Does not wake a sleeping phone: nobody is looking at the widget then.
        clock.setExact(AlarmManager.RTC, plan.refreshAt.toEpochMilli(), wake(ClockReceiver.REFRESH))

        val evening = plan.eveningCheckAt
        if (evening == null) {
            cancel(ClockReceiver.EVENING)
        } else {
            clock.setExactAndAllowWhileIdle(
                AlarmManager.RTC_WAKEUP, evening.toEpochMilli(), wake(ClockReceiver.EVENING),
            )
        }
    }

    /**
     * Rings the alarm for [at], which was missed, in a moment. Going through Android's alarm
     * clock, instead of ringing right here, gives it the same rights as an alarm on time.
     */
    fun ringLate(at: Instant) = ring(LATE_SLOT, at, Time.now().plusSeconds(2))

    /** Has the widgets stand still again in a few seconds, even if the app has ended by then. */
    fun settleWidgets() = clock.setExact(AlarmManager.ELAPSED_REALTIME, SystemClock.elapsedRealtime() + 5_000, wake(ClockReceiver.SETTLE))

    fun widgetsHaveSettled() = cancel(ClockReceiver.SETTLE)

    /** An "alarm clock" alarm is the only kind Android never delays to save battery. */
    private fun ring(slot: Int, at: Instant, wakeAt: Instant) {
        clock.setAlarmClock(AlarmClockInfo(wakeAt.toEpochMilli(), open), wake(ClockReceiver.RING, slot, at))
    }

    private fun wake(action: String, slot: Int = 0, at: Instant? = null): PendingIntent =
        PendingIntent.getBroadcast(
            app, slot, intent(action).putExtra(ClockReceiver.AT, at?.toEpochMilli() ?: 0),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

    private fun cancel(action: String, slot: Int = 0) {
        val pending = PendingIntent.getBroadcast(
            app, slot, intent(action), PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE,
        ) ?: return
        clock.cancel(pending)
        pending.cancel()
    }

    private fun intent(action: String) = Intent(app, ClockReceiver::class.java).setAction(action)

    private companion object {
        const val LATE_SLOT = ALARMS_AHEAD
    }
}
