package app.alarmswitch

import android.app.AlarmManager
import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Looper
import app.alarmswitch.core.AlarmSet
import app.alarmswitch.core.Book
import app.alarmswitch.core.Occurrence
import app.alarmswitch.core.Wording
import app.alarmswitch.core.save
import app.alarmswitch.ring.RingService
import app.alarmswitch.update.Updates
import java.time.Clock
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.TimeZone
import org.junit.rules.ExternalResource
import org.robolectric.Robolectric
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ServiceController
import org.robolectric.shadows.ShadowMediaPlayer

val NEW_YORK: ZoneId = ZoneId.of("America/New_York")

/** The set the app was made for: 25 alarms, every five minutes from six to eight, Monday to Friday. */
val MORNING = AlarmSet(id = 0, start = 6 * 60, end = 8 * 60, every = 5, days = Wording.WEEKDAYS)

/** 2026-06-07 is a Sunday. */
fun june(day: Int, hour: Int, minute: Int = 0, second: Int = 0): Instant =
    LocalDateTime.of(2026, 6, day, hour, minute, second).atZone(NEW_YORK).toInstant()

/** A phone with the app on it, whose clock stands still until a test moves it. */
class Night(private val start: Instant) : ExternalResource() {
    lateinit var app: Application
        private set
    private val clock get() = shadowOf(app.getSystemService(AlarmManager::class.java))
    private val notifications get() = app.getSystemService(NotificationManager::class.java)
    private var service: ServiceController<RingService>? = null
    private var starts = 0

    override fun before() {
        app = RuntimeEnvironment.getApplication()
        TimeZone.setDefault(TimeZone.getTimeZone(NEW_YORK))
        ShadowMediaPlayer.setMediaInfoProvider { ShadowMediaPlayer.MediaInfo(5000, 0) }
        at(start)
        // The app keeps one copy of each for as long as it runs. Every test starts them afresh.
        forget(Alarms::class.java)
        forget(Updates::class.java)
    }

    override fun after() {
        service?.destroy()
        Time.clock = Clock.systemUTC()
    }

    private fun forget(kept: Class<*>) = kept.getDeclaredField("instance").apply { isAccessible = true }.set(null, null)

    val alarms: Alarms get() = Alarms.of(app)

    fun at(time: Instant) {
        Time.clock = Clock.fixed(time, NEW_YORK)
    }

    fun with(vararg sets: AlarmSet): Night = apply {
        alarms.change { now, zone -> sets.fold(Book(settings = settings)) { book, set -> book.save(set, now, zone) } }
    }

    /** The moments Android will ring at, as it has them, not as the app thinks it has them. */
    fun rings(): List<Instant> = clock.scheduledAlarms.filter { it.alarmClockInfo != null }
        .map { Instant.ofEpochMilli(it.triggerAtMs) }.sorted()

    /** Lets the next alarm Android holds go off, at its own time, and says when that was. */
    @Suppress("DEPRECATION")
    fun nextRing(): Instant {
        val alarm = clock.scheduledAlarms.filter { it.alarmClockInfo != null }.minBy { it.triggerAtMs }
        val time = Instant.ofEpochMilli(alarm.triggerAtMs)
        at(time)
        clock.scheduledAlarms.remove(alarm)
        alarm.operation!!.deliver()
        return time
    }

    /** Sets the phone's clock. Android then lets every alarm go off that it was moved past. */
    @Suppress("DEPRECATION")
    fun setClock(time: Instant) {
        at(time)
        val passed = clock.scheduledAlarms
            .filter { it.alarmClockInfo != null && it.triggerAtMs <= time.toEpochMilli() }.sortedBy { it.triggerAtMs }
        clock.scheduledAlarms.removeAll(passed.toSet())
        passed.forEach { it.operation!!.deliver() }
        event(Intent.ACTION_TIME_CHANGED)
    }

    private fun PendingIntent.deliver() {
        send()
        settle()
    }

    /** Lets everything that is waiting for its turn happen, and says which alarm is going off afterwards. */
    fun settle(): Occurrence? {
        shadowOf(Looper.getMainLooper()).idle()
        while (true) {
            val intent = shadowOf(app).nextStartedService ?: break
            val running = service ?: Robolectric.buildService(RingService::class.java).create().also { service = it }
            // Android takes a service's old notification away when it puts up another. This stand-in leaves it.
            notifications.cancel(shadowOf(running.get()).lastForegroundNotificationId)
            running.get().onStartCommand(intent, 0, ++starts)
        }
        shadowOf(Looper.getMainLooper()).idle()
        if (service != null && shadowOf(service!!.get()).isStoppedBySelf) {
            service!!.destroy()
            service = null
        }
        return RingService.ringing.value
    }

    /** A tap on the widget or on a notification. */
    fun tap(action: String, fill: Intent.() -> Unit = {}) {
        TapReceiver().onReceive(app, Intent(app, TapReceiver::class.java).setAction(action).apply(fill))
        settle()
    }

    /** Something Android tells every app that wants to know. */
    fun event(action: String) {
        ClockReceiver().onReceive(app, Intent(app as Context, ClockReceiver::class.java).setAction(action))
        settle()
    }

    /** The titles of the notifications on the phone. */
    fun notices(): List<String> = notifications.activeNotifications
        .map { it.notification.extras.getCharSequence(Notification.EXTRA_TITLE).toString() }

    fun clearNotices() = notifications.cancelAll()
}
