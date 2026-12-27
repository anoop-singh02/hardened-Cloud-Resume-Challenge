package app.alarmswitch.ring

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import app.alarmswitch.Alarms
import app.alarmswitch.Notices
import app.alarmswitch.Time
import app.alarmswitch.core.Occurrence
import app.alarmswitch.core.restAfter
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Runs while an alarm is going off, from its first sound until it is stopped or gives up. */
class RingService : Service() {
    private lateinit var ringer: Ringer
    private var startId = 0
    private val giveUp = Runnable { end(answered = false) }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        running = this
        ringer = Ringer(this) { loudness.value = it }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        this.startId = startId
        val alarms = Alarms.of(this)
        val alarm = intent?.let { alarms.due(Instant.ofEpochMilli(it.getLongExtra(AT, 0))) }
        val shown = alarm ?: now.value
        val rest = shown?.let { alarms.book.value.restAfter(it, ZoneId.systemDefault()) }

        // Android wants a notification even if the alarm was switched off a moment ago. The number
        // alternates because only a new notification brings up the alarm screen.
        startForeground(
            if (startId % 2 == 0) EVEN_ID else ODD_ID,
            Notices.ringing(this, shown, rest),
            ServiceInfo.FOREGROUND_SERVICE_TYPE_SYSTEM_EXEMPTED,
        )
        if (alarm != null) ring(alarm) else if (shown == null) leave()
        return START_REDELIVER_INTENT
    }

    private fun ring(alarm: Occurrence) {
        now.value = alarm
        Notices.clearBetween(this)
        ringer.play(alarm.set.sound, alarm.slot.loudness, alarm.set.fadeInSeconds, alarm.set.vibrate)
        main.removeCallbacks(giveUp)
        main.postDelayed(giveUp, Duration.ofMinutes(alarm.set.ringMinutes.toLong()).toMillis())
        Alarms.of(this).redraw()
    }

    private fun end(answered: Boolean) {
        val alarm = now.value ?: return
        now.value = null
        main.removeCallbacks(giveUp)
        ringer.stop()

        val alarms = Alarms.of(this)
        val rest = alarms.book.value.restAfter(alarm, ZoneId.systemDefault())?.after(Time.now())
        if (rest != null) Notices.between(this, rest) else if (!answered) Notices.unanswered(this, alarm)
        alarms.redraw()
        leave()
    }

    /** With [startId], Android keeps the service if the next alarm has already asked for it. */
    private fun leave() {
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf(startId)
    }

    override fun onDestroy() {
        main.removeCallbacks(giveUp)
        ringer.release()
        now.value = null
        running = null
        awake?.release()
        awake = null
        super.onDestroy()
    }

    companion object {
        private const val AT = "at"
        private const val EVEN_ID = 100
        private const val ODD_ID = 101

        private val main = Handler(Looper.getMainLooper())
        private val now = MutableStateFlow<Occurrence?>(null)
        private val loudness = MutableStateFlow(0f)
        private var running: RingService? = null
        private var awake: PowerManager.WakeLock? = null

        /** The alarm going off at this moment. */
        val ringing: StateFlow<Occurrence?> = now.asStateFlow()

        /** How loud it is so far, from 0 to 100. */
        val level: StateFlow<Float> = loudness.asStateFlow()

        fun start(context: Context, alarm: Occurrence) {
            // Without this the phone may fall asleep again between here and the first sound.
            val lock = awake ?: context.getSystemService(PowerManager::class.java)
                .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "alarmswitch:ringing")
                .apply { setReferenceCounted(false) }
                .also { awake = it }
            lock.acquire(Duration.ofMinutes(alarm.set.ringMinutes + 1L).toMillis())
            context.startForegroundService(
                Intent(context, RingService::class.java).putExtra(AT, alarm.at.toEpochMilli()),
            )
        }

        /** Stops the alarm that is ringing, if any. The ones after it still ring. */
        fun stop() {
            main.post { running?.end(answered = true) }
        }

        fun nudge(by: Int) {
            running?.ringer?.nudge(by)
        }
    }
}
