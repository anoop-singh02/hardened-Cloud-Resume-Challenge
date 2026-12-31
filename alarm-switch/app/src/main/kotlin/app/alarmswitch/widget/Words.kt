package app.alarmswitch.widget

import androidx.compose.remote.creation.dsl.RcFloat
import androidx.compose.remote.creation.dsl.minus
import androidx.compose.remote.creation.dsl.plus
import androidx.compose.remote.creation.dsl.times
import app.alarmswitch.R
import kotlin.math.abs

// How words move. They are drawn as outlines, because a film does not know the phone's own font.

/** What a view says, with this [strength] of the colour it has there. */
internal fun Film.words(still: Still, id: Int, strength: RcFloat? = null) {
    for (word in still.words(id)) fill(word.outline, still.colour(id), strength)
}

/**
 * The words that stay slide to their new place, the old ones leave, and the new ones rise. With [turn], which
 * runs from 0 to 1, the ones that stay take on the strength of their new colour. The pieces that move are
 * words or, in a time that is large, its digits.
 */
internal fun Film.text(before: Still, after: Still, id: Int, turn: RcFloat, each: Regex = if (id == R.id.digits) Still.LETTER else Still.WORD) = with(canvas) {
    val old = before.words(id, each)
    val new = after.words(id, each)
    val stay = common(old, new)
    val (was, now) = before.colour(id) to after.colour(id)
    val leaving = old - stay.map { it.first }.toSet()
    if (leaving.isNotEmpty()) {
        val leave = ease(0f, 0.22f, Ease.BOTH)
        save {
            translate(0f.rf, leave * (-leaving.first().size * 0.5f))
            leaving.forEach { fill(it.outline, was, 1f - leave) }
        }
    }
    for ((a, b) in stay) {
        // They are all white, only some more than others.
        val strength = if (was == now) null else turn.scaled((now.strength - was.strength) / now.strength, was.strength / now.strength)
        if (a.left == b.left && a.baseline == b.baseline) { fill(b.outline, now, strength); continue }
        val way = 1f - spring(0.05f, 0.55f, 0.08f)
        save {
            translate(way * (a.left - b.left), way * (a.baseline - b.baseline))
            fill(b.outline, now, strength)
        }
    }
    (new - stay.map { it.second }.toSet()).forEachIndexed { i, word ->
        val at = 0.12f + i * 0.045f
        save {
            translate(0f.rf, (1f - spring(at, 0.55f, 0.14f)) * (word.size * 0.6f + 5 * dp))
            fill(word.outline, now, part(at, 0.16f))
        }
    }
}

private val Int.strength get() = (this ushr 24) / 255f

/** The words that are in both, in the same order. One that would have to go far does not count: all alone, it would look lost. */
private fun common(old: List<Still.Word>, new: List<Still.Word>): List<Pair<Still.Word, Still.Word>> {
    fun same(i: Int, j: Int) = old[i].text == new[j].text && old[i].size == new[j].size && abs(old[i].left - new[j].left) < 3 * new[j].size
    val longest = Array(old.size + 1) { IntArray(new.size + 1) }
    for (i in old.indices.reversed()) for (j in new.indices.reversed()) {
        longest[i][j] = if (same(i, j)) 1 + longest[i + 1][j + 1] else maxOf(longest[i + 1][j], longest[i][j + 1])
    }
    return buildList {
        var i = 0
        var j = 0
        while (i < old.size && j < new.size) when {
            same(i, j) -> add(old[i++] to new[j++])
            longest[i + 1][j] >= longest[i][j + 1] -> i++
            else -> j++
        }
    }
}
