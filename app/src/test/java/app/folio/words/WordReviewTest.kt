package app.folio.words

import app.folio.data.user.SavedWord
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Test

class WordReviewTest {
    private val day = TimeUnit.DAYS.toMillis(1)
    private val word = SavedWord(word = "lugubrious", definition = "Mournful", partOfSpeech = "adjective", bookId = 1, bookTitle = "Bleak House", createdAt = 0)

    @Test fun knowingAWordMovesItUpAndPushesItBack() {
        val next = reviewed(word, knew = true, now = 0)
        assertEquals(1, next.box)
        assertEquals(day, next.dueAt)
        val later = reviewed(next.copy(box = 3), knew = true, now = 0)
        assertEquals(4, later.box)
        assertEquals(16 * day, later.dueAt)
    }

    @Test fun missingAWordSendsItBackToTomorrow() {
        val next = reviewed(word.copy(box = 4), knew = false, now = 10)
        assertEquals(1, next.box)
        assertEquals(10 + day, next.dueAt)
    }

    @Test fun boxStopsAtKnown() {
        assertEquals(SavedWord.MAX_BOX, reviewed(word.copy(box = SavedWord.MAX_BOX), knew = true, now = 0).box)
        assertEquals("Known", stage(word.copy(box = SavedWord.MAX_BOX)))
        assertEquals("New", stage(word))
    }
}
