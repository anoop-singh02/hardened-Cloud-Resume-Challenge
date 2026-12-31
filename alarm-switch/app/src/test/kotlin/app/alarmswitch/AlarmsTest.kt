package app.alarmswitch

import android.app.Activity
import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.app.Notification
import android.content.Intent
import android.graphics.Color
import android.os.Looper
import android.os.Process
import android.view.ViewGroup
import android.view.WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
import app.alarmswitch.core.AlarmSet
import app.alarmswitch.core.OffMeans
import app.alarmswitch.core.Where
import app.alarmswitch.core.finish
import app.alarmswitch.core.lastMorning
import app.alarmswitch.ring.RingActivity
import app.alarmswitch.ring.RingService
import app.alarmswitch.ui.MainActivity
import app.alarmswitch.widget.picture
import java.io.File
import java.time.DayOfWeek
import java.time.Duration
import java.time.LocalDate
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowActivityManager

/** What Android is told to ring, and what happens when it does. */
@RunWith(RobolectricTestRunner::class)
class AlarmsTest {
    @get:Rule val night = Night(june(7, 21, 10))

    private fun flip(on: Boolean) = night.tap(if (on) TapReceiver.SWITCH_ON else TapReceiver.SWITCH_OFF)

    private val Notification.text get() = extras.getCharSequence(Notification.EXTRA_TEXT).toString()

    /** For what the app does on another thread. */
    private fun waitUntil(isTrue: () -> Boolean) {
        val end = System.nanoTime() + 5_000_000_000
        while (!isTrue() && System.nanoTime() < end) Thread.sleep(10)
        assertTrue(isTrue())
        night.settle()
    }

    @Test
    fun `Android is given the next sixty alarms`() {
        night.with(MORNING)
        assertEquals(60, night.rings().size)
        assertEquals(listOf(june(8, 6), june(8, 6, 5), june(8, 6, 10)), night.rings().take(3))
    }

    @Test
    fun `flipping the widget off takes away tomorrow and nothing else`() {
        night.with(MORNING)
        flip(false)
        assertEquals(june(9, 6), night.rings().first())
        flip(true)
        assertEquals(june(8, 6), night.rings().first())
    }

    @Test
    fun `a stale widget flipped twice does no harm`() {
        night.with(MORNING)
        flip(false)
        flip(false)
        assertEquals(june(9, 6), night.rings().first())
    }

    @Test
    fun `off can mean off until switched on`() {
        night.with(MORNING)
        night.alarms.change { _, _ -> copy(settings = settings.copy(offMeans = OffMeans.UNTIL_SWITCHED_ON)) }
        flip(false)
        assertEquals(emptyList(), night.rings())
        flip(true)
        assertEquals(june(8, 6), night.rings().first())
    }

    @Test
    fun `a whole morning rings alarm by alarm, each louder than the one before`() {
        night.with(MORNING)
        var last = 0
        repeat(25) { number ->
            assertEquals(june(8, 6).plus(Duration.ofMinutes(5L * number)), night.nextRing())
            val ringing = night.settle()!!
            assertTrue(ringing.slot.loudness > last)
            last = ringing.slot.loudness
        }
        assertEquals(100, last)
        night.tap(TapReceiver.STOP)
        assertEquals(june(9, 6), night.rings().first())
    }

    @Test
    fun `stopping one alarm leaves the rest`() {
        night.with(MORNING)
        night.nextRing()
        night.tap(TapReceiver.STOP)
        assertNull(RingService.ringing.value)
        assertEquals(june(8, 6, 5), night.rings().first())
        assertEquals(listOf("Next alarm at 6:05 AM"), night.notices())
    }

    @Test
    fun `whoever is up ends this morning and never touches the next`() {
        night.with(MORNING)
        night.nextRing()
        night.nextRing()
        night.alarms.end(Where.ALARM_SCREEN)
        night.settle()
        assertNull(RingService.ringing.value)
        assertEquals(june(9, 6), night.rings().first())
        assertEquals(emptyList(), night.notices())
        // Once it is over, or long before the next one, the same does nothing.
        night.alarms.end(Where.ALARM_SCREEN)
        assertEquals(june(9, 6), night.rings().first())
    }

    // On 28 December 2026 the first alarm was stopped, and the 24 after it stayed silent.

    @Test
    fun `however often the switch is touched after Stop, the other alarms stay on`() {
        night.with(MORNING)
        night.nextRing()
        night.tap(TapReceiver.STOP)
        repeat(3) {
            flip(false)
            assertEquals(june(8, 6, 5), night.rings().first())
            night.at(Time.now().plusSeconds(30))
        }
    }

    @Test
    fun `flipping the switch while an alarm rings only stops that alarm`() {
        night.with(MORNING)
        night.nextRing()
        flip(false)
        assertNull(RingService.ringing.value)
        assertEquals(june(8, 6, 5), night.rings().first())
    }

    @Test
    fun `a second tap after the last alarm leaves tomorrow on, a later one means it`() {
        night.with(MORNING)
        repeat(25) { night.nextRing() }
        night.tap(TapReceiver.STOP)
        night.at(june(8, 8, 0, 2))
        flip(false)
        assertEquals(june(9, 6), night.rings().first())
        night.at(june(8, 8, 1))
        flip(false)
        assertEquals(june(10, 6), night.rings().first())
    }

    @Test
    fun `however often the tile is tapped, the other alarms stay on`() {
        night.with(MORNING)
        night.nextRing()
        val tile = Robolectric.buildService(SwitchTile::class.java).create().get()
        tile.onClick()
        night.settle()
        assertNull(RingService.ringing.value)
        tile.onClick()
        assertEquals(june(8, 6, 5), night.rings().first())
        assertNull(shadowOf(night.app).nextStartedActivity)
        // Too late to be meant for Stop. It asks, on the alarm screen.
        night.at(june(8, 6, 1))
        tile.onClick()
        assertTrue(shadowOf(night.app).nextStartedActivity.filterEquals(RingActivity.ask(night.app, Where.TILE).let { shadowOf(it).savedIntent }))
        assertEquals(june(8, 6, 5), night.rings().first())
    }

    @Test
    fun `three hours every day, with one alarm left out, ring to the end whatever is touched`() {
        night.with(AlarmSet(id = 0, start = 6 * 60, end = 9 * 60, every = 5, days = DayOfWeek.entries.toSet(), leftOut = setOf(8 * 60)))
        fun today() = tap(night.app, TapReceiver.DAY_OFF, Where.WIDGET, LocalDate.ofInstant(Time.now(), NEW_YORK)).send().also { night.settle() }
        val ways = listOf(
            { night.tap(TapReceiver.STOP) },
            { repeat(3) { night.tap(TapReceiver.STOP) } },
            { repeat(3) { flip(false) } },
            { repeat(3) { today() } },
            { repeat(3) { flip(false); today(); night.at(Time.now().plusSeconds(20)) } },
            { },
        )
        for (day in 8..14) {
            val expected = (0..36).map { june(day, 6).plusSeconds(300L * it) } - june(day, 8)
            val rang = expected.indices.map { i ->
                night.nextRing().also {
                    // From the last alarm on, the switch means the next day.
                    if (i == expected.lastIndex) night.tap(TapReceiver.STOP) else ways[if (day == 14) i % ways.size else day - 8]()
                }
            }
            assertEquals(expected, rang)
            assertEquals("36 alarms rang, 6:00 to 9:00 AM.", night.alarms.diary.events.value.lastMorning(night.app.wording(), NEW_YORK)?.text)
        }

        // Only this ends a morning early, and only that one.
        repeat(4) { night.nextRing() }
        night.alarms.end(Where.ALARM_SCREEN)
        night.settle()
        assertEquals(june(16, 6), night.rings().first())
    }

    @Test
    fun `I'm up in a notification makes it quiet, and the one after that asks`() {
        night.with(MORNING)
        night.nextRing()
        val saying = RingActivity.ask(night.app, Where.NOTIFICATION).let { shadowOf(it).savedIntent }
        assertTrue(night.press("I'm up")!!.filterEquals(saying))
        night.press("Stop")
        assertEquals(listOf("Next alarm at 6:05 AM"), night.notices())
        assertEquals(june(8, 6, 5), night.rings().first())

        // This is what that screen does as soon as it opens.
        val screen = Robolectric.buildActivity(RingActivity::class.java, night.press("I'm up")).setup()
        waitUntil { night.rings().first() == june(8, 6, 10) }
        assertEquals(listOf("Next alarm at 6:10 AM"), night.notices())
        assertEquals("It asks if you're really up", night.notice("Next alarm at 6:10 AM")!!.text)
        assertEquals(emptyList(), night.notice("Next alarm at 6:10 AM")!!.actions.orEmpty().toList())
        // The phone was turned, or Android had to make room. That is not said once more.
        screen.recreate()
        night.at(june(8, 6, 4))
        assertEquals(june(8, 6, 10), night.rings().first())
        screen.pause().stop().destroy()

        night.nextRing()
        assertEquals(listOf("Are you up?"), night.notices())
        assertEquals("Next one at 6:15 AM, 22 left", night.notice("Are you up?")!!.text)
        assertTrue(night.press("I'm up")!!.filterEquals(saying))
        assertEquals(june(8, 6, 15), night.rings().first())
        night.press("Not yet")
        assertNull(RingService.ringing.value)
        assertEquals(listOf("Next alarm at 6:15 AM"), night.notices())
        assertEquals(june(8, 6, 15), night.rings().first())
    }

    @Test
    fun `the last alarm of a morning rings even after I'm up, and has nothing to ask`() {
        night.with(MORNING)
        repeat(24) { night.nextRing() }
        night.alarms.up(Where.NOTIFICATION)
        night.settle()
        assertEquals("It is the last one", night.notice("Next alarm at 8:00 AM")!!.text)
        assertEquals(june(8, 8), night.nextRing())
        assertEquals(listOf("8:00 AM alarm"), night.notices())
        night.press("Stop")
        assertEquals(june(9, 6), night.rings().first())
        assertEquals("25 alarms rang, 6:00 to 8:00 AM.", night.alarms.diary.events.value.lastMorning(night.app.wording(), NEW_YORK)?.text)
    }

    @Test
    fun `the phone starts again while it is quiet, and the alarm that asks still comes`() {
        night.with(MORNING)
        night.nextRing()
        night.alarms.up(Where.ALARM_SCREEN)
        night.settle()
        night.restart(june(8, 6, 7))
        assertEquals(june(8, 6, 10), night.nextRing())
        assertEquals(listOf("Are you up?"), night.notices())
        assertFalse(night.record().any { "did not ring" in it })
    }

    @Test
    fun `the record says what rang, how it ended and who switched off the rest`() {
        night.with(MORNING)
        night.nextRing()
        night.at(june(8, 6, 0, 43))
        night.tap(TapReceiver.STOP, Where.NOTIFICATION)
        night.nextRing()
        night.nextRing()
        night.at(june(8, 6, 10, 20))
        night.alarms.end(Where.ALARM_SCREEN)
        night.settle()
        assertEquals(
            listOf(
                "6:00 AM  Rang for 43 s, stopped in the notification.",
                "6:05 AM  Rang until the next one, nobody stopped it.",
                "6:10 AM  Rang for 20 s, stopped on the alarm screen.",
                "6:10:20 AM  22 alarms switched off on the alarm screen: 6:15 to 8:00 AM.",
            ),
            night.record(),
        )
        // It is still there when the app starts anew.
        night.startApp()
        assertEquals(4, night.record().size)
    }

    @Test
    fun `alarms that Android never delivered are written down`() {
        night.with(MORNING)
        night.nextRing()
        night.tap(TapReceiver.STOP)
        night.at(june(8, 6, 12))
        night.alarms.sync()
        night.alarms.sync()
        assertEquals("6:12:00 AM  2 alarms did not ring: 6:05 to 6:10 AM.", night.record().last())
    }

    @Test
    fun `alarms the clock was moved past are not missing`() {
        night.with(MORNING)
        night.setClock(june(8, 9))
        night.alarms.sync()
        assertEquals(emptyList(), night.record())
    }

    @Test
    fun `a phone that was off all morning says so`() {
        night.with(MORNING)
        night.restart(june(8, 9))
        assertEquals(listOf("8:59:40 AM  The phone restarted.", "9:00:00 AM  25 alarms did not ring: 6:00 to 8:00 AM."), night.record())
    }

    @Test
    fun `the first start after version 1 0 finds what that remembered`() {
        night.with(MORNING)
        night.nextRing()
        night.at(june(8, 6, 0, 45))
        night.alarms.change { now, zone -> finish(now, zone) }
        // Version 1.0 left no record behind.
        File(night.app.earlyStorage().filesDir, "record.json").delete()
        night.startApp()
        night.at(june(8, 19))
        night.event(Intent.ACTION_MY_PACKAGE_REPLACED)
        assertEquals(
            listOf(
                "6:00 AM  Rang. Version 1.0 remembered only the last one that rang.",
                "6:00:45 AM  24 alarms switched off: 6:05 to 8:00 AM.",
                "7:00:00 PM  The app updated itself. This is version ${BuildConfig.VERSION_NAME}.",
            ),
            night.record(),
        )
    }

    @Test
    fun `how the app ended before is in the record, if anything was wrong with that`() {
        val android = shadowOf(night.app.getSystemService(ActivityManager::class.java))
        fun ended(minute: Int, reason: Int, description: String) = android.addApplicationExitInfo(
            ShadowActivityManager.ApplicationExitInfoBuilder.newBuilder().setPackageUid(Process.myUid()).setReason(reason)
                .setTimestamp(june(8, 6, minute).toEpochMilli()).setDescription(description).build(),
        )
        night.with(MORNING)
        night.nextRing()
        ended(1, ApplicationExitInfo.REASON_CRASH, "crash")
        ended(2, ApplicationExitInfo.REASON_LOW_MEMORY, "making room")
        ended(3, ApplicationExitInfo.REASON_USER_REQUESTED, "remove task")
        ended(4, ApplicationExitInfo.REASON_USER_REQUESTED, "stop it")
        night.at(june(8, 9))
        night.alarms.memory.endingsSeen = null
        repeat(2) { night.alarms.noteEndings() }
        assertEquals(
            listOf("6:00 AM  Rang.", "6:01:00 AM  The app crashed. Android says: crash.", "6:04:00 AM  The app was stopped. Android says: stop it."),
            night.record(),
        )
    }

    @Test
    fun `a crash is written down with its reason, and only once`() {
        val thread = Thread { error("Out of ink") }
        thread.start()
        thread.join()
        val android = shadowOf(night.app.getSystemService(ActivityManager::class.java))
        android.addApplicationExitInfo(
            ShadowActivityManager.ApplicationExitInfoBuilder.newBuilder().setPackageUid(Process.myUid())
                .setReason(ApplicationExitInfo.REASON_CRASH).setTimestamp(Time.now().toEpochMilli() + 300).build(),
        )
        night.alarms.memory.endingsSeen = null
        night.at(june(7, 21, 11))
        night.alarms.noteEndings()
        val line = night.record().single()
        assertTrue("9:10:00 PM  The app crashed. java.lang.IllegalStateException: Out of ink at app.alarmswitch.AlarmsTest" in line, line)
    }

    @Test
    fun `an alarm rings even if the widget cannot be drawn`() {
        night.with(MORNING)
        PhoneWidgets.broken = true
        assertEquals(june(8, 6), night.nextRing())
        assertEquals(june(8, 6), RingService.ringing.value?.at)
        night.tap(TapReceiver.STOP)
        assertEquals(june(8, 6, 5), night.nextRing())
        val failures = night.record().filter { "failed" in it }
        assertEquals(listOf("6:00:00 AM  Something in the app failed. Drawing the widgets: java.lang.IllegalStateException: No paper"), failures.map { it.substringBefore(" at ") })
    }

    @Test
    fun `an alarm is loud wherever the phone's own volume was, and that comes back after it`() {
        night.with(MORNING)
        night.volume = 3
        repeat(5) {
            night.nextRing()
            assertEquals(7, night.volume)
            night.tap(TapReceiver.STOP)
            assertEquals(3, night.volume)
        }
    }

    /** Android ignores what the app does to the volume meanwhile, and does not say so. */
    private fun unheard(work: () -> Unit) {
        val usual = PhoneAudio.listens
        PhoneAudio.listens = { false }
        work()
        PhoneAudio.listens = usual
    }

    @Test
    fun `if the volume cannot go back after an alarm, it does after the next one`() {
        night.with(MORNING)
        night.volume = 3
        night.nextRing()
        unheard { night.tap(TapReceiver.STOP) }
        assertEquals(7, night.volume)
        night.nextRing()
        night.tap(TapReceiver.STOP)
        assertEquals(3, night.volume)
    }

    @Test
    fun `if the volume cannot go back after an alarm, it does when the app is opened`() {
        night.with(MORNING)
        night.volume = 3
        night.nextRing()
        unheard { night.tap(TapReceiver.STOP) }
        PhoneAudio.listens = { true }
        Robolectric.buildActivity(MainActivity::class.java).setup().use {
            repeat(500) { if (night.volume != 3) Thread.sleep(10) }
        }
        assertEquals(3, night.volume)
    }

    @Test
    fun `whoever moves the volume between two alarms gets that one back`() {
        night.with(MORNING)
        night.volume = 3
        night.nextRing()
        unheard { night.tap(TapReceiver.STOP) }
        night.volume = 5
        night.nextRing()
        assertEquals(7, night.volume)
        night.tap(TapReceiver.STOP)
        assertEquals(5, night.volume)
    }

    @Test
    fun `if Android keeps the volume down at first, the alarm turns it up as soon as it can`() {
        night.with(MORNING)
        night.volume = 3
        unheard { night.nextRing() }
        assertEquals(3, night.volume)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(2))
        night.settle()
        assertEquals(7, night.volume)
    }

    @Test
    fun `a stopped alarm says so for a second, and has no screen left that could light up the phone`() {
        night.with(MORNING)
        night.nextRing()
        val screen = { night.notice("6:00 AM alarm")?.fullScreenIntent }
        assertNotNull(screen())
        RingService.stop(Where.WIDGET)
        assertNull(screen())
        assertEquals("Stopped", night.notice("6:00 AM alarm")!!.extras.getCharSequence(Notification.EXTRA_TEXT))
        night.settle()
        assertEquals(listOf("Next alarm at 6:05 AM"), night.notices())
    }

    /** How much light a screen gives off, as a share of what it would if all of it were white. */
    private fun light(screen: Activity): Double {
        val picture = (screen.window.decorView as ViewGroup).picture()
        val dots = IntArray(picture.width * picture.height)
        picture.getPixels(dots, 0, picture.width, 0, 0, picture.width, picture.height)
        return dots.map { Color.luminance(it).toDouble() }.average()
    }

    // On 29 December 2026 every alarm rang, but the screen was too bright for somebody just awake.

    @Test
    fun `however loud it gets, the alarm screen stays dark and leaves the brightness to the phone`() {
        night.with(MORNING)
        repeat(25) { night.nextRing() }
        Robolectric.buildActivity(RingActivity::class.java).setup().use {
            repeat(3) {
                shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMinutes(1))
                night.settle()
            }
            val light = light(it.get())
            assertTrue(light in 0.02..0.1, "It gives off $light")
            assertEquals(BRIGHTNESS_OVERRIDE_NONE, it.get().window.attributes.screenBrightness)
        }
    }

    @Test
    fun `an alarm that begins while another takes its leave rings on`() {
        night.with(MORNING)
        night.nextRing()
        RingService.stop(Where.WIDGET)
        assertEquals(june(8, 6, 5), night.nextRing())
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(5))
        assertEquals(june(8, 6, 5), night.settle()?.at)
        assertEquals(listOf("6:05 AM alarm"), night.notices())
    }

    @Test
    fun `an alarm that Android does not let ring is tried again until it does`() {
        night.with(MORNING)
        night.refuse = true
        assertEquals(june(8, 6), night.nextRing())
        assertNull(RingService.ringing.value)
        assertEquals(june(8, 6, 0, 2), night.nextRing())
        assertNull(RingService.ringing.value)
        night.refuse = false
        assertEquals(june(8, 6, 0, 4), night.nextRing())
        assertEquals(june(8, 6), RingService.ringing.value?.at)
        night.tap(TapReceiver.STOP)
        assertEquals(june(8, 6, 5), night.nextRing())
        assertEquals("6:00 AM  Rang for 1 s, stopped on the widget.", night.record().first())
    }

    @Test
    fun `an alarm switched off a moment before it goes off stays silent`() {
        night.with(MORNING)
        val late = night.rings().first()
        night.alarms.switch(false)
        night.at(late)
        night.alarms.ring(late)
        assertNull(night.settle())
    }

    @Test
    fun `after a restart the alarms are set again`() {
        night.with(MORNING)
        night.restart(june(8, 3))
        assertEquals(june(8, 6), night.rings().first())
        assertNull(night.settle())
        assertEquals(listOf("2:59:40 AM  The phone restarted."), night.record())
    }

    @Test
    fun `an alarm that fell due while the phone restarted rings when it is back`() {
        night.with(MORNING)
        night.at(june(8, 5, 58))
        night.alarms.sync()
        night.restart(june(8, 6, 2))
        assertEquals(june(8, 6, 2, 2), night.nextRing())
        assertEquals(june(8, 6), night.settle()!!.at)
        assertEquals(listOf("6:01:40 AM  The phone restarted.", "6:00 AM  Rang 2 min 2 s late."), night.record())
    }

    @Test
    fun `moving the clock past the morning rings nothing, and tomorrow is as it was`() {
        night.with(MORNING)
        night.setClock(june(8, 9))
        assertNull(RingService.ringing.value)
        assertEquals(june(9, 6), night.nextRing())
        assertEquals(june(9, 6), night.settle()?.at)
    }

    @Test
    fun `an alarm the clock was moved just past rings once`() {
        night.with(MORNING)
        night.setClock(june(8, 6, 3))
        assertEquals(june(8, 6), night.settle()?.at)
        night.tap(TapReceiver.STOP)
        assertEquals(june(8, 6, 5), night.nextRing())
    }

    @Test
    fun `an alarm tried out by moving the clock still rings at its real time`() {
        night.with(MORNING)
        night.setClock(june(8, 6))
        assertEquals(june(8, 6), night.settle()?.at)
        night.tap(TapReceiver.STOP)
        night.setClock(june(7, 21, 30))
        assertNull(RingService.ringing.value)
        assertEquals(june(8, 6), night.nextRing())
        assertEquals(june(8, 6), night.settle()?.at)
    }

    @Test
    fun `after an update the alarms are still set, and it says what is new`() {
        night.with(MORNING)
        night.event(Intent.ACTION_MY_PACKAGE_REPLACED)
        assertEquals(june(8, 6), night.rings().first())
        assertEquals(listOf("Updated to ${BuildConfig.VERSION_NAME}"), night.notices())
    }

    @Test
    fun `alarms switched off hours ago are mentioned in the evening`() {
        night.with(MORNING)
        night.at(june(8, 9))
        night.alarms.switch(false)
        night.at(june(8, 21))
        night.event(ClockReceiver.EVENING)
        assertEquals(listOf("Tomorrow's alarms are off"), night.notices())
        night.tap(TapReceiver.SWITCH_ON)
        assertEquals(june(9, 6), night.rings().first())
        assertEquals(emptyList(), night.notices())
    }

    @Test
    fun `an alarm that rings once is over after it`() {
        night.with(AlarmSet(id = 0, start = 7 * 60, end = 7 * 60))
        assertEquals(listOf(june(8, 7)), night.rings())
        night.nextRing()
        night.tap(TapReceiver.STOP)
        assertEquals(emptyList(), night.rings())
    }
}
