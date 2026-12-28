package app.alarmswitch.core

import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

/** Writes the book to text and back. Unknown fields are ignored so older versions can read newer files. */
object BookJson {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        coerceInputValues = true
    }

    fun write(book: Book): String = json.encodeToString(Book.serializer(), book)

    /** Null when the text is damaged. */
    fun read(text: String?): Book? {
        if (text.isNullOrBlank()) return null
        return try {
            json.decodeFromString(Book.serializer(), text)
        } catch (_: SerializationException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        } catch (_: java.time.DateTimeException) {
            null
        }
    }
}
