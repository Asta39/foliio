@file:OptIn(org.readium.r2.shared.ExperimentalReadiumApi::class)

package app.folio.reader

import app.folio.settings.Appearance
import android.app.Application
import android.content.SharedPreferences
import android.content.res.Configuration
import android.media.AudioManager
import android.os.SystemClock
import androidx.core.content.edit
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.folio.AppContainer
import app.folio.data.books.PdfDocument
import app.folio.data.books.PdfMatch
import app.folio.data.books.PdfOutline
import app.folio.data.books.PdfSelection
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import app.folio.data.user.Bookmark
import app.folio.data.user.Highlight
import org.readium.r2.shared.publication.services.positionsByReadingOrder
import org.readium.r2.shared.publication.services.search.isSearchable
import org.readium.r2.shared.publication.services.search.search
import org.readium.r2.shared.publication.Link
import app.folio.data.user.EventType
import app.folio.data.user.LibraryBook
import app.folio.ui.theme.layoutScale
import java.io.File
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import org.readium.navigator.common.Progression
import org.readium.navigator.web.fixedlayout.FixedWebConfiguration
import org.readium.navigator.web.fixedlayout.FixedWebGoLocation
import org.readium.navigator.web.fixedlayout.FixedWebLocation
import org.readium.navigator.web.fixedlayout.FixedWebRenditionFactory
import org.readium.navigator.web.fixedlayout.FixedWebRenditionState
import org.readium.navigator.web.fixedlayout.preferences.FixedWebPreferences
import org.readium.navigator.web.reflowable.ReflowableWebGoLocation
import org.readium.navigator.web.reflowable.ReflowableWebLocation
import org.readium.navigator.web.reflowable.ReflowableWebRenditionFactory
import org.readium.navigator.web.reflowable.ReflowableWebRenditionState
import org.readium.navigator.web.reflowable.preferences.ReflowableWebPreferences
import org.readium.r2.navigator.preferences.Color as ReadiumColor
import org.readium.r2.navigator.preferences.FontFamily
import org.readium.r2.navigator.preferences.TextAlign
import org.readium.navigator.media.tts.AndroidTtsNavigatorFactory
import org.readium.navigator.media.tts.TtsNavigator
import org.readium.navigator.media.tts.TtsNavigatorFactory
import org.readium.navigator.media.tts.android.AndroidTtsPreferences
import org.readium.navigator.media.common.MediaNavigator
import app.folio.widget.ContinueReadingWidget
import org.readium.r2.shared.publication.Locator
import org.readium.r2.shared.publication.Publication
import org.readium.r2.shared.util.getOrElse

/** Reading themes. Colours tuned for long reading rather than copied from any other app. */
enum class ReaderTheme(val label: String, val background: Int, val text: Int, val isDark: Boolean) {
    Original("Original", 0xFFFFFFFF.toInt(), 0xFF1C1C1E.toInt(), false),
    Paper("Paper", 0xFFF7F0E1.toInt(), 0xFF3A2F23.toInt(), false),
    Calm("Calm", 0xFFE9E2D0.toInt(), 0xFF2E2A24.toInt(), false),
    Night("Night", 0xFF121212.toInt(), 0xFFD6D3CD.toInt(), true),
}

/** Space between lines, as a multiple of the type size. */
enum class LineSpacing(val label: String, val value: Double) { Tight("Tight", 1.3), Normal("Normal", 1.5), Loose("Loose", 1.8) }

/** Side margins, as Readium's margin factor (1 is its default). */
enum class Margins(val label: String, val value: Double) { Narrow("Narrow", 0.5), Normal("Normal", 1.0), Wide("Wide", 1.8) }

/**
 * Scroll mode lets text run nearly edge to edge, as there's no page to frame it: Normal comes to
 * about 22dp a side (Narrow 11dp, Wide 40dp). The line cap is raised so it doesn't bind on a phone,
 * but still stops lines growing past about 80 characters on a tablet. This relies on Folio's
 * Readium CSS fix (src/main/readium-css/folio-after.css): without it Readium narrows scrolled text
 * by the font size.
 */
internal const val SCROLL_MARGINS = 1.25
internal const val SCROLL_MAX_LINE_LENGTH = 1.5

/** Readium's margin factor for this setting. */
internal fun Margins.factor(scroll: Boolean): Double = value * if (scroll) SCROLL_MARGINS else 1.0

data class ReaderAppearance(
    val theme: ReaderTheme = ReaderTheme.Original,
    val font: ReaderFont = ReaderFont.Book,
    val fontScale: Double = 1.0,
    val scroll: Boolean = false,
    /** Turn pages with a paper curl rather than a slide. Off in Scrolling View. */
    val curl: Boolean = true,
    val lineSpacing: LineSpacing = LineSpacing.Normal,
    val margins: Margins = Margins.Normal,
    /** Full justification (with hyphenation) instead of a ragged right edge. */
    val justify: Boolean = false,
) {
    /** Original follows the phone: a white page at night is a glare, so it reads as Night then. */
    fun resolved(systemDark: Boolean) =
        if (systemDark && theme == ReaderTheme.Original) copy(theme = ReaderTheme.Night) else this

    /** @param textScale the layout scale (see AdaptiveScale), so book text grows with the rest of the app. */
    fun toPreferences(textScale: Double = 1.0) = ReflowableWebPreferences(
        backgroundColor = ReadiumColor(theme.background),
        textColor = ReadiumColor(theme.text),
        // Books often hard-code a white page in their CSS; the reader's theme should win.
        overridePublisherColors = true,
        // Ragged right reads more evenly on a phone, so it's the default; hyphenation helps both.
        textAlign = if (justify) TextAlign.JUSTIFY else TextAlign.START,
        hyphens = true,
        lineHeight = lineSpacing.value,
        // Scrolling text has no page edge to frame it, so it takes more of the width.
        minMargins = margins.factor(scroll),
        maximalLineLength = if (scroll) SCROLL_MAX_LINE_LENGTH else null,
        fontFamily = font.family?.let { FontFamily(it) },
        fontSize = fontScale * textScale,
        scroll = scroll,
    )
}

/** Read Aloud: the phone's own text-to-speech reading the book, one sentence at a time. */
data class ReadAloud(
    val playing: Boolean,
    /** The sentence being read, kept in view. */
    val sentence: Locator?,
    /** The same sentence for drawing its highlight (see [SentencePlacer]). */
    val mark: Locator? = sentence,
    val speed: Double,
    val failed: String? = null,
) {
    companion object {
        val SPEEDS = listOf(0.75, 1.0, 1.25, 1.5, 2.0)
    }
}

/**
 * Readium 3.4 builds an utterance's "after" text from one character too early, so it repeats the
 * sentence's last character (". We, however" after "…our ship."). [placeSentence] uses the
 * following text to tell repeated sentences apart, so the extra character is dropped first.
 */
internal fun fixedAfterText(highlight: String?, after: String?): String? =
    if (after != null && !highlight.isNullOrEmpty() && after.startsWith(highlight.last())) after.drop(1) else after

/** A line in the contents list: a PDF page or an EPUB chapter link. */
data class ContentsEntry(val title: String, val level: Int, val page: Int? = null, val link: Link? = null)

/** One search hit: a PDF match with its page and boxes, or a place in an EPUB. */
data class SearchHit(
    /** "Page 4" or the chapter title. */
    val label: String,
    val before: String,
    val match: String,
    val after: String,
    val pdf: PdfMatch? = null,
    val locator: Locator? = null,
)

data class BookSearch(
    val query: String = "",
    val running: Boolean = false,
    val results: List<SearchHit> = emptyList(),
    /** Index into [results] of the hit shown on the page, or -1. */
    val selected: Int = -1,
) {
    val current: SearchHit? get() = results.getOrNull(selected)
}

/** Highlight colours, softened by the page's own blending. */
val HighlightColors = listOf(0xFFFFD60A.toInt(), 0xFF7AE582.toInt(), 0xFF64B5FF.toInt(), 0xFFFF7AA2.toInt(), 0xFFC38BFF.toInt())

sealed interface ReaderUiState {
    data class Loading(val book: LibraryBook?) : ReaderUiState
    data class Ready(val book: LibraryBook, val publication: Publication, val rendition: ReflowableWebRenditionState) : ReaderUiState
    /** A fixed-layout EPUB (picture books, comics, cookbooks): whole pages, laid out by the publisher. */
    data class FixedReady(val book: LibraryBook, val publication: Publication, val rendition: FixedWebRenditionState) : ReaderUiState
    data class PdfReady(val book: LibraryBook, val document: PdfDocument, val startPage: Int) : ReaderUiState
    data class Failed(val message: String) : ReaderUiState
}

class ReaderViewModel(
    private val application: Application,
    private val container: AppContainer,
    private val bookId: Long,
) : ViewModel() {

    private val _state = MutableStateFlow<ReaderUiState>(ReaderUiState.Loading(null))
    val state: StateFlow<ReaderUiState> = _state.asStateFlow()

    /** True when this book keeps its own look instead of the one every other book shares. */
    private val _ownAppearance = MutableStateFlow(container.readerPrefs.getBoolean(ownKey(bookId), false))
    val ownAppearance: StateFlow<Boolean> = _ownAppearance.asStateFlow()

    private val _appearance = MutableStateFlow(
        loadAppearance(container.readerPrefs, if (_ownAppearance.value) bookPrefix(bookId) else ""),
    )

    /** The Read Aloud in progress: Readium's navigator over the phone's voice or one of Folio's. */
    private class ReadAloudVoice(val navigator: TtsNavigator<*, *, *, *>, val setSpeed: (Double) -> Unit)

    private var tts: ReadAloudVoice? = null
    private var ttsJob: Job? = null
    private var lastLocator: Locator? = null
    private val _readAloud = MutableStateFlow<ReadAloud?>(null)
    /** Null while Read Aloud is off. */
    val readAloud: StateFlow<ReadAloud?> = _readAloud.asStateFlow()

    /** Reflowable EPUBs only: fixed-layout pages and PDFs have no text stream for the voice to follow. */
    val canReadAloud: Boolean get() = state.value is ReaderUiState.Ready

    /** Starts reading from the top of the page on screen. */
    fun startReadAloud() {
        val publication = (state.value as? ReaderUiState.Ready)?.publication ?: return
        if (tts != null) return toggleReadAloud()
        container.audio.pause() // one voice at a time
        val speed = container.readerPrefs.getFloat("ttsSpeed", 1f).toDouble()
        _readAloud.value = ReadAloud(playing = false, sentence = null, speed = speed)
        ttsJob = viewModelScope.launch {
            val listener = object : TtsNavigator.Listener {
                override fun onStopRequested() = stopReadAloud()
            }
            val start = lastLocator?.let { publication.readAloudStart(it) }
            // One of Folio's natural voices if it's chosen and reads this book's language;
            // otherwise, or if it can't start on this phone, the phone's own voice.
            val voice = container.voices.voiceFor(publication.metadata.language?.code)?.let { installed ->
                val provider = PiperTtsEngineProvider(installed)
                TtsNavigatorFactory(application, publication, provider, provider.tokenizerFactory)
                    ?.createNavigator(listener, start, PiperTtsPreferences(speed = speed))
                    ?.getOrNull()
                    ?.let { nav -> ReadAloudVoice(nav) { nav.submitPreferences(PiperTtsPreferences(speed = it)) } }
            } ?: run {
                val factory = AndroidTtsNavigatorFactory(application, publication)
                    ?: return@launch failReadAloud("This book has no text to read aloud.")
                val nav = factory.createNavigator(listener, start, ttsPreferences(speed))
                    .getOrElse { return@launch failReadAloud("Read Aloud isn't available. Check that a text-to-speech engine is installed in Android's settings.") }
                ReadAloudVoice(nav) { nav.submitPreferences(ttsPreferences(it)) }
            }
            val navigator = voice.navigator
            tts = voice
            navigator.play()
            launch {
                navigator.playback.collect { playback ->
                    val failure = playback.state as? MediaNavigator.State.Failure
                    _readAloud.update { it?.copy(playing = playback.playWhenReady && failure == null, failed = failure?.let { "Read Aloud stopped: the voice couldn't continue." }) }
                    if (playback.state is MediaNavigator.State.Ended) stopReadAloud()
                }
            }
            launch {
                val audio = application.getSystemService(AudioManager::class.java)
                val calls = CallPause(inCall = CallPause.isCall(audio.mode))
                while (true) {
                    when (calls.step(CallPause.isCall(audio.mode), navigator.playback.value.playWhenReady)) {
                        CallPause.Action.Pause -> navigator.pause()
                        CallPause.Action.Resume -> navigator.play()
                        null -> Unit
                    }
                    delay(CallPause.CHECK_MILLIS)
                }
            }
            val placer = SentencePlacer(publication)
            navigator.location.collect { location ->
                val placed = withContext(Dispatchers.Default) { placer.place(location.utteranceLocator) }
                _readAloud.update { it?.copy(sentence = placed.go, mark = placed.mark) }
            }
        }
    }

    fun toggleReadAloud() {
        val navigator = tts?.navigator ?: return
        if (navigator.playback.value.playWhenReady) navigator.pause() else navigator.play()
    }

    fun nextSentence() { tts?.navigator?.skipToNextUtterance() }

    fun previousSentence() { tts?.navigator?.skipToPreviousUtterance() }

    fun cycleReadAloudSpeed() {
        val current = _readAloud.value ?: return
        val next = ReadAloud.SPEEDS.firstOrNull { it > current.speed + 0.01 } ?: ReadAloud.SPEEDS.first()
        container.readerPrefs.edit { putFloat("ttsSpeed", next.toFloat()) }
        tts?.setSpeed?.invoke(next)
        _readAloud.update { it?.copy(speed = next) }
    }

    /** Speed, and the voice chosen for each language in Settings → Read Aloud → Voice. */
    private fun ttsPreferences(speed: Double) =
        AndroidTtsPreferences(speed = speed, voices = ReadAloudVoices.forReadium(container.readerPrefs))

    fun stopReadAloud() {
        ttsJob?.cancel()
        ttsJob = null
        tts?.navigator?.close()
        tts = null
        _readAloud.value = null
    }

    private fun failReadAloud(message: String) {
        tts?.navigator?.close()
        tts = null
        _readAloud.value = ReadAloud(playing = false, sentence = null, speed = 1.0, failed = message)
    }
    val appearance: StateFlow<ReaderAppearance> = _appearance.asStateFlow()

    var book: LibraryBook? = null
        private set

    /** Null until loaded; empty when the book has no contents list. */
    private val _contents = MutableStateFlow<List<ContentsEntry>?>(null)
    val contents: StateFlow<List<ContentsEntry>?> = _contents.asStateFlow()

    private val _search = MutableStateFlow(BookSearch())
    val search: StateFlow<BookSearch> = _search.asStateFlow()

    val bookmarks: StateFlow<List<Bookmark>> = container.db.annotations().bookmarks(bookId)
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val highlights: StateFlow<List<Highlight>> = container.db.annotations().highlights(bookId)
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    private var searchJob: Job? = null
    private var activeSince: Long? = null
    /** Time on screen not yet saved as a sitting. */
    private var activeMillis = 0L
    /** All time on screen since the book opened, for the reading pace. */
    private var activeTotal = 0L
    private var liveJob: Job? = null

    private val _timeLeft = MutableStateFlow<Int?>(null)
    /** Minutes left in this chapter at the reader's own pace, once that's been measured. */
    val timeLeftInChapter: StateFlow<Int?> = _timeLeft.asStateFlow()
    /** Where each reading-order file starts, as a fraction of the book. */
    private var chapterStarts: List<Double>? = null
    /** Fraction of this book read per minute on screen, smoothed; saved per book. */
    private var pace = container.readerPrefs.getFloat("pace-$bookId", 0f).toDouble()
    private var paceSamples = container.readerPrefs.getInt("paceSamples-$bookId", 0)
    private var paceAnchor: Pair<Double, Long>? = null
    private var finishedRecorded = false

    private val openedAt = SystemClock.uptimeMillis()

    /** Whether Folio is dark: Settings → Appearance, or the phone when that's set to System. */
    private val systemDark: Boolean
        get() = when (container.settings.appearance.value) {
            Appearance.Light -> false
            Appearance.Dark -> true
            Appearance.System -> (application.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
                Configuration.UI_MODE_NIGHT_YES
        }

    /** The page is a WebView sized by the device density, so it needs the same scale as the app. */
    private val textScale: Double
        get() = with(application.resources.displayMetrics) {
            layoutScale(minOf(widthPixels, heightPixels) / density).toDouble()
        }

    private fun preferences() = _appearance.value.resolved(systemDark).toPreferences(textScale)

    init {
        viewModelScope.launch { open() }
    }

    private suspend fun open() {
        val stored = container.db.library().get(bookId)
            ?: return fail("This book is no longer in your library.")
        _state.value = ReaderUiState.Loading(stored)
        // After a restore on a new phone the file may need downloading again.
        val book = container.books.ensureFile(stored).getOrElse { return fail(it.message ?: "Couldn't find this book's file.") }
        this.book = book
        if (book.isPdf) return openPdf(book)
        val publication = withContext(Dispatchers.IO) { container.readium.open(File(book.filePath)) }.getOrElse {
            return fail("Couldn't open this book: ${it.message}")
        }
        val saved = book.locatorJson?.let { json -> runCatching { Locator.fromJSON(JSONObject(json)) }.getOrNull() }
        val factory = ReflowableWebRenditionFactory(application, publication, readerWebConfiguration(_appearance.value.font))
            ?: return openFixed(book, publication, saved)
        val initial = saved?.let { locator ->
            ReflowableWebGoLocation(
                href = locator.href,
                progression = locator.locations.progression?.let { Progression(it) },
            )
        }
        val rendition = factory.createRenditionState(
            initialPreferences = preferences(),
            initialLocation = initial,
        ).getOrElse { return fail("Couldn't lay out this book: ${it.message}") }

        container.db.library().markOpened(book.id, System.currentTimeMillis())
        container.books.record(EventType.OPENED, book.catalogId, book.id)
        finishedRecorded = book.finishedAt != null
        // Creating the page's WebView is heavy main-thread work. Let the cover finish growing
        // first, or the zoom stalls halfway and then jumps.
        _contents.value = flatten(publication.tableOfContents, 0)
        viewModelScope.launch(Dispatchers.Default) {
            chapterStarts = runCatching {
                publication.positionsByReadingOrder().map { it.firstOrNull()?.locations?.totalProgression ?: 0.0 }
            }.getOrNull()
        }
        delay(ZOOM_MILLIS - (SystemClock.uptimeMillis() - openedAt))
        _state.value = ReaderUiState.Ready(book, publication, rendition)
    }

    /** Whether the screen is wider than tall right now, for two-page spreads from the first page. */
    private fun wideWindow(): Boolean = application.resources.displayMetrics.let { it.widthPixels > it.heightPixels }

    private suspend fun openFixed(book: LibraryBook, publication: Publication, saved: Locator?) {
        val factory = FixedWebRenditionFactory(application, publication, FixedWebConfiguration())
            ?: return fail("This book's layout isn't supported.")
        val rendition = factory.createRenditionState(
            initialPreferences = FixedWebPreferences(spreads = wideWindow()),
            initialLocation = saved?.let { FixedWebGoLocation(it) },
        ).getOrElse { return fail("Couldn't lay out this book: ${it.message}") }
        container.db.library().markOpened(book.id, System.currentTimeMillis())
        container.books.record(EventType.OPENED, book.catalogId, book.id)
        finishedRecorded = book.finishedAt != null
        _contents.value = flatten(publication.tableOfContents, 0)
        delay(ZOOM_MILLIS - (SystemClock.uptimeMillis() - openedAt))
        _state.value = ReaderUiState.FixedReady(book, publication, rendition)
    }

    private suspend fun openPdf(book: LibraryBook) {
        val document = withContext(Dispatchers.IO) { runCatching { PdfDocument.open(File(book.filePath)) } }.getOrElse {
            return fail(if (it is SecurityException) "This PDF is password-protected." else "Couldn't open this PDF.")
        }
        val start = book.locatorJson
            ?.let { runCatching { JSONObject(it).optInt("page", 0) }.getOrNull() }
            ?.coerceIn(0, (document.pageCount - 1).coerceAtLeast(0)) ?: 0
        container.db.library().markOpened(book.id, System.currentTimeMillis())
        container.books.record(EventType.OPENED, book.catalogId, book.id)
        finishedRecorded = book.finishedAt != null
        delay(ZOOM_MILLIS - (SystemClock.uptimeMillis() - openedAt))
        _state.value = ReaderUiState.PdfReady(book, document, start)
        _contents.value = withContext(Dispatchers.IO) {
            PdfOutline.read(File(book.filePath))
                .filter { it.pageIndex != null && it.pageIndex in 0 until document.pageCount }
                .map { ContentsEntry(it.title, it.level, page = it.pageIndex) }
        }
    }

    private fun flatten(links: List<Link>, level: Int): List<ContentsEntry> = links.flatMap { link ->
        listOfNotNull(link.title?.trim()?.takeIf { it.isNotEmpty() }?.let { ContentsEntry(it, level, link = link) }) +
            flatten(link.children, level + 1)
    }

    /** Whether the book can be searched: every EPUB, and PDFs on Android 15 and later. */
    val canSearch: Boolean
        get() = when (val s = state.value) {
            is ReaderUiState.Ready -> s.publication.isSearchable
            is ReaderUiState.FixedReady -> s.publication.isSearchable
            is ReaderUiState.PdfReady -> s.document.canSearch
            else -> false
        }

    /** Searches the whole book in reading order; results appear as they're found. */
    fun search(query: String) {
        searchJob?.cancel()
        val q = query.trim()
        if (!canSearch || q.length < 2) {
            _search.value = BookSearch(query)
            return
        }
        _search.value = BookSearch(query, running = true)
        searchJob = viewModelScope.launch {
            delay(300) // wait for typing to pause
            when (val s = state.value) {
                is ReaderUiState.PdfReady -> searchPdf(s.document, q)
                is ReaderUiState.Ready -> searchEpub(s.publication, q)
                is ReaderUiState.FixedReady -> searchEpub(s.publication, q)
                else -> Unit
            }
            _search.update { it.copy(running = false) }
        }
    }

    @android.annotation.SuppressLint("NewApi") // canSearch is false before Android 15
    private suspend fun searchPdf(document: PdfDocument, q: String) {
        for (page in 0 until document.pageCount) {
            val found = document.searchPage(page, q).map { SearchHit("Page ${it.page + 1}", it.before, it.match, it.after, pdf = it) }
            if (found.isNotEmpty()) _search.update { it.copy(results = it.results + found) }
            if (_search.value.results.size >= MAX_RESULTS) break
        }
    }

    private suspend fun searchEpub(publication: Publication, q: String) {
        val iterator = publication.search(q) ?: return
        try {
            while (_search.value.results.size < MAX_RESULTS) {
                val page = iterator.next().getOrNull() ?: break
                val found = page.locators.map { loc ->
                    SearchHit(
                        label = loc.title ?: chapterTitle(loc.href.toString()) ?: "",
                        before = loc.text.before.orEmpty().takeLast(60).let { s ->
                            // Start at a whole word unless the snippet already starts the passage.
                            if (s.length < 60) s.trimStart() else s.substringAfter(' ', s).trimStart()
                        },
                        match = loc.text.highlight ?: q,
                        after = loc.text.after.orEmpty().take(90).let { s ->
                            if (s.length < 90) s.trimEnd() else s.substringBeforeLast(' ', s).trimEnd() + "…"
                        },
                        locator = loc,
                    )
                }
                if (found.isNotEmpty()) _search.update { it.copy(results = it.results + found) }
            }
        } finally {
            iterator.close()
        }
    }

    /** The contents entry for a chapter file, if the book lists one. */
    fun chapterTitle(href: String): String? = _contents.value
        ?.firstOrNull { it.link?.url()?.removeFragment()?.toString() == href.substringBefore('#') }
        ?.title

    // Bookmarks -------------------------------------------------------------------------------

    /** Adds a bookmark for the place on screen, or removes the ones already there. */
    fun toggleBookmark(onScreen: List<Bookmark>, epubLocator: Locator?, epubProgression: Double, pdfPage: Int?) {
        val book = book ?: return
        viewModelScope.launch {
            if (onScreen.isNotEmpty()) {
                onScreen.forEach { container.db.annotations().deleteBookmark(it.id) }
                return@launch
            }
            val now = System.currentTimeMillis()
            val bookmark = when {
                pdfPage != null -> {
                    val count = (state.value as? ReaderUiState.PdfReady)?.document?.pageCount ?: return@launch
                    Bookmark(
                        bookId = book.id,
                        locatorJson = JSONObject().put("page", pdfPage).toString(),
                        progression = if (count <= 1) 0.0 else pdfPage / (count - 1).toDouble(),
                        label = "Page ${pdfPage + 1}",
                        createdAt = now,
                    )
                }
                epubLocator != null -> Bookmark(
                    bookId = book.id,
                    locatorJson = epubLocator.toJSON().toString(),
                    progression = epubProgression,
                    label = chapterTitle(epubLocator.href.toString()) ?: book.title,
                    createdAt = now,
                )
                else -> return@launch
            }
            container.db.annotations().insert(bookmark)
        }
    }

    fun deleteBookmark(bookmark: Bookmark) = viewModelScope.launch { container.db.annotations().deleteBookmark(bookmark.id) }

    // Highlights ------------------------------------------------------------------------------

    /** Saves a highlight for the selected passage and hands back its id. */
    fun addHighlight(locator: Locator, text: String, color: Int = HighlightColors.first(), onSaved: (Long) -> Unit = {}) {
        val book = book ?: return
        viewModelScope.launch {
            val progression = locator.locations.totalProgression
                ?: (state.value as? ReaderUiState.Ready)?.rendition?.controller?.location?.totalProgression?.value
                ?: (state.value as? ReaderUiState.FixedReady)?.rendition?.controller?.location?.totalProgression?.value
                ?: 0.0
            val id = container.db.annotations().insert(
                Highlight(
                    bookId = book.id,
                    locatorJson = locator.toJSON().toString(),
                    text = text.trim(),
                    note = null,
                    color = color,
                    progression = progression,
                    chapter = chapterTitle(locator.href.toString()),
                    createdAt = System.currentTimeMillis(),
                ),
            )
            onSaved(id)
        }
    }

    /** Saves a highlight for text selected on a PDF page: its line boxes, so it can be drawn again. */
    fun addPdfHighlight(selection: PdfSelection, color: Int = HighlightColors.first(), onSaved: (Long) -> Unit = {}) {
        val book = book ?: return
        val count = (state.value as? ReaderUiState.PdfReady)?.document?.pageCount ?: return
        viewModelScope.launch {
            val top = selection.bounds.minOf { it.top }
            val json = JSONObject()
                .put("page", selection.page)
                .put("w", selection.pageWidth)
                .put("h", selection.pageHeight)
                .put("rects", org.json.JSONArray(selection.bounds.map { r -> org.json.JSONArray(listOf(r.left, r.top, r.right, r.bottom)) }))
            val chapter = _contents.value?.lastOrNull { it.page != null && it.page <= selection.page }?.title
            val id = container.db.annotations().insert(
                Highlight(
                    bookId = book.id,
                    locatorJson = json.toString(),
                    text = selection.text,
                    note = null,
                    color = color,
                    progression = ((selection.page + top.toDouble() / selection.pageHeight.coerceAtLeast(1)) / count).coerceIn(0.0, 1.0),
                    chapter = listOfNotNull(chapter, "Page ${selection.page + 1}").joinToString(" · "),
                    createdAt = System.currentTimeMillis(),
                ),
            )
            onSaved(id)
        }
    }

    fun setNote(id: Long, note: String) = viewModelScope.launch {
        container.db.annotations().setNote(id, note.trim().ifEmpty { null })
    }

    fun setColor(id: Long, color: Int) = viewModelScope.launch { container.db.annotations().setColor(id, color) }
    fun deleteHighlight(id: Long) = viewModelScope.launch { container.db.annotations().deleteHighlight(id) }

    fun selectResult(index: Int) = _search.update { it.copy(selected = index.coerceIn(0, (it.results.size - 1).coerceAtLeast(0))) }

    fun endSearch() {
        searchJob?.cancel()
        _search.value = BookSearch()
    }

    /** Saves the page a PDF is open at. Reaching the last page counts as finishing it. */
    fun onPdfPage(page: Int) {
        val book = book ?: return
        val count = (state.value as? ReaderUiState.PdfReady)?.document?.pageCount ?: return
        val progression = if (count <= 1) 1.0 else page / (count - 1).toDouble()
        viewModelScope.launch {
            container.db.library().savePosition(book.id, JSONObject().put("page", page).toString(), progression)
            if (page >= count - 1 && !finishedRecorded) {
                finishedRecorded = true
                if (container.books.markFinished(book)) container.goals.celebrate(book)
            }
        }
    }

    private fun fail(message: String) {
        _state.value = ReaderUiState.Failed(message)
    }

    fun onLocation(location: ReflowableWebLocation) {
        val book = book ?: return
        val progression = location.totalProgression.value
        lastLocator = location.toLocator()
        measurePace(progression)
        _timeLeft.value = timeLeft(location, progression)
        viewModelScope.launch {
            container.db.library().savePosition(book.id, location.toLocator().toJSON().toString(), progression)
            if (progression >= 0.98 && !finishedRecorded) {
                finishedRecorded = true
                if (container.books.markFinished(book)) container.goals.celebrate(book)
            }
        }
    }

    fun onFixedLocation(location: FixedWebLocation) {
        val book = book ?: return
        val progression = location.totalProgression.value
        viewModelScope.launch {
            container.db.library().savePosition(book.id, location.toLocator().toJSON().toString(), progression)
            if (progression >= 0.98 && !finishedRecorded) {
                finishedRecorded = true
                if (container.books.markFinished(book)) container.goals.celebrate(book)
            }
        }
    }

    fun updateAppearance(transform: (ReaderAppearance) -> ReaderAppearance) {
        val next = transform(_appearance.value)
        _appearance.value = next
        saveAppearance(container.readerPrefs, next, if (_ownAppearance.value) bookPrefix(bookId) else "")
        applyPreferences()
    }

    /** Keeps a looked-up word for the Word List; a word already there keeps its review progress. */
    fun saveWord(word: String, sense: WordSense) = viewModelScope.launch {
        val definition = sense.definitions.firstOrNull()?.text ?: return@launch
        val book = container.db.library().get(bookId)
        container.db.words().insert(
            app.folio.data.user.SavedWord(
                word = word.lowercase(),
                definition = definition,
                partOfSpeech = sense.partOfSpeech.lowercase(),
                bookId = bookId,
                bookTitle = book?.title,
                createdAt = System.currentTimeMillis(),
            ),
        )
    }

    /**
     * On: this book starts from the shared look and changes from then on stay with it. Off: it
     * goes back to the shared look, and its own settings are forgotten.
     */
    fun setOwnAppearance(on: Boolean) {
        val p = container.readerPrefs
        if (on) {
            saveAppearance(p, _appearance.value, bookPrefix(bookId))
            p.edit { putBoolean(ownKey(bookId), true) }
        } else {
            forgetBookAppearance(p, bookId)
            _appearance.value = loadAppearance(p)
            applyPreferences()
        }
        _ownAppearance.value = on
    }

    /** Also called when the phone switches between light and dark. */
    fun applyPreferences() {
        (state.value as? ReaderUiState.Ready)?.rendition?.controller?.preferences = preferences()
    }

    private fun activeNow(): Long = activeTotal + (activeSince?.let { System.currentTimeMillis() - it } ?: 0L)

    /**
     * Learns how fast this book is read from ordinary page turns: small steps forward a few seconds
     * to ten minutes apart. Jumps (contents, search, going back) only move the starting point.
     */
    private fun measurePace(progression: Double) {
        val now = activeNow()
        val anchor = paceAnchor
        if (anchor == null) { paceAnchor = progression to now; return }
        val step = progression - anchor.first
        val minutes = (now - anchor.second) / 60_000.0
        when {
            step <= 0 || step >= 0.02 || minutes > 10 -> paceAnchor = progression to now
            minutes < 0.05 -> Unit // a few seconds: keep collecting
            else -> {
                val sample = step / minutes
                pace = if (paceSamples == 0) sample else pace * 0.85 + sample * 0.15
                paceSamples++
                paceAnchor = progression to now
            }
        }
    }

    private fun timeLeft(location: ReflowableWebLocation, progression: Double): Int? {
        if (paceSamples < 3 || pace <= 0) return null
        val publication = (state.value as? ReaderUiState.Ready)?.publication ?: return null
        val starts = chapterStarts ?: return null
        val here = location.href.toString().substringBefore('#')
        val index = publication.readingOrder.indexOfFirst { it.url().toString().substringBefore('#') == here }.takeIf { it >= 0 } ?: return null
        val end = starts.getOrNull(index + 1) ?: 1.0
        val minutes = (end - progression).coerceAtLeast(0.0) / pace
        return if (minutes > 600) null else kotlin.math.ceil(minutes).toInt()
    }

    /** Count only time the book is on screen. */
    fun resume() {
        if (activeSince == null) activeSince = System.currentTimeMillis()
        // The goals ring moves while reading, before the sitting is saved.
        liveJob?.cancel()
        liveJob = viewModelScope.launch {
            while (true) {
                delay(15_000)
                val since = activeSince ?: break
                val book = book ?: continue
                container.goals.setLiveReading((activeMillis + System.currentTimeMillis() - since) / 60_000.0, book.isPdf)
            }
        }
    }

    fun pause() {
        liveJob?.cancel()
        activeSince?.let {
            val elapsed = System.currentTimeMillis() - it
            activeMillis += elapsed
            activeTotal += elapsed
        }
        activeSince = null
        container.goals.setLiveReading(0.0, false)
        container.readerPrefs.edit {
            putFloat("pace-$bookId", pace.toFloat())
            putInt("paceSamples-$bookId", paceSamples)
        }
        flushSession()
        // The position was saved as pages turned; let the home-screen widget catch up.
        container.appScope.launch {
            delay(500)
            ContinueReadingWidget.refresh(application)
        }
    }

    private fun flushSession() {
        val minutes = activeMillis / 60_000.0
        val book = book ?: return
        if (minutes < 1.0) return
        activeMillis = 0
        // App scope: this must survive the screen closing.
        container.appScope.launch {
            container.books.record(EventType.READ_MINUTES, book.catalogId, book.id, value = minutes)
        }
    }

    override fun onCleared() {
        stopReadAloud()
        pause()
        (state.value as? ReaderUiState.Ready)?.publication?.close()
        (state.value as? ReaderUiState.FixedReady)?.publication?.close()
        (state.value as? ReaderUiState.PdfReady)?.document?.let { container.appScope.launch { it.close() } }
    }

    companion object {
        /** About how long the cover zoom takes to settle (see sharedBook's spring). */
        const val ZOOM_MILLIS = 550L
        const val MAX_RESULTS = 500

        /** Where one book's own look is stored, next to the shared keys. */
        fun bookPrefix(bookId: Long) = "book-$bookId-"
        private fun ownKey(bookId: Long) = "ownLook-$bookId"
        private val APPEARANCE_KEYS = listOf("theme", "font", "fontScale", "scroll", "curl", "lineSpacing", "margins", "justify")

        /** Drops a book's own look, when it's switched off or the book leaves the library. */
        fun forgetBookAppearance(p: SharedPreferences, bookId: Long) = p.edit {
            remove(ownKey(bookId))
            APPEARANCE_KEYS.forEach { remove(bookPrefix(bookId) + it) }
        }

        fun loadAppearance(p: SharedPreferences, prefix: String = "") = ReaderAppearance(
            theme = ReaderTheme.entries.getOrElse(p.getInt(prefix + "theme", 0)) { ReaderTheme.Original },
            font = ReaderFont.byId(p.getInt(prefix + "font", 0)),
            fontScale = p.getFloat(prefix + "fontScale", 1f).toDouble(),
            scroll = p.getBoolean(prefix + "scroll", false),
            curl = p.getBoolean(prefix + "curl", true),
            lineSpacing = LineSpacing.entries.getOrElse(p.getInt(prefix + "lineSpacing", 1)) { LineSpacing.Normal },
            margins = Margins.entries.getOrElse(p.getInt(prefix + "margins", 1)) { Margins.Normal },
            justify = p.getBoolean(prefix + "justify", false),
        )

        fun saveAppearance(p: SharedPreferences, a: ReaderAppearance, prefix: String = "") = p.edit {
            putInt(prefix + "theme", a.theme.ordinal)
            putInt(prefix + "font", a.font.id)
            putFloat(prefix + "fontScale", a.fontScale.toFloat())
            putBoolean(prefix + "scroll", a.scroll)
            putBoolean(prefix + "curl", a.curl)
            putInt(prefix + "lineSpacing", a.lineSpacing.ordinal)
            putInt(prefix + "margins", a.margins.ordinal)
            putBoolean(prefix + "justify", a.justify)
        }
    }
}
