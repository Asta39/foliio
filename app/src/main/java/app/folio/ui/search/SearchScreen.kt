package app.folio.ui.search

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import android.net.Uri
import androidx.compose.foundation.layout.height
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import app.folio.AppContainer
import app.folio.data.catalog.CatalogBook
import app.folio.data.sources.BookSource
import app.folio.data.sources.OnlineBook
import app.folio.ui.sources.OnlineResultRow
import app.folio.ui.sources.Problem
import app.folio.ui.sources.Spinner
import app.folio.ui.sources.catching
import app.folio.ui.sources.failureMessage
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import app.folio.recommend.Recommender
import app.folio.ui.Navigator
import app.folio.ui.appContainer
import app.folio.ui.components.BookCover
import app.folio.ui.components.LargeTitle
import app.folio.ui.components.sharedBook
import app.folio.ui.theme.Folio
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn

@OptIn(FlowPreview::class, kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class SearchViewModel(private val container: AppContainer) : ViewModel() {
    val queryState = TextFieldState()
    val query: StateFlow<String> = snapshotFlow { queryState.text.toString() }
        .stateIn(viewModelScope, SharingStarted.Eagerly, "")

    /** Searches the offline catalog as you type: no network involved. */
    val results: StateFlow<List<CatalogBook>> = query
        .debounce(150)
        .mapLatest { q -> if (q.isBlank()) emptyList() else container.catalog.search(q) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** The other free libraries' answers to one search, by library; a library missing from [books] is still loading. */
    data class OnlineResults(
        val query: String,
        val books: Map<BookSource, List<OnlineBook>> = emptyMap(),
        /** A library whose search failed, with what to tell the reader. */
        val failed: Map<BookSource, String> = emptyMap(),
    ) {
        val loading: Boolean get() = ONLINE_SEARCH.any { it !in books && it !in failed }
    }

    val online = MutableStateFlow<OnlineResults?>(null)
    private var onlineJob: Job? = null

    /** Searches Wikisource and OAPEN. Only when asked: unlike the catalog, this goes over the network. */
    fun searchOnline() {
        val q = query.value.trim()
        if (q.length < 2) return
        onlineJob?.cancel()
        online.value = OnlineResults(q)
        onlineJob = viewModelScope.launch {
            ONLINE_SEARCH.forEach { source ->
                launch {
                    val found = catching {
                        when (source) {
                            BookSource.WIKISOURCE -> container.sources.searchWikisource(q)
                            else -> container.sources.searchOapen(q)
                        }
                    }
                    online.update { r ->
                        r?.takeIf { it.query == q }?.let {
                            found.fold({ books -> it.copy(books = it.books + (source to books)) }, { e -> it.copy(failed = it.failed + (source to failureMessage(source, e))) })
                        }
                    }
                }
            }
        }
    }

    companion object {
        /** The libraries with a search Folio can use. Unglue.it's ignores the query; Standard Ebooks' needs a membership. */
        val ONLINE_SEARCH = listOf(BookSource.WIKISOURCE, BookSource.OAPEN)
    }
}

@Composable
fun SearchScreen(navigator: Navigator) {
    val container = appContainer()
    val vm: SearchViewModel = viewModel { SearchViewModel(container) }
    val query by vm.query.collectAsStateWithLifecycle()
    val results by vm.results.collectAsStateWithLifecycle()
    val online by vm.online.collectAsStateWithLifecycle()
    val shelves by produceState(emptyList<String>()) { value = container.catalog.topShelves(30) }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 120.dp)) {
        item { LargeTitle("Search") }
        item { SearchField(vm.queryState, isEmpty = query.isEmpty(), onSearch = vm::searchOnline) }
        if (query.isBlank()) {
            item {
                Text(
                    "Free Libraries",
                    style = Folio.type.title3,
                    color = Folio.colors.label,
                    modifier = Modifier.padding(start = 20.dp, top = 24.dp, bottom = 4.dp),
                )
            }
            items(BookSource.entries, key = { "lib-" + it.id }) { source ->
                Column(Modifier.clickable { navigator.openSource(source) }) {
                    Column(Modifier.padding(horizontal = 20.dp, vertical = 10.dp)) {
                        Text(source.label, style = Folio.type.body, color = Folio.colors.accent)
                        Text(source.tagline, style = Folio.type.footnote, color = Folio.colors.secondaryLabel)
                    }
                    HorizontalDivider(Modifier.padding(start = 20.dp), color = Folio.colors.separator)
                }
            }
            item {
                Text(
                    "Browse",
                    style = Folio.type.title3,
                    color = Folio.colors.label,
                    modifier = Modifier.padding(start = 20.dp, top = 24.dp, bottom = 4.dp),
                )
            }
            items(shelves) { tag ->
                Column(Modifier.clickable { navigator.openShelf(tag) }) {
                    Text(
                        Recommender.tagLabel(tag),
                        style = Folio.type.body,
                        color = Folio.colors.accent,
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp),
                    )
                    HorizontalDivider(Modifier.padding(start = 20.dp), color = Folio.colors.separator)
                }
            }
        } else {
            items(results, key = { it.id }, contentType = { "result" }) { book -> ResultRow(book) { navigator.openCatalogBook(book.id) } }
            if (results.isEmpty()) {
                item {
                    Text(
                        "No matches in the free catalog.",
                        style = Folio.type.subheadline,
                        color = Folio.colors.secondaryLabel,
                        modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 20.dp),
                    )
                }
            }
            val shown = online?.takeIf { it.query == query.trim() }
            if (shown == null) {
                item(key = "online-ask") { MoreLibrariesCard(query.trim(), onSearch = vm::searchOnline) }
            } else {
                SearchViewModel.ONLINE_SEARCH.forEach { source ->
                    val books = shown.books[source]
                    item(key = "online-head-" + source.id) {
                        Text(
                            source.label,
                            style = Folio.type.title3,
                            color = Folio.colors.label,
                            modifier = Modifier.padding(start = 20.dp, top = 24.dp, bottom = 4.dp),
                        )
                    }
                    when {
                        source in shown.failed -> item(key = "online-fail-" + source.id) {
                            Box(Modifier.padding(horizontal = 20.dp)) { Problem(shown.failed.getValue(source), onRetry = vm::searchOnline) }
                        }
                        books == null -> item(key = "online-wait-" + source.id) { Spinner() }
                        books.isEmpty() -> item(key = "online-none-" + source.id) {
                            Text(
                                "No matches.",
                                style = Folio.type.subheadline,
                                color = Folio.colors.secondaryLabel,
                                modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                            )
                        }
                        else -> items(books, key = { "online-" + source.id + it.webUrl }, contentType = { "online" }) { book ->
                            OnlineResultRow(book) { navigator.openOnlineBook(book) }
                        }
                    }
                }
            }
            // Newer books aren't public domain, so they're never in the catalog above.
            item(key = "open-library") { OpenLibraryCard(query.trim()) }
        }
    }
}

/** Offers to search the other free libraries; nothing is sent until tapped. */
@Composable
private fun MoreLibrariesCard(query: String, onSearch: () -> Unit) {
    Column(
        Modifier
            .padding(start = 20.dp, end = 20.dp, top = 24.dp)
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(Folio.colors.groupedBackground)
            .padding(16.dp),
    ) {
        Text("Search more free libraries", style = Folio.type.headline, color = Folio.colors.label)
        Spacer(Modifier.height(4.dp))
        Text(
            "Wikisource has public-domain books proofread by volunteers; OAPEN has open-access academic books. Both download straight into Folio.",
            style = Folio.type.subheadline,
            color = Folio.colors.secondaryLabel,
        )
        Spacer(Modifier.height(14.dp))
        OpenLibraryButton("Search Wikisource and OAPEN for \u201c$query\u201d", primary = false, onClick = onSearch)
    }
}

/**
 * Sends the search to Open Library (run by the Internet Archive), which lists modern books and
 * lends some of them free with an account. Opens in the browser; nothing is sent until tapped.
 */
@Composable
private fun OpenLibraryCard(query: String) {
    val uriHandler = LocalUriHandler.current
    val encoded = Uri.encode(query)
    Column(
        Modifier
            .padding(start = 20.dp, end = 20.dp, top = 24.dp)
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(Folio.colors.groupedBackground)
            .padding(16.dp),
    ) {
        Text("Looking for a newer book?", style = Folio.type.headline, color = Folio.colors.label)
        Spacer(Modifier.height(4.dp))
        Text(
            "Folio's free library is public-domain books. Open Library lists newer ones and lends some free with an account.",
            style = Folio.type.subheadline,
            color = Folio.colors.secondaryLabel,
        )
        Spacer(Modifier.height(14.dp))
        OpenLibraryButton("Borrow free on Open Library", primary = true) {
            uriHandler.openUri("https://openlibrary.org/search?q=$encoded&mode=ebooks&has_fulltext=true")
        }
        Spacer(Modifier.height(8.dp))
        OpenLibraryButton("All results on Open Library", primary = false) {
            uriHandler.openUri("https://openlibrary.org/search?q=$encoded")
        }
    }
}

@Composable
private fun OpenLibraryButton(label: String, primary: Boolean, onClick: () -> Unit) {
    Text(
        label,
        style = Folio.type.body.copy(fontWeight = FontWeight.SemiBold),
        color = if (primary) Color.White else Folio.colors.accent,
        textAlign = TextAlign.Center,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(if (primary) Folio.colors.accent else Folio.colors.accent.copy(alpha = 0.12f))
            .clickable(role = Role.Button, onClick = onClick)
            .padding(vertical = 12.dp),
    )
}

@Composable
private fun SearchField(state: TextFieldState, isEmpty: Boolean, onSearch: () -> Unit) {
    Row(
        Modifier
            .padding(horizontal = 20.dp)
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(Folio.colors.card)
            .padding(horizontal = 10.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Filled.Search, contentDescription = null, tint = Folio.colors.secondaryLabel, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(8.dp))
        Box(Modifier.weight(1f)) {
            if (isEmpty) Text("Titles, authors, subjects", style = Folio.type.body, color = Folio.colors.secondaryLabel)
            BasicTextField(
                state = state,
                lineLimits = TextFieldLineLimits.SingleLine,
                textStyle = Folio.type.body.copy(color = Folio.colors.label),
                cursorBrush = SolidColor(Folio.colors.accent),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                onKeyboardAction = { onSearch() },
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
private fun ResultRow(book: CatalogBook, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BookCover(book.coverUrl, book.title, book.author, Modifier.width(52.dp).sharedBook("cat-${book.id}"), elevation = 3.dp)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(book.title, style = Folio.type.headline, color = Folio.colors.label, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(book.author, style = Folio.type.subheadline, color = Folio.colors.secondaryLabel, maxLines = 1)
            if (book.hasAudio) Text("Audiobook available", style = Folio.type.caption, color = Folio.colors.tertiaryLabel)
        }
    }
}

/** All books on one bookshelf/subject, as a cover grid. */
@Composable
fun ShelfScreen(tag: String, navigator: Navigator) {
    val container = appContainer()
    val books by produceState(emptyList<CatalogBook>(), tag) { value = container.catalog.byTag(tag, 300) }
    LazyVerticalGrid(
        columns = GridCells.Adaptive(104.dp),
        modifier = Modifier.fillMaxSize().background(Folio.colors.background),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 40.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            Column(Modifier.statusBarsPadding()) {
                Icon(
                    Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = "Back",
                    tint = Folio.colors.accent,
                    modifier = Modifier.padding(top = 8.dp).size(44.dp).clickable { navigator.back() }.padding(10.dp),
                )
                Text(
                    Recommender.tagLabel(tag),
                    style = Folio.type.largeTitle,
                    color = Folio.colors.label,
                )
            }
        }
        items(books, key = { it.id }, contentType = { "cover" }) { book ->
            Column(Modifier.clickable { navigator.openCatalogBook(book.id) }) {
                BookCover(book.coverUrl, book.title, book.author, Modifier.fillMaxWidth().sharedBook("cat-${book.id}"))
                Text(
                    book.title,
                    style = Folio.type.caption,
                    color = Folio.colors.label,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 6.dp),
                )
            }
        }
    }
}
