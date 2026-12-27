package app.alarmswitch

import android.app.Application
import app.alarmswitch.ring.AlarmVolume
import app.alarmswitch.update.UpdateJob

class SwitchApp : Application() {
    override fun onCreate() {
        super.onCreate()
        Notices.createChannels(this)
        // Still set only if the app was cut off in the middle of an alarm.
        AlarmVolume.restore(this)
        UpdateJob.schedule(this)
    }
}
