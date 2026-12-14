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
}

@Composable
fun SearchScreen(navigator: Navigator) {
    val container = appContainer()
    val vm: SearchViewModel = viewModel { SearchViewModel(container) }
    val query by vm.query.collectAsStateWithLifecycle()
    val results by vm.results.collectAsStateWithLifecycle()
    val shelves by produceState(emptyList<String>()) { value = container.catalog.topShelves(30) }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 120.dp)) {
        item { LargeTitle("Search") }
        item { SearchField(vm.queryState, isEmpty = query.isEmpty()) }
        if (query.isBlank()) {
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
            items(results, key = { it.id }) { book -> ResultRow(book) { navigator.openCatalogBook(book.id) } }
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
            // Newer books aren't public domain, so they're never in the catalog above.
            item(key = "open-library") { OpenLibraryCard(query.trim()) }
        }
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
private fun SearchField(state: TextFieldState, isEmpty: Boolean) {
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
        items(books, key = { it.id }) { book ->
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
