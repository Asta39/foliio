package app.folio.words

import app.folio.data.user.SavedWord
import java.util.concurrent.TimeUnit

/**
 * Spaced review: a word you knew moves up a box and comes back later; one you didn't goes back
 * to the first box and comes back tomorrow.
 */
fun reviewed(word: SavedWord, knew: Boolean, now: Long): SavedWord {
    val box = if (knew) (word.box + 1).coerceAtMost(SavedWord.MAX_BOX) else 1
    val days = SavedWord.BOX_DAYS[box]
    return word.copy(box = box, dueAt = now + TimeUnit.DAYS.toMillis(days.toLong()))
}

/** "Learning", "Known" or "New", as the Word List labels a word. */
fun stage(word: SavedWord): String = when {
    word.box >= SavedWord.MAX_BOX -> "Known"
    word.box == 0 -> "New"
    else -> "Learning"
}
