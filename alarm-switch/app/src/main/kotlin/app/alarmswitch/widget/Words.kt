package app.alarmswitch.widget

import androidx.compose.remote.creation.dsl.RcFloat
import androidx.compose.remote.creation.dsl.minus
import androidx.compose.remote.creation.dsl.plus
import androidx.compose.remote.creation.dsl.times
import app.alarmswitch.R

// How words move. They are drawn as outlines, because a film does not know the phone's own font.

/** Draws [word] below its place until [share] is 1. */
internal fun Film.rising(word: Still.Word, share: RcFloat) = canvas.save {
    translate(0f.rf, (1f - share) * (word.size * 0.6f + 5 * dp))
    drawPath(path(word.outline))
}

/** The words that stay slide to their new place, the old ones leave, and the new ones rise. */
internal fun Film.text(before: Still, after: Still, id: Int) = with(canvas) {
    val each = if (id == R.id.digits) Still.LETTER else Still.WORD
    val old = before.words(id, each)
    val new = after.words(id, each)
    val stay = common(old, new)
    val ink = after.colour(id)
    val leaving = old - stay.map { it.first }.toSet()
    if (leaving.isNotEmpty()) {
        val leave = ease(0f, 0.22f, Ease.BOTH)
        colour(before.colour(id), 1f - leave)
        save {
            translate(0f.rf, leave * (-leaving.first().size * 0.5f))
            leaving.forEach { drawPath(path(it.outline)) }
        }
    }
    for ((a, b) in stay) {
        colour(ink)
        if (a.left == b.left && a.baseline == b.baseline) { drawPath(path(b.outline)); continue }
        val way = 1f - spring(0.05f, 0.55f, 0.08f)
        save {
            translate(way * (a.left - b.left), way * (a.baseline - b.baseline))
            drawPath(path(b.outline))
        }
    }
    (new - stay.map { it.second }.toSet()).forEachIndexed { i, word ->
        val at = 0.12f + i * 0.045f
        colour(ink, part(at, 0.16f))
        rising(word, spring(at, 0.55f, 0.14f))
    }
}

/** The words that are in both, in the same order. */
private fun common(old: List<Still.Word>, new: List<Still.Word>): List<Pair<Still.Word, Still.Word>> {
    fun same(i: Int, j: Int) = old[i].text == new[j].text && old[i].size == new[j].size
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

/** This colour with [share] of its strength. */
internal fun Int.faded(share: Float): Int = (this and 0xFFFFFF) or (((this ushr 24) * share + 0.5f).toInt() shl 24)
