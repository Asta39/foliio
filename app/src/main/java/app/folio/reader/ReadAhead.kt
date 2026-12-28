package app.folio.reader

import java.util.concurrent.Callable
import java.util.concurrent.ExecutionException
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import org.readium.r2.shared.util.tokenizer.Tokenizer

/**
 * Remembers the order of a book's sentences as Readium splits them, so the sentence after the one
 * being read can be prepared early. Readium hands a voice one sentence at a time and never says
 * what follows, but it splits each paragraph through this, always a little ahead of the voice.
 *
 * Going back in the book can make an answer wrong. That only costs a sentence prepared for nothing.
 */
internal class SentenceOrder {
    private val sentences = ArrayDeque<String>()
    private var current = -1

    /** Splits text with [split], noting the sentences on the way through. */
    fun noting(split: Tokenizer<String, IntRange>) = object : Tokenizer<String, IntRange> {
        override fun tokenize(data: String): List<IntRange> =
            split.tokenize(data).also { ranges -> note(ranges.map { data.substring(it) }) }
    }

    @Synchronized
    fun note(paragraph: List<String>) {
        // Readium doesn't read out a "sentence" that's only punctuation, such as "* * *".
        sentences += paragraph.filter { text -> text.any(Char::isLetterOrDigit) }
        while (sentences.size > REMEMBERED) {
            sentences.removeFirst()
            current = maxOf(current - 1, -1)
        }
    }

    /** The sentence after [text], if it has been split yet. */
    @Synchronized
    fun after(text: String): String? {
        // From the last place on, so a sentence that comes twice ("Yes.") finds the right one.
        val from = maxOf(current, 0)
        val here = (from until sentences.size).firstOrNull { sentences[it] == text } ?: sentences.indexOf(text)
        if (here < 0) return null
        current = here
        return sentences.getOrNull(here + 1)
    }

    private companion object {
        const val REMEMBERED = 500
    }
}

/**
 * Turns sentences into sound on a thread of its own, keeping the last few. A sentence prepared
 * early plays with no wait, and so does one that was paused and is started again.
 *
 * [sound] and [prepare] belong to one thread, the one that speaks.
 */
internal class SoundAhead(private val make: (text: String, speed: Float) -> FloatArray) {
    private data class Line(val text: String, val speed: Float)

    private val maker: ExecutorService = Executors.newSingleThreadExecutor { Thread(it, "folio-voice-maker") }
    private val lines = LinkedHashMap<Line, Future<FloatArray>>()

    /** Starts making [text]'s sound unless it's already there. */
    fun prepare(text: String, speed: Float) {
        request(Line(text, speed))
    }

    /** [text]'s sound, waiting for it if needed; null if [cancelled] turned true first. */
    fun sound(text: String, speed: Float, cancelled: () -> Boolean): FloatArray? {
        val line = Line(text, speed)
        val making = request(line)
        while (true) {
            if (cancelled()) {
                // Skipped before it was started: don't hold up the sentence wanted now.
                if (!making.isDone && making.cancel(false)) lines.remove(line)
                return null
            }
            try {
                return making.get(20, TimeUnit.MILLISECONDS)
            } catch (_: TimeoutException) {
                // Not ready: look at cancelled again.
            } catch (failure: ExecutionException) {
                lines.remove(line)
                throw failure.cause ?: failure
            }
        }
    }

    private fun request(line: Line): Future<FloatArray> {
        val making = lines.remove(line)?.takeUnless { it.isCancelled } ?: maker.submit(Callable { make(line.text, line.speed) })
        lines[line] = making // last in, so it's the last to be dropped
        while (lines.size > KEPT) lines.remove(lines.keys.first())?.cancel(false)
        return making
    }

    /** Runs [last] once nothing is being made, then ends. */
    fun close(last: () -> Unit) {
        lines.values.forEach { it.cancel(false) }
        lines.clear()
        maker.execute(last)
        maker.shutdown()
    }

    private companion object {
        /** The sentence before, the one being read and the next. A minute of sound is about 5 MB. */
        const val KEPT = 3
    }
}
