package app.folio.reader

import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.readium.r2.shared.util.tokenizer.Tokenizer

class ReadAheadTest {
    private val never = { false }

    @Test fun theNextSentenceCarriesOnIntoTheNextParagraph() {
        val order = SentenceOrder()
        order.note(listOf("One.", "Two."))
        assertEquals("Two.", order.after("One."))
        assertNull(order.after("Two."))
        order.note(listOf("Three."))
        assertEquals("Three.", order.after("Two."))
        assertNull(order.after("Not in the book."))
    }

    @Test fun aRepeatedSentenceFindsItsOwnPlace() {
        val order = SentenceOrder()
        order.note(listOf("Yes.", "He nodded.", "Yes.", "She left."))
        assertEquals("He nodded.", order.after("Yes."))
        assertEquals("Yes.", order.after("He nodded."))
        assertEquals("She left.", order.after("Yes."))
    }

    @Test fun sentencesWithNothingToSayAreSkipped() {
        val order = SentenceOrder()
        order.note(listOf("The end.", "* * *", "Chapter 2"))
        assertEquals("Chapter 2", order.after("The end."))
    }

    @Test fun aLongBookForgetsItsStartAndKeepsItsPlace() {
        val order = SentenceOrder()
        repeat(1200) { i ->
            order.note(listOf("Sentence $i."))
            if (i > 0) assertEquals("Sentence $i.", order.after("Sentence ${i - 1}."))
        }
        assertNull(order.after("Sentence 0."))
    }

    @Test fun splittingIsUnchangedAndNoted() {
        val order = SentenceOrder()
        val halves = object : Tokenizer<String, IntRange> {
            override fun tokenize(data: String) = listOf(0..3, 5..8)
        }
        assertEquals(listOf(0..3, 5..8), order.noting(halves).tokenize("One. Two."))
        assertEquals("Two.", order.after("One."))
    }

    @Test fun aPreparedOrRepeatedSentenceIsMadeOnce() {
        val made = Collections.synchronizedList(mutableListOf<String>())
        val ahead = SoundAhead { text, _ -> made += text; floatArrayOf(text.length.toFloat()) }
        ahead.prepare("Next.", 1f)
        assertArrayEquals(floatArrayOf(5f), ahead.sound("Next.", 1f, never), 0f)
        ahead.sound("Next.", 1f, never)
        assertEquals(listOf("Next."), made.toList())
        ahead.sound("Next.", 1.5f, never) // another speed is another sound
        assertEquals(2, made.size)
        ahead.close {}
    }

    @Test fun aSkippedSentenceIsNotWaitedForOrMade() {
        val release = CountDownLatch(1)
        val made = Collections.synchronizedList(mutableListOf<String>())
        val ahead = SoundAhead { text, _ ->
            if (text == "Slow.") release.await(5, TimeUnit.SECONDS)
            made += text
            floatArrayOf(1f)
        }
        ahead.prepare("Slow.", 1f)
        var asked = 0
        assertNull(ahead.sound("Skipped.", 1f, cancelled = { asked++ > 0 }))
        release.countDown()
        ahead.sound("Wanted.", 1f, never)
        assertEquals(listOf("Slow.", "Wanted."), made.toList())
        ahead.close {}
    }

    @Test fun aFailedSentenceSaysSoAndIsTriedAgain() {
        var tries = 0
        val ahead = SoundAhead { _, _ -> if (tries++ == 0) error("no sound") else floatArrayOf(1f) }
        assertThrows(IllegalStateException::class.java) { ahead.sound("A.", 1f, never) }
        assertArrayEquals(floatArrayOf(1f), ahead.sound("A.", 1f, never), 0f)
        ahead.close {}
    }

    @Test fun closingWaitsForTheSentenceBeingMade() {
        val events = Collections.synchronizedList(mutableListOf<String>())
        val started = CountDownLatch(1)
        val closed = CountDownLatch(1)
        val ahead = SoundAhead { _, _ -> started.countDown(); Thread.sleep(50); events += "made"; floatArrayOf() }
        ahead.prepare("A.", 1f)
        started.await(5, TimeUnit.SECONDS)
        ahead.close { events += "freed"; closed.countDown() }
        assertTrue(closed.await(5, TimeUnit.SECONDS))
        assertEquals(listOf("made", "freed"), events.toList())
    }
}
