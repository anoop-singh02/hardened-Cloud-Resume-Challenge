package app.alarmswitch.ring

import android.app.ForegroundServiceStartNotAllowedException
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.util.Log
import app.alarmswitch.Alarms
import app.alarmswitch.Notices
import app.alarmswitch.TAG
import app.alarmswitch.Time
import app.alarmswitch.aside
import app.alarmswitch.core.Event
import app.alarmswitch.core.Occurrence
import app.alarmswitch.core.Where
import app.alarmswitch.core.restAfter
import app.alarmswitch.ui.problems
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

    /** The number alternates, because only a new notification brings up the alarm screen. */
    private val noticeId get() = if (startId % 2 == 0) EVEN_ID else ODD_ID
    private val giveUp = Runnable { end(Event.What.UNANSWERED) }
    private val leave = Runnable {
        stopForeground(STOP_FOREGROUND_REMOVE)
        // Android keeps the service if another alarm has already asked for it.
        stopSelf(startId)
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        running = this
        ringer = Ringer(this) { loudness.value = it }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        this.startId = startId
        main.removeCallbacks(leave)
        val alarms = Alarms.of(this)
        val alarm = intent?.let { alarms.due(Instant.ofEpochMilli(it.getLongExtra(AT, 0))) }
        val shown = alarm ?: now.value
        val rest = shown?.let { alarms.book.value.restAfter(it, ZoneId.systemDefault()) }

        // Android wants a notification even if the alarm was switched off a moment ago.
        try {
            startForeground(
                noticeId,
                Notices.ringing(this, shown, rest),
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SYSTEM_EXEMPTED,
            )
        } catch (e: ForegroundServiceStartNotAllowedException) {
            // After a crash, Android brings this service back, but not its right to ring.
            Log.w(TAG, "Not allowed to ring any more", e)
            if (alarm != null) alarms.ringOnceMore(alarm)
            stopSelf(startId)
            return START_NOT_STICKY
        }
        if (alarm != null) ring(alarm) else if (shown == null) leave.run()
        return START_REDELIVER_INTENT
    }

    private fun ring(alarm: Occurrence) {
        now.value = alarm
        ringer.play(alarm.set.sound, alarm.slot.loudness, alarm.set.fadeInSeconds, alarm.set.vibrate)
        Notices.clearBetween(this)
        main.removeCallbacks(giveUp)
        main.postDelayed(giveUp, Duration.ofMinutes(alarm.set.ringMinutes.toLong()).toMillis())

        val alarms = Alarms.of(this)
        alarms.aside("Taking notes") {
            alarms.diary.add(Event.of(Time.now(), Event.What.RANG, listOf(alarm), note = problems().joinToString(". ") { it.title }))
        }
        alarms.redraw()
    }

    private fun end(how: Event.What, where: Where? = null) {
        val alarm = now.value ?: return
        val at = Time.now()
        if (how == Event.What.STOPPED) stoppedAt = at
        now.value = null
        main.removeCallbacks(giveUp)
        ringer.stop()

        val alarms = Alarms.of(this)
        alarms.aside("Saying that it is over") {
            Notices.over(this, noticeId, alarm, if (how == Event.What.STOPPED) "Stopped" else "Nobody stopped it")
        }
        alarms.aside("Taking notes") { alarms.diary.add(Event.of(at, how, listOf(alarm), where, ringer.trouble)) }
        alarms.aside("Saying when the next one rings") {
            val rest = alarms.book.value.restAfter(alarm, ZoneId.systemDefault())?.after(at)
            if (rest != null) Notices.between(this, rest) else if (how == Event.What.UNANSWERED) Notices.unanswered(this, alarm)
        }
        alarms.redraw()
        // Until then, Android lets the app put the phone's own alarm volume back.
        main.postDelayed(leave, PARTING)
    }

    override fun onDestroy() {
        main.removeCallbacks(giveUp)
        main.removeCallbacks(leave)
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
        private const val SECOND_THOUGHT = 3L
        private const val PARTING = 1000L

        private val main = Handler(Looper.getMainLooper())
        private val now = MutableStateFlow<Occurrence?>(null)
        private val loudness = MutableStateFlow(0f)
        private var running: RingService? = null
        private var awake: PowerManager.WakeLock? = null
        private var stoppedAt = Instant.MIN

        /** The alarm going off at this moment. */
        val ringing: StateFlow<Occurrence?> = now.asStateFlow()

        /** How loud it is so far, from 0 to 100. */
        val level: StateFlow<Float> = loudness.asStateFlow()

        /** False if Android does not allow it at this moment. */
        fun start(context: Context, alarm: Occurrence): Boolean {
            // Without this the phone may fall asleep again between here and the first sound.
            val lock = awake ?: context.getSystemService(PowerManager::class.java)
                .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "alarmswitch:ringing")
                .apply { setReferenceCounted(false) }
                .also { awake = it }
            lock.acquire(Duration.ofMinutes(alarm.set.ringMinutes + 1L).toMillis())
            return try {
                context.startForegroundService(
                    Intent(context, RingService::class.java).putExtra(AT, alarm.at.toEpochMilli()),
                )
                true
            } catch (e: ForegroundServiceStartNotAllowedException) {
                Log.w(TAG, "Not allowed to ring", e)
                false
            }
        }

        /** Whether one was stopped so recently that another tap is probably still meant for it. */
        val justStopped: Boolean get() = Time.now() in stoppedAt..stoppedAt.plusSeconds(SECOND_THOUGHT)

        /** Stops the alarm that is ringing, if any. The ones after it still ring. */
        fun stop(where: Where?) {
            val stop = Runnable { running?.end(Event.What.STOPPED, where) }
            if (main.looper.isCurrentThread) stop.run() else main.post(stop)
        }

        fun nudge(by: Int) {
            running?.ringer?.nudge(by)
        }
    }
}
