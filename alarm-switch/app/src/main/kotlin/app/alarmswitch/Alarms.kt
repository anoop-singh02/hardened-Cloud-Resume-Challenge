package app.alarmswitch

import android.app.WallpaperManager
import android.content.Context
import android.os.UserManager
import android.provider.Settings
import android.text.format.DateFormat
import app.alarmswitch.core.Book
import app.alarmswitch.core.EARLY
import app.alarmswitch.core.Event
import app.alarmswitch.core.Occurrence
import app.alarmswitch.core.Palette
import app.alarmswitch.core.Stretch
import app.alarmswitch.core.Where
import app.alarmswitch.core.Wording
import app.alarmswitch.core.asksFirst
import app.alarmswitch.core.certainUntil
import app.alarmswitch.core.difference
import app.alarmswitch.core.due
import app.alarmswitch.core.end
import app.alarmswitch.core.guarded
import app.alarmswitch.core.missed
import app.alarmswitch.core.osPlan
import app.alarmswitch.core.recall
import app.alarmswitch.core.silent
import app.alarmswitch.core.switchDay
import app.alarmswitch.core.switchOff
import app.alarmswitch.core.switchOn
import app.alarmswitch.core.tidied
import app.alarmswitch.core.underWay
import app.alarmswitch.core.up
import app.alarmswitch.ring.PhoneSounds
import app.alarmswitch.ring.RingService
import app.alarmswitch.widget.Widgets
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * The alarms, and the only way to change them.
 *
 * [change] saves, tells Android what to ring and redraws the widget and the tile, all before it
 * returns. That is what keeps the switch honest: nothing can ring that it says is off.
 */
class Alarms private constructor(private val app: Context) {
    internal val memory = Memory(app)
    private val store = Store(app)
    internal val scheduler = Scheduler(app)
    private val state = MutableStateFlow(store.load())
    private val background = CoroutineScope(SupervisorJob() + Dispatchers.Default.limitedParallelism(1))

    /** What happened to the alarms over the last weeks. */
    internal val diary = Diary(app) { state.value.recall(memory.lastRang, Time.now(), ZoneId.systemDefault()) }

    val book: StateFlow<Book> = state.asStateFlow()

    private val wallpaperState = MutableStateFlow(memory.wallpaper)

    /** The wallpaper's main colours, as they were last seen. */
    val wallpaper: StateFlow<List<Int>> = wallpaperState.asStateFlow()

    /** [where] somebody asked for this, for the record. */
    @Synchronized
    fun change(where: Where? = Where.APP, edit: Book.(now: Instant, zone: ZoneId) -> Book) {
        val now = Time.now()
        val zone = ZoneId.systemDefault()
        aside("Looking for silent alarms") { noteSilence(now, zone) }
        val before = state.value
        val after = before.edit(now, zone).tidied(now, zone)
        state.value = after
        if (after != before) {
            store.save(after)
            aside("Taking notes") {
                before.difference(after, now, zone, where)?.let(diary::add)
                // What the new alarms would have rung before this moment is not missing.
                memory.watch = memory.watch?.copy(until = now)
            }
        }
        // The clock was set back. What rang after this moment is still to come, and has to ring then.
        if (memory.lastRang?.isAfter(now.plus(EARLY)) == true) memory.lastRang = null
        scheduler.apply(after.osPlan(now, zone, memory.lastRang))
        memory.plannedAt = now

        aside("Correcting a notification") {
            val rest = after.underWay(now, zone)
            if (rest == null) Notices.clearBetween(app) else if (after != before) Notices.correctBetween(app, rest)
        }
        redraw()
    }

    /** For taps inside the app: the screen follows at once, the slower work stays off its thread. */
    fun later(work: Alarms.() -> Unit) {
        background.launch { work() }
    }

    /** Hands everything to Android again. */
    fun sync() = change(null) { _, _ -> this }

    /**
     * The big switch. From shortly before the first alarm of a morning until the last it does not switch off,
     * because a sleepy thumb, or one that means Stop, must not cancel the rest. Only [end] does.
     */
    fun switch(on: Boolean, where: Where? = Where.APP) {
        if (!on) {
            if (RingService.ringing.value != null) return RingService.stop(where)
            if (RingService.justStopped || state.value.guarded(Time.now(), ZoneId.systemDefault()) != null) return redraw()
        }
        change(where) { now, zone -> if (on) switchOn(now, zone) else switchOff(now, zone) }
    }

    /** One day of the week ahead. Like [switch], it leaves the rest of a morning alone. */
    fun switchDay(date: LocalDate, on: Boolean, where: Where?) {
        val asleep = RingService.ringing.value != null || RingService.justStopped
        if (!on && (asleep || state.value.asksFirst(date, Time.now(), ZoneId.systemDefault()))) return redraw()
        change(where) { now, zone -> switchDay(date, on, now, zone) }
    }

    /** Android says the alarm for [at] is due. */
    fun ring(at: Instant) {
        val alarm = due(at)
        if (alarm != null && alarm.at != memory.lastRang) {
            memory.lastRang = alarm.at
            if (!RingService.start(app, alarm)) ringOnceMore(alarm)
        }
        sync()
    }

    /** Android did not let [alarm] ring just now. Once it has woken the app for it again, it will. */
    fun ringOnceMore(alarm: Occurrence) {
        memory.lastRang = null
        scheduler.ringLate(alarm.at)
    }

    fun due(at: Instant): Occurrence? = state.value.due(at, Time.now(), ZoneId.systemDefault())

    /** "I'm up", said at the moment [at]. It is quiet for a while then, and after that an alarm asks whether it is true. */
    fun up(where: Where?, at: Instant = Time.now()) {
        RingService.stop(where)
        change(where) { _, zone -> up(at, zone) }
    }

    /** Nothing more this morning. For when somebody was asked and said yes. */
    fun end(where: Where?) {
        RingService.stop(where)
        change(where) { now, zone -> end(now, zone) }
    }

    /** The phone restarted or its clock was moved, and an alarm may have been due meanwhile. */
    fun catchUp() {
        val now = Time.now()
        val zone = ZoneId.systemDefault()
        val missed = memory.plannedAt?.let { state.value.missed(it, now, zone) }?.takeIf { it.at != memory.lastRang }
        aside("Looking for silent alarms") { noteSilence(now, zone, except = missed?.at) }
        sync()
        if (missed != null) scheduler.ringLate(missed.at)
    }

    /** Writes down which alarms should have rung by now and did not. [except] is one that is about to. */
    @Synchronized
    private fun noteSilence(now: Instant, zone: ZoneId, except: Instant? = null) {
        val starts = Settings.Global.getInt(app.contentResolver, Settings.Global.BOOT_COUNT, 0)
        val new = Watch(now, now - Time.running(), starts, zone)
        val old = memory.watch
        if (old != null && old.starts != new.starts) diary.add(Event(new.startedAt.toEpochMilli(), Event.What.RESTARTED))
        if (old == null || !old.sameClock(new)) {
            memory.watch = new
            return
        }
        memory.watch = new.copy(until = maxOf(old.until, certainUntil(now)))
        val rang = diary.events.value.filter { it.what == Event.What.RANG }.mapTo(HashSet()) { it.first }
        val silent = state.value.silent(old.until, now, zone, rang).filter { it.at != except }
        if (silent.isNotEmpty()) diary.add(Event.of(now, Event.What.SILENT, silent))
    }

    /** Writes down how the app ended before, if there was anything wrong with that. */
    fun noteEndings() = aside("Looking for crashes") {
        val since = memory.endingsSeen ?: Time.now().minus(Duration.ofDays(2))
        val crashes = diary.events.value.filter { it.what == Event.What.CRASHED }
        app.endings(since)
            // This app has already written down most of its crashes, and knows more about them.
            .filterNot { ending -> ending.what == Event.What.CRASHED && crashes.any { ending.at - it.at in 0..60_000 } }
            .forEach(diary::add)
        memory.endingsSeen = Time.now()
    }

    /** Deletes copied sounds that no set uses any more. */
    fun forgetOldSounds() = PhoneSounds.keepOnly(app, state.value.sets.mapTo(HashSet()) { it.sound })

    /** Redraws everything outside the app that shows the alarms. */
    fun redraw() {
        if (!app.getSystemService(UserManager::class.java).isUserUnlocked) return
        aside("Reading the wallpaper") { readWallpaper() }
        Widgets.redraw(app)
        aside("Drawing the tile") { SwitchTile.redraw(app) }
    }

    fun palette(): Palette = Palette.of(state.value.settings.colour, wallpaper.value)

    /** Android hands out a wallpaper's main colours without letting an app see the picture itself. */
    private fun readWallpaper() {
        val found = WallpaperManager.getInstance(app).getWallpaperColors(WallpaperManager.FLAG_SYSTEM) ?: return
        val colours = listOfNotNull(found.primaryColor, found.secondaryColor, found.tertiaryColor).map { it.toArgb() }
        if (colours == wallpaper.value) return
        memory.wallpaper = colours
        wallpaperState.value = colours
    }

    companion object {
        @Volatile private var instance: Alarms? = null

        fun of(context: Context): Alarms = instance ?: synchronized(this) {
            instance ?: Alarms(context.applicationContext).also { instance = it }
        }
    }
}

/** Times and dates the way this phone is set to show them. */
fun Context.wording(): Wording {
    val locale = Locale.getDefault().takeIf { it.language == "en" } ?: Locale.US
    return Wording(
        zone = ZoneId.systemDefault(),
        use24h = DateFormat.is24HourFormat(this),
        datePattern = DateFormat.getBestDateTimePattern(locale, "EEEMMMd"),
    )
}
