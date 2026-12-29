package app.alarmswitch

import android.app.Application
import app.alarmswitch.ring.AlarmVolume
import app.alarmswitch.update.UpdateJob

class SwitchApp : Application() {
    override fun onCreate() {
        super.onCreate()
        Notices.createChannels(this)
        val android = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, problem ->
            try {
                Alarms.of(this).crashed(problem)
            } finally {
                android?.uncaughtException(thread, problem)
            }
        }

        val alarms = Alarms.of(this)
        alarms.noteEndings()
        // Still set only if the app was cut off in the middle of an alarm.
        alarms.aside("Putting the alarm volume back") { AlarmVolume.restore(this) }
        alarms.aside("Planning to look for updates") { UpdateJob.schedule(this) }
    }
}
