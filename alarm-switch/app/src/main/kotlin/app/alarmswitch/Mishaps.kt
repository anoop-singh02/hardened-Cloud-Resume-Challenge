package app.alarmswitch

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import android.util.Log
import app.alarmswitch.core.Event
import java.time.Instant

// What went wrong with the app itself. The record has to say so, because nobody else can look into
// the phone of somebody who overslept.

/**
 * Does something that is not the alarm itself, such as drawing or taking notes. If it goes wrong, the
 * alarm goes on, and so do the ones after it: Android no longer wakes an app that keeps crashing.
 */
internal inline fun Alarms.aside(what: String, work: () -> Unit) {
    try {
        work()
    } catch (e: Exception) {
        Log.e(TAG, "$what failed", e)
        failed(what, e)
    }
}

/** Once an hour is enough to know. */
internal fun Alarms.failed(what: String, problem: Throwable) {
    val now = Time.now().toEpochMilli()
    val note = "$what: ${problem.inShort()}"
    if (diary.events.value.none { it.note == note && now - it.at < 3_600_000 }) diary.add(Event(now, Event.What.FAILED, note = note))
}

/** Writes down a crash while there is still time. */
internal fun Alarms.crashed(problem: Throwable) = diary.add(Event(Time.now().toEpochMilli(), Event.What.CRASHED, note = problem.inShort()))

/** What it was, and where in this app. */
private fun Throwable.inShort(): String {
    val first = generateSequence(this) { it.cause }.last()
    val place = first.stackTrace.firstOrNull { it.className.startsWith("app.alarmswitch") } ?: first.stackTrace.firstOrNull()
    return "$first at $place"
}

/**
 * How the app has ended since [since], as far as Android remembers and unless it was only making room.
 * A crash or a forced stop can silence the alarms after it.
 */
internal fun Context.endings(since: Instant): List<Event> =
    getSystemService(ActivityManager::class.java).getHistoricalProcessExitReasons(null, 0, 0)
        .filter { it.timestamp > since.toEpochMilli() }
        .mapNotNull { ending ->
            val description = ending.description.orEmpty()
            val what = when (ending.reason) {
                ApplicationExitInfo.REASON_CRASH, ApplicationExitInfo.REASON_CRASH_NATIVE,
                ApplicationExitInfo.REASON_ANR, ApplicationExitInfo.REASON_INITIALIZATION_FAILURE -> Event.What.CRASHED
                ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE -> Event.What.ENDED
                // Swiping the app off the list of recent ones counts as this too, but does no harm.
                ApplicationExitInfo.REASON_USER_REQUESTED -> Event.What.ENDED.takeUnless { "remove task" in description }
                else -> null
            }
            what?.let { Event(ending.timestamp, it, note = "Android says: ${description.ifEmpty { "reason ${ending.reason}" }}") }
        }
