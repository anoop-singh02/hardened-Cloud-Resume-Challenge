package app.alarmswitch

import android.os.SystemClock
import java.time.Clock
import java.time.Duration
import java.time.Instant

/** What time it is, asked in one place so that a test can live through a week in a second. */
internal object Time {
    var clock: Clock = Clock.systemUTC()

    /** How long the phone has been running. This goes on evenly, even if somebody moves the clock. */
    var running: () -> Duration = { Duration.ofMillis(SystemClock.elapsedRealtime()) }

    fun now(): Instant = clock.instant()
}
