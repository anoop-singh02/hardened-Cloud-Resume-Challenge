package app.alarmswitch.core

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

/** Everything the widgets say. Two that are equal look the same, so nothing has to move between them. */
@Serializable
data class Scene(
    val face: Face,
    val week: List<DayFace>,
    /** "6:05 AM alarm" while that one is going off. */
    val ringing: String? = null,
) {
    /** From the first alarm of a morning to the last. */
    val morning: Boolean get() = ringing != null || face.begun
}

/** One day of the week ahead. */
@Serializable
data class DayFace(
    /** Counted from 1970. */
    val epochDay: Long,
    /** "Mon", or "Today" */
    val name: String,
    val state: DayState,
    /** "6:00", when the first of its alarms rings, or would if a tap switched it on. Empty if none can. */
    val digits: String,
    /** "Monday, 25 alarms from 6:00 AM", for screen readers. */
    val spoken: String,
    /** Whether a tap has to ask first, because it would silence a morning that has begun, or soon will. */
    val asks: Boolean = false,
) {
    val date: LocalDate get() = LocalDate.ofEpochDay(epochDay)
    val on: Boolean get() = state == DayState.RINGS
}

fun Book.scene(now: Instant, zone: ZoneId, words: Wording, ringing: Occurrence? = null): Scene {
    val today = now.atZone(zone).toLocalDate()
    return Scene(
        // No widget says how long it is until the next alarm, and that changes every minute.
        face = face(now, zone, words).copy(wait = ""),
        week = week(now, zone).map { words.face(it, today).copy(asks = asksFirst(it.date, now, zone)) },
        ringing = ringing?.let { "${words.clock(it.at)} alarm" },
    )
}

fun Wording.face(day: DayLook, today: LocalDate): DayFace {
    val first = day.first?.at
    val name = if (day.date == today) "Today" else shortDay(day.date)
    val alarms = when (day.state) {
        DayState.RINGS, DayState.OFF -> "${alarms(day.count)} from ${clock(first!!)}"
        DayState.NONE -> "no alarms"
        DayState.DONE -> "all alarms have gone off"
    }
    return DayFace(
        epochDay = day.date.toEpochDay(),
        name = name,
        state = day.state,
        digits = first?.let(::digits).orEmpty(),
        spoken = "${if (day.date == today) "Today" else fullDay(day.date)}, $alarms",
    )
}

object SceneJson {
    private val json = Json { ignoreUnknownKeys = true }

    fun write(scene: Scene): String = json.encodeToString(Scene.serializer(), scene)

    /** Null when the text is damaged, or was written by a version that says other things. */
    fun read(text: String?): Scene? = try {
        text?.let { json.decodeFromString(Scene.serializer(), it) }
    } catch (_: SerializationException) {
        null
    } catch (_: IllegalArgumentException) {
        null
    }
}
