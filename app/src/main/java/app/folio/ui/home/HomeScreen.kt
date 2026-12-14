package app.folio.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import app.folio.AppContainer
import app.folio.data.user.EventType
import app.folio.data.user.LibraryBook
import app.folio.recommend.HomeShelves
import app.folio.recommend.Recommender
import app.folio.ui.Navigator
import app.folio.ui.appContainer
import app.folio.ui.components.BookCover
import app.folio.ui.components.CoverShelf
import app.folio.ui.components.LargeTitle
import app.folio.ui.components.MoreButton
import app.folio.ui.components.SectionHeader
import app.folio.ui.components.sharedBook
import app.folio.ui.rememberCoverTint
import app.folio.ui.theme.Folio
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import app.folio.goals.GoalsSheet
import app.folio.goals.LookBack
import app.folio.goals.ReadingGoalsCard
import app.folio.goals.WeekInReadingCard
import app.folio.goals.YearInReadingCard
import app.folio.goals.dueLookBack
import app.folio.goals.weekInReading
import app.folio.goals.yearInReading
import java.time.LocalDate
import kotlinx.coroutines.flow.drop
import androidx.core.content.edit
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

class HomeViewModel(private val container: AppContainer) : ViewModel() {
    val continueReading: StateFlow<List<LibraryBook>> = container.db.library().observeContinue()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** Every book in the library, for the Year in Reading covers. */
    val library: StateFlow<List<LibraryBook>> = container.db.library().observeRecent()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val _shelves = MutableStateFlow<HomeShelves?>(null)
    val shelves: StateFlow<HomeShelves?> = _shelves.asStateFlow()

    init {
        // Rebuild when reading signals change (finished a book, "not interested"...) or the catalog updates.
        viewModelScope.launch {
            container.db.events().observeAll()
                .map { events -> events.count { it.type in STRONG_SIGNALS } }
                .distinctUntilChanged()
                .collect { refresh() }
        }
        viewModelScope.launch { container.catalog.version.collect { if (it != null) refresh() } }
        viewModelScope.launch { container.recommendationsResetAt.drop(1).collect { refresh() } }
    }

    private suspend fun refresh() {
        _shelves.value = runCatching { container.homeFeed.build() }.getOrNull() ?: _shelves.value
    }


    private companion object {
        /** Signals that should change Home right away. Reading time and opens wait for the next day. */
        val STRONG_SIGNALS = setOf(EventType.FINISHED, EventType.WANT_TO_READ, EventType.MORE_LIKE_THIS, EventType.NOT_INTERESTED)
    }
}

@Composable
fun HomeScreen(navigator: Navigator, onBrowseLibrary: () -> Unit, onTopChange: (HomeTop) -> Unit = {}) {
    val container = appContainer()
    val banner by container.settings.banner.collectAsStateWithLifecycle()
    val listState = rememberLazyListState()
    ReportHomeTop(listState, hasBanner = banner != null, onChange = onTopChange)
    val vm: HomeViewModel = viewModel { HomeViewModel(container) }
    val continueReading by vm.continueReading.collectAsStateWithLifecycle()
    val shelves by vm.shelves.collectAsStateWithLifecycle()
    var menu by remember { mutableStateOf(false) }
    val goals = container.goals
    val goalSettings by goals.settings.collectAsStateWithLifecycle()
    val summary by goals.summary.collectAsStateWithLifecycle()
    val events by goals.events.collectAsStateWithLifecycle()
    val breaks by goals.breaks.collectAsStateWithLifecycle()
    val pdfIds by goals.pdfBookIds.collectAsStateWithLifecycle()
    val seenLookBacks by goals.seenLookBacks.collectAsStateWithLifecycle()
    val library by vm.library.collectAsStateWithLifecycle()
    var editGoals by remember { mutableStateOf(false) }
    // The week or year look-back due today, if there was reading in it and it wasn't hidden.
    val today = summary?.today
    val lookBack = remember(today, seenLookBacks, events, goalSettings, breaks, pdfIds) {
        val ev = events ?: return@remember null
        if (today == null || !goalSettings.enabled) return@remember null
        dueLookBack(today, seenLookBacks).firstNotNullOfOrNull { lb ->
            when (lb) {
                is LookBack.Year -> yearInReading(ev, goalSettings, lb.year, breaks, pdfIds.orEmpty()).takeIf { it.hasReading }?.let { lb to it }
                is LookBack.Week -> weekInReading(ev, goalSettings, lb.start, breaks, pdfIds.orEmpty()).takeIf { it.hasReading }?.let { lb to it }
            }
        }
    }

    val title: @Composable () -> Unit = {
        LargeTitle("Home") {
            Box {
                MoreButton({ menu = true }, "Home options")
                DropdownMenu(menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(
                        text = { Text("Settings") },
                        onClick = { menu = false; navigator.openSettings() },
                    )
                }
            }
        }
    }

    LazyColumn(Modifier.fillMaxSize(), state = listState, contentPadding = PaddingValues(bottom = 120.dp)) {
        // Keys keep each row's place and scroll position; content types let a shelf scrolling in
        // reuse the composition of one that scrolled out instead of building it from scratch.
        val photo = banner
        if (photo != null) {
            item(key = "banner", contentType = "banner") { HomeBanner(photo, listState, title) }
        } else {
            item(key = "title", contentType = "title") { title() }
        }

        if (continueReading.isNotEmpty()) {
            item(key = "continue-header", contentType = HEADER) { SectionHeader("Continue") }
            item(key = "continue", contentType = "continue") {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 20.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    items(continueReading, key = { it.id }) { book ->
                        ContinueCard(book) { navigator.openReader(book.id, cover = book.coverPath) }
                    }
                }
            }
        }

        val s0 = summary
        if (goalSettings.enabled && s0 != null) {
            item(key = "goals-header", contentType = HEADER) { SectionHeader("Reading Goals") }
            item(key = "goals", contentType = "goals") { ReadingGoalsCard(s0, onEdit = { editGoals = true }) }
            lookBack?.let { (lb, data) ->
                item(key = "look-back", contentType = "look-back") {
                    when (data) {
                        is app.folio.goals.WeekInReading -> WeekInReadingCard(data, onDismiss = { goals.dismissLookBack(lb.id) })
                        is app.folio.goals.YearInReading -> {
                            val books = remember(data, library) {
                                val byId = library.associateBy { it.id }
                                data.books.mapNotNull { f -> f.libraryBookId?.let(byId::get) ?: library.firstOrNull { it.catalogId != null && it.catalogId == f.catalogId } }
                            }
                            YearInReadingCard(data, books, onDismiss = { goals.dismissLookBack(lb.id) })
                        }
                    }
                }
            }
        }

        val s = shelves
        if (s != null) {
            item(key = "for-you-header", contentType = HEADER) {
                SectionHeader(
                    if (s.isPersonal) "For You" else "Start Here",
                    if (s.isPersonal) "Picked on this phone from what you read" else "Popular free classics to begin with",
                )
            }
            item(key = "for-you", contentType = SHELF) {
                val books = remember(s.forYou) { s.forYou.map { it.book } }
                val reasons = remember(s.forYou) { s.forYou.associate { it.book.id to it.reason.label() } }
                CoverShelf(books, onOpen = { navigator.openCatalogBook(it.id) }, caption = { book -> reasons[book.id] })
            }

            s.becauseYouRead?.let { (title, books) ->
                item(key = "because-header", contentType = HEADER) { SectionHeader("Because you read", title) }
                item(key = "because", contentType = SHELF) { CoverShelf(books, onOpen = { navigator.openCatalogBook(it.id) }) }
            }

            s.curated.forEach { (shelf, books) ->
                item(key = "curated-${shelf.title}", contentType = HEADER) { SectionHeader(shelf.title, shelf.subtitle) }
                item(key = "curated-books-${shelf.title}", contentType = SHELF) { CoverShelf(books, onOpen = { navigator.openCatalogBook(it.id) }) }
            }

            if (s.trending.isNotEmpty()) {
                item(key = "trending-header", contentType = HEADER) { SectionHeader("Trending This Week") }
                item(key = "trending", contentType = SHELF) { CoverShelf(s.trending, onOpen = { navigator.openCatalogBook(it.id) }) }
            }

            if (s.browse.isNotEmpty()) {
                item(key = "browse-header", contentType = HEADER) { SectionHeader("Browse") }
                item(key = "browse", contentType = "browse") { BrowseChips(s.browse, onOpen = navigator::openShelf) }
            }

            item(key = "privacy-note", contentType = "note") {
                Text(
                    "Recommendations are worked out on this phone from your reading. Nothing is sent anywhere.",
                    style = Folio.type.footnote,
                    color = Folio.colors.tertiaryLabel,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 24.dp),
                )
            }
        }
    }
    if (editGoals) summary?.let { s ->
        GoalsSheet(
            settings = goalSettings,
            summary = s,
            onChange = goals::setSettings,
            onRest = goals::takeRestDay,
            onUndoRest = goals::undoRestDay,
            onPause = goals::pause,
            onResume = goals::resume,
            onDismiss = { editGoals = false },
        )
    }
}

private const val HEADER = "header"
private const val SHELF = "shelf"

private fun Recommender.Reason.label(): String = when (this) {
    is Recommender.Reason.BecauseYouRead -> "Because you read $title"
    is Recommender.Reason.YouLike -> Recommender.tagLabel(tag)
    Recommender.Reason.Popular -> "Popular"
    is Recommender.Reason.Explore -> "Something different"
}

/** Wide card with the cover's colour behind it, like the top of Apple Books' Home. */
@Composable
private fun ContinueCard(book: LibraryBook, onOpen: () -> Unit) {
    val tint by rememberCoverTint(book.coverPath, Folio.colors.card)
    Row(
        Modifier
            .width(320.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(tint)
            .clickable(onClick = onOpen)
            .padding(16.dp),
        verticalAlignment = Alignment.Bottom,
    ) {
        BookCover(
            book.coverPath,
            book.title,
            book.author,
            modifier = Modifier.width(92.dp).sharedBook("book-${book.id}"),
        )
        Spacer(Modifier.width(16.dp))
        val onTint = if (tint == Folio.colors.card) Folio.colors.label else Color.White
        Column(Modifier.weight(1f)) {
            Text(book.title, style = Folio.type.headline, color = onTint, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(book.author, style = Folio.type.subheadline, color = onTint.copy(alpha = 0.75f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(12.dp))
            LinearProgressIndicator(
                progress = { book.progression.toFloat() },
                modifier = Modifier.fillMaxWidth().height(3.dp).clip(RoundedCornerShape(2.dp)),
                color = onTint,
                trackColor = onTint.copy(alpha = 0.25f),
                drawStopIndicator = {},
            )
            Spacer(Modifier.height(6.dp))
            Text("${(book.progression * 100).roundToInt()}%", style = Folio.type.caption, color = onTint.copy(alpha = 0.75f))
        }
    }
}

@Composable
private fun BrowseChips(shelves: List<String>, onOpen: (String) -> Unit) {
    FlowRow(
        Modifier.padding(horizontal = 20.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        shelves.forEach { tag ->
            Text(
                Recommender.tagLabel(tag),
                style = Folio.type.subheadline,
                color = Folio.colors.label,
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(Folio.colors.card)
                    .clickable { onOpen(tag) }
                    .padding(horizontal = 14.dp, vertical = 8.dp),
            )
        }
    }
}
