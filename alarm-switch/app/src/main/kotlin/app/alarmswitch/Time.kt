package app.alarmswitch

import java.time.Clock
import java.time.Instant

/** What time it is, asked in one place so that a test can live through a week in a second. */
internal object Time {
    var clock: Clock = Clock.systemUTC()

    fun now(): Instant = clock.instant()
}
