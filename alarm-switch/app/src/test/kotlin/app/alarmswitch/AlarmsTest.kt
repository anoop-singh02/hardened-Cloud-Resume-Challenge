package app.alarmswitch

import android.content.Intent
import android.widget.RemoteViews
import app.alarmswitch.core.AlarmSet
import app.alarmswitch.core.OffMeans
import app.alarmswitch.ring.RingService
import java.time.Duration
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** What Android is told to ring, and what happens when it does. */
@RunWith(RobolectricTestRunner::class)
class AlarmsTest {
    @get:Rule val night = Night(june(7, 21, 10))

    private fun flip(on: Boolean) = night.tap(TapReceiver.SWITCH) { putExtra(RemoteViews.EXTRA_CHECKED, on) }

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
    fun `I'm up ends this morning and never touches the next`() {
        night.with(MORNING)
        night.nextRing()
        night.nextRing()
        night.tap(TapReceiver.FINISH)
        assertNull(RingService.ringing.value)
        assertEquals(june(9, 6), night.rings().first())
        assertEquals(emptyList(), night.notices())
    }

    @Test
    fun `switching off while an alarm rings silences it and spares tomorrow`() {
        night.with(MORNING)
        night.nextRing()
        flip(false)
        assertNull(RingService.ringing.value)
        assertEquals(june(9, 6), night.rings().first())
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
        night.event(Intent.ACTION_LOCKED_BOOT_COMPLETED)
        assertEquals(june(8, 6), night.rings().first())
        assertNull(night.settle())
    }

    @Test
    fun `an alarm that fell due while the phone restarted rings when it is back`() {
        night.with(MORNING)
        night.at(june(8, 5, 58))
        night.alarms.sync()
        night.at(june(8, 6, 2))
        night.event(Intent.ACTION_LOCKED_BOOT_COMPLETED)
        assertEquals(june(8, 6, 2, 2), night.nextRing())
        assertEquals(june(8, 6), night.settle()!!.at)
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
