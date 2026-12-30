package app.alarmswitch

import android.app.AlarmManager
import android.app.Application
import android.app.ForegroundServiceStartNotAllowedException
import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Outline
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.Rect
import android.graphics.RectF
import android.media.AudioManager
import android.os.HandlerThread
import android.os.Looper
import android.provider.Settings
import android.util.SizeF
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.core.graphics.createBitmap
import app.alarmswitch.core.AlarmSet
import app.alarmswitch.core.Book
import app.alarmswitch.core.Occurrence
import app.alarmswitch.core.Where
import app.alarmswitch.core.Wording
import app.alarmswitch.core.days
import app.alarmswitch.core.scene
import app.alarmswitch.core.lines
import app.alarmswitch.core.save
import app.alarmswitch.ring.RingService
import app.alarmswitch.update.Updates
import app.alarmswitch.widget.Kind
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.TimeZone
import kotlin.math.abs
import kotlin.math.roundToInt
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

/** What somebody would see of a widget in this view. Android cuts off round corners only when it draws on a screen. */
fun ViewGroup.picture(): Bitmap = createBitmap(width, height).also { picture ->
    val canvas = Canvas(picture)
    draw(canvas)
    getChildAt(0)?.takeIf { it.clipToOutline }?.let { widget ->
        val outline = Outline().also { widget.outlineProvider.getOutline(widget, it) }
        val box = Rect().also(outline::getRect)
        canvas.clipOutPath(Path().apply { addRoundRect(RectF(box), outline.radius, outline.radius, Path.Direction.CW) })
        canvas.drawColor(Color.TRANSPARENT, PorterDuff.Mode.CLEAR)
    }
}

/** How many pixels in a thousand look different. */
fun difference(a: Bitmap, b: Bitmap): Float {
    fun Bitmap.all() = IntArray(width * height).also { getPixels(it, 0, width, 0, 0, width, height) }
    val different = a.all().zip(b.all()).count { (p, q) -> listOf(24, 16, 8, 0).any { abs((p ushr it and 255) - (q ushr it and 255)) > 40 } }
    return different * 1000f / (a.width * a.height)
}

/** A phone with the app on it, on which no time passes until a test says so. */
class Night(private val start: Instant) : ExternalResource() {
    lateinit var app: Application
        private set
    private val clock get() = shadowOf(app.getSystemService(AlarmManager::class.java))
    private val notifications get() = app.getSystemService(NotificationManager::class.java)
    private val audio get() = app.getSystemService(AudioManager::class.java)
    private var service: ServiceController<RingService>? = null
    private var starts = 0

    /** Android does not let the app ring at the moment. */
    var refuse = false
    private var running = Duration.ofHours(30)

    override fun before() {
        app = RuntimeEnvironment.getApplication()
        TimeZone.setDefault(TimeZone.getTimeZone(NEW_YORK))
        ShadowMediaPlayer.setMediaInfoProvider { ShadowMediaPlayer.MediaInfo(5000, 0) }
        Time.clock = Clock.fixed(start, NEW_YORK)
        Time.running = { running }
        forget(RingService::class.java, "stoppedAt", Instant.MIN)
        PhoneWidgets.broken = false
        PhoneWidgets.shows = { _, _ -> }
        PhoneFilms.reset()
        PhoneAudio.listens = { service?.let { !shadowOf(it.get()).isForegroundStopped } == true }
        startApp()
    }

    override fun after() {
        destroyService()
        Time.clock = Clock.systemUTC()
        // Each test starts the app once more, and only the last one should notice a crash.
        Thread.setDefaultUncaughtExceptionHandler(null)
    }

    /** The app keeps one copy of each for as long as it runs. This is a fresh start, as every test gets. */
    fun startApp() = listOf(Alarms::class.java, Updates::class.java).forEach { forget(it, "instance", null) }

    private fun forget(where: Class<*>, what: String, value: Any?) =
        where.getDeclaredField(what).apply { isAccessible = true }.set(null, value)

    val alarms: Alarms get() = Alarms.of(app)

    /** Lets time pass until [time]. */
    fun at(time: Instant) {
        running += Duration.between(Time.now(), time)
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
        app.getSystemService(AlarmManager::class.java).cancel(alarm.operation!!)
        alarm.operation!!.deliver()
        return time
    }

    /** Sets the phone's clock. Android then lets every alarm go off that it was moved past. */
    @Suppress("DEPRECATION")
    fun setClock(time: Instant) {
        Time.clock = Clock.fixed(time, NEW_YORK)
        val passed = clock.scheduledAlarms
            .filter { it.alarmClockInfo != null && it.triggerAtMs <= time.toEpochMilli() }.sortedBy { it.triggerAtMs }
        passed.forEach { app.getSystemService(AlarmManager::class.java).cancel(it.operation!!) }
        passed.forEach { it.operation!!.deliver() }
        event(Intent.ACTION_TIME_CHANGED)
    }

    private fun PendingIntent.deliver() {
        send()
        settle()
    }

    /** Lets everything that is waiting for its turn happen, and says which alarm is going off afterwards. */
    fun settle(): Occurrence? {
        val main = shadowOf(Looper.getMainLooper())
        // While something on the screen waits to be drawn, Android holds back everything else.
        main.idleFor(Duration.ofMillis(20))
        endService()
        while (true) {
            val intent = shadowOf(app).nextStartedService ?: break
            val running = service ?: startService()
            shadowOf(running.get()).setThrowInStartForeground(if (refuse) ForegroundServiceStartNotAllowedException("Not now") else null)
            // Android takes a service's old notification away when it puts up another. This stand-in leaves it.
            notifications.cancel(shadowOf(running.get()).lastForegroundNotificationId)
            running.get().onStartCommand(intent, 0, ++starts)
        }
        main.idle()
        if (service != null) ringers().forEach { shadowOf(it.looper).idle() }
        // An alarm that is over is gone after a second.
        if (RingService.ringing.value == null) main.idleFor(Duration.ofSeconds(1))
        endService()
        return RingService.ringing.value
    }

    /** Android takes a service down soon after it has asked for that itself. */
    private fun endService() {
        if (service?.let { shadowOf(it.get()).isStoppedBySelf } != true) return
        destroyService()
    }

    private fun startService(): ServiceController<RingService> {
        others = ringers().toSet()
        return Robolectric.buildService(RingService::class.java).create().also { service = it }
    }

    private fun destroyService() {
        val running = service ?: return
        running.destroy()
        service = null
        // They still have to go quiet, and to put the volume back.
        ringers().forEach { it.join(10_000) }
    }

    /** The threads that make the noise of an alarm. */
    private fun ringers() = Thread.getAllStackTraces().keys.filterIsInstance<HandlerThread>().filter { it.name == "ringer" && it !in others }

    /** Those of a page on which one can listen to the sounds. They end when that is closed. */
    private var others = emptySet<Thread>()

    /** The phone starts again and is up at [time]. Android has forgotten every alarm by then. */
    fun restart(time: Instant) {
        at(time)
        running = Duration.ofSeconds(20)
        val starts = Settings.Global.getInt(app.contentResolver, Settings.Global.BOOT_COUNT, 0)
        Settings.Global.putInt(app.contentResolver, Settings.Global.BOOT_COUNT, starts + 1)
        clock.scheduledAlarms.clear()
        startApp()
        event(Intent.ACTION_LOCKED_BOOT_COMPLETED)
    }

    /** A tap on something the app drew outside its own screens. */
    fun tap(action: String, where: Where = Where.WIDGET) {
        tap(app, action, where).send()
        settle()
    }

    /** A tap on a button of a notification. Returns the screen that it opens, if it opens one. */
    fun press(button: String): Intent? {
        val action = notifications.activeNotifications.flatMap { it.notification.actions.orEmpty().toList() }.first { it.title == button }
        action.actionIntent.send()
        settle()
        return shadowOf(app).nextStartedActivity
    }

    /** What the app has written down for the day of [time], line by line. */
    fun record(time: Instant = Time.now()): List<String> = alarms.diary.events.value.days(NEW_YORK)
        .firstOrNull { it.date == time.atZone(NEW_YORK).toLocalDate() }?.lines(app.wording()).orEmpty()
        .map { "${it.time}  ${it.text}" }

    /** Something Android tells every app that wants to know. */
    fun event(action: String) {
        ClockReceiver().onReceive(app, Intent(app as Context, ClockReceiver::class.java).setAction(action))
        settle()
    }

    /** The phone's own alarm volume, from 1 to 7. */
    var volume: Int
        get() = audio.getStreamVolume(AudioManager.STREAM_ALARM)
        set(value) = PhoneAudio.listens.let { usual ->
            PhoneAudio.listens = { true }
            audio.setStreamVolume(AudioManager.STREAM_ALARM, value, 0)
            PhoneAudio.listens = usual
        }

    /** The titles of the notifications on the phone. */
    fun notices(): List<String> = notifications.activeNotifications.map { it.notification.title }

    fun notice(title: String): Notification? = notifications.activeNotifications.map { it.notification }.firstOrNull { it.title == title }

    private val Notification.title get() = extras.getCharSequence(Notification.EXTRA_TITLE).toString()

    fun clearNotices() = notifications.cancelAll()

    /** A widget as a home screen shows it at [now]. */
    internal fun widget(size: SizeF, now: Instant = Time.now(), ringing: String? = null, kind: Kind = Kind.SWITCH): FrameLayout {
        val scene = alarms.book.value.scene(now, NEW_YORK, app.wording()).copy(ringing = ringing)
        val views = kind.drawing(app, scene, alarms.palette()).draw(size).views
        val density = app.resources.displayMetrics.density
        val screen = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
        val frame = FrameLayout(screen)
        frame.addView(views.apply(screen, frame))
        screen.setContentView(frame, FrameLayout.LayoutParams((size.width * density).roundToInt(), (size.height * density).roundToInt()))
        shadowOf(Looper.getMainLooper()).idle()
        return frame
    }
}
