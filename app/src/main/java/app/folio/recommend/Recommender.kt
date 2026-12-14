package app.folio.recommend

import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.ln1p
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * On-device recommender. No network, no account: it learns from what the reader does in the app.
 *
 * 1. Signals (finished, time read, want to read, more like this, not interested, abandoned)
 *    are weighted and decay with a 90-day half-life, so tastes can drift.
 * 2. Each signal adds its book's tags (author, subjects, bookshelves, language, era) to a
 *    taste profile. Negative signals subtract.
 * 3. Candidates are scored by cosine similarity to the profile plus a small popularity prior.
 * 4. "For You" is a mix: about 7 in 10 personal picks, 2 popular, 1 exploration from outside
 *    the reader's usual subjects, with at most 2 books per author. The rest of the catalog
 *    stays reachable through Trending, Browse and Search.
 *
 * Pure Kotlin, so it is unit tested on the JVM (see RecommenderTest).
 */
class Recommender(
    private val config: Config = Config(),
) {
    data class Config(
        val halfLifeDays: Double = 90.0,
        val popularityWeight: Double = 0.08,
        val maxPerAuthor: Int = 2,
        /** Out of every 10 slots: personal / popular / explore = 7 / 2 / 1. */
        val pattern: List<Slot> = listOf(
            Slot.PERSONAL, Slot.PERSONAL, Slot.PERSONAL, Slot.POPULAR, Slot.PERSONAL,
            Slot.PERSONAL, Slot.PERSONAL, Slot.POPULAR, Slot.PERSONAL, Slot.EXPLORE,
        ),
    )

    enum class Slot { PERSONAL, POPULAR, EXPLORE }

    /** Only the parts of a catalog book the recommender needs. */
    data class Item(
        val id: Int,
        val title: String,
        val author: String,
        val tags: List<String>,
        val downloads: Int,
    )

    enum class Kind(val weight: Double) {
        FINISHED(3.0),
        /** value = minutes read; 30 minutes counts as 1, capped at 2. */
        READ_TIME(1.0),
        STARTED(0.5),
        WANT_TO_READ(1.5),
        MORE_LIKE_THIS(2.0),
        ABANDONED(-1.5),
        NOT_INTERESTED(-3.0),
    }

    data class Signal(val itemId: Int, val kind: Kind, val at: Long, val value: Double = 1.0)

    sealed interface Reason {
        data class BecauseYouRead(val title: String) : Reason
        data class YouLike(val tag: String) : Reason
        data object Popular : Reason
        data class Explore(val tag: String?) : Reason
    }

    data class Pick(val item: Item, val reason: Reason, val score: Double)

    class Profile internal constructor(
        val weights: Map<String, Double>,
        /** The book that contributed most, used for "Because you read ..." labels. */
        val anchors: List<Int>,
        val excluded: Set<Int>,
        /** Works already touched: other editions of them are not recommended either. */
        val excludedWorks: Set<String> = emptySet(),
    ) {
        fun isExcluded(item: Item) = item.id in excluded || workKey(item) in excludedWorks
        val isEmpty: Boolean get() = weights.values.none { it > 0 }
        fun topTags(n: Int): List<String> =
            weights.entries.filter { it.value > 0 }.sortedByDescending { it.value }.take(n).map { it.key }
    }

    /** Build the taste profile. [items] must contain every book a signal points at. */
    fun profile(signals: List<Signal>, items: Map<Int, Item>, now: Long, owned: Set<Int> = emptySet()): Profile {
        val weights = HashMap<String, Double>()
        val perItem = HashMap<Int, Double>()
        for (s in signals) {
            val item = items[s.itemId] ?: continue
            val strength = when (s.kind) {
                Kind.READ_TIME -> min(s.value / 30.0, 2.0) * s.kind.weight
                else -> s.kind.weight * s.value
            } * decay(now - s.at)
            perItem.merge(s.itemId, strength, Double::plus)
            val vec = vector(item)
            for ((tag, w) in vec) weights.merge(tag, w * strength, Double::plus)
        }
        val anchors = perItem.entries.filter { it.value > 0 }.sortedByDescending { it.value }.map { it.key }
        // Anything the reader has touched is not recommended again; Want to Read lives in the library.
        val excluded = signals.map { it.itemId }.toSet() + owned
        val excludedWorks = signals.mapNotNull { items[it.itemId]?.let(::workKey) }.toSet()
        return Profile(weights, anchors, excluded, excludedWorks)
    }

    fun score(profile: Profile, item: Item, maxDownloads: Int): Double {
        val sim = cosine(profile.weights, vector(item))
        val pop = if (maxDownloads > 0) ln1p(item.downloads.toDouble()) / ln1p(maxDownloads.toDouble()) else 0.0
        return sim + config.popularityWeight * pop
    }

    /**
     * The mixed "For You" shelf. [seed] should be stable for a day (e.g. the epoch day) so the
     * shelf doesn't reshuffle every time Home is opened; it changes daily and after new signals.
     */
    fun forYou(
        profile: Profile,
        candidates: List<Item>,
        popular: List<Item>,
        count: Int,
        seed: Long,
        titleOf: (Int) -> String?,
    ): List<Pick> {
        val random = Random(seed)
        val maxDl = max(candidates.maxOfOrNull { it.downloads } ?: 0, popular.maxOfOrNull { it.downloads } ?: 0)

        val personal = if (profile.isEmpty) {
            ArrayDeque()
        } else {
            ArrayDeque(
                candidates.asSequence()
                    .filter { !profile.isExcluded(it) }
                    .map { it to score(profile, it, maxDl) }
                    .filter { it.second > config.popularityWeight } // must actually match something
                    .sortedByDescending { it.second }
                    .map { (item, s) -> Pick(item, reasonFor(profile, item, titleOf), s) }
                    .toList(),
            )
        }
        val popularQ = ArrayDeque(
            popular.filter { !profile.isExcluded(it) }.map { Pick(it, Reason.Popular, 0.0) },
        )
        val topTags = profile.topTags(30).toSet()
        val exploreQ = ArrayDeque(
            (candidates + popular).distinctBy { it.id }
                .filter { !profile.isExcluded(it) }
                .filter { item -> item.tags.none { it in topTags && !it.startsWith("l:") } }
                .shuffled(random)
                .map { item -> Pick(item, Reason.Explore(item.tags.firstOrNull { it.startsWith("b:") || it.startsWith("s:") }), 0.0) },
        )

        val out = ArrayList<Pick>(count)
        val seen = HashSet<String>()
        val perAuthor = HashMap<String, Int>()
        fun take(queue: ArrayDeque<Pick>): Boolean {
            while (queue.isNotEmpty()) {
                val p = queue.removeFirst()
                if (workKey(p.item) in seen) continue // one edition per work
                val authorCount = perAuthor[p.item.author] ?: 0
                if (p.item.author.isNotBlank() && authorCount >= config.maxPerAuthor) continue
                seen += workKey(p.item)
                perAuthor[p.item.author] = authorCount + 1
                out += p
                return true
            }
            return false
        }
        var i = 0
        while (out.size < count && (personal.isNotEmpty() || popularQ.isNotEmpty() || exploreQ.isNotEmpty())) {
            val slot = config.pattern[i++ % config.pattern.size]
            val ok = when (slot) {
                Slot.PERSONAL -> take(personal) || take(popularQ) || take(exploreQ)
                Slot.POPULAR -> take(popularQ) || take(personal) || take(exploreQ)
                Slot.EXPLORE -> take(exploreQ) || take(popularQ) || take(personal)
            }
            if (!ok) break
        }
        return out
    }

    /** "Because you read X": nearest neighbours of one book. */
    fun similarTo(anchor: Item, candidates: List<Item>, exclude: Set<Int>, count: Int): List<Item> {
        val a = vector(anchor)
        val anchorWork = workKey(anchor)
        return candidates.asSequence()
            .filter { it.id != anchor.id && it.id !in exclude && workKey(it) != anchorWork }
            .map { it to cosine(a, vector(it)) }
            .filter { it.second > 0.0 }
            .sortedByDescending { it.second }
            .map { it.first }
            .distinctBy { workKey(it) }
            .take(count)
            .toList()
    }

    private fun reasonFor(profile: Profile, item: Item, titleOf: (Int) -> String?): Reason {
        // Prefer naming a specific book the reader engaged with that shares this item's author or subject.
        val itemTags = item.tags.toSet()
        val strongest = itemTags.filter { !it.startsWith("l:") && !it.startsWith("e:") }
            .maxByOrNull { profile.weights[it] ?: 0.0 }
        if (strongest != null && strongest.startsWith("a:")) {
            profile.anchors.firstNotNullOfOrNull { id -> titleOf(id) }?.let { return Reason.BecauseYouRead(it) }
        }
        return if (strongest != null) Reason.YouLike(strongest) else Reason.Popular
    }

    private fun decay(ageMillis: Long): Double {
        val days = max(ageMillis, 0L) / 86_400_000.0
        return exp(-ln(2.0) * days / config.halfLifeDays)
    }

    companion object {
        private val TAG_WEIGHT = mapOf('a' to 1.5, 's' to 1.0, 'b' to 1.0, 'g' to 1.0, 'e' to 0.4, 'l' to 0.3)

        fun vector(item: Item): Map<String, Double> =
            item.tags.associateWith { TAG_WEIGHT[it.firstOrNull() ?: ' '] ?: 0.5 }

        fun cosine(a: Map<String, Double>, b: Map<String, Double>): Double {
            if (a.isEmpty() || b.isEmpty()) return 0.0
            val (small, large) = if (a.size <= b.size) a to b else b to a
            var dot = 0.0
            for ((k, v) in small) dot += v * (large[k] ?: 0.0)
            if (dot <= 0.0) return 0.0
            val na = sqrt(a.values.sumOf { it * it })
            val nb = sqrt(b.values.sumOf { it * it })
            return dot / (na * nb)
        }

        /**
         * Gutenberg often has several editions of one work ("Frankenstein; or, The Modern
         * Prometheus" 1818 and 1831). Treat them as one: main title before ";" or ":", plus author.
         */
        fun workKey(item: Item): String =
            item.title.lowercase().substringBefore(';').substringBefore(':').substringBefore(", or")
                .replace(VOLUME, "").trim() + "|" + item.author.lowercase()

        /** "Lodore, Vol. 2 (of 3)", "Les Misérables, Volume 1", "Middlemarch, Part 3": one work. */
        private val VOLUME = Regex("""(?<=\w)[,.]?\s+(vol\.?|volume|tome|part|book)\s+([0-9]+|[ivxlc]+)\b.*$""")

        /** "s:Love stories" -> "Love stories". */
        fun tagLabel(tag: String): String =
            tag.substringAfter(':').substringBefore(" -- ").removePrefix("Category: ")
    }
}
