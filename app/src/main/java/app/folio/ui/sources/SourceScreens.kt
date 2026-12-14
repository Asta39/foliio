package app.folio.ui.sources

import android.content.Intent
import android.widget.Toast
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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import app.folio.AppContainer
import app.folio.data.sources.BookSource
import app.folio.data.sources.OnlineBook
import app.folio.data.user.LibraryBook
import app.folio.ui.Navigator
import app.folio.ui.appContainer
import app.folio.ui.components.BookCover
import app.folio.ui.components.MoreButton
import app.folio.ui.components.SectionHeader
import app.folio.ui.components.sharedBook
import app.folio.ui.theme.Folio
import kotlin.math.roundToInt
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** The cover key a book from another library shares between its list, its page and the reader. */
internal fun OnlineBook.coverKey(): String = "web-" + webUrl.hashCode()

/** What a library's list shows while it loads, once it has, or when it couldn't. */
sealed interface Listing {
    data object Loading : Listing
    data class Loaded(val books: List<OnlineBook>, val more: Boolean = false) : Listing
    data class Failed(val message: String) : Listing
}

class SourceViewModel(private val container: AppContainer, val source: BookSource) : ViewModel() {
    val listing = MutableStateFlow<Listing>(if (source == BookSource.OAPEN) Listing.Loaded(emptyList()) else Listing.Loading)
    private var next: String? = null
    private var job: Job? = null

    init {
        if (source != BookSource.OAPEN) load()
    }

    fun load() {
        job?.cancel()
        listing.value = Listing.Loading
        job = viewModelScope.launch {
            listing.value = catching {
                when (source) {
                    BookSource.STANDARD_EBOOKS -> Listing.Loaded(container.sources.standardEbooks())
                    BookSource.WIKISOURCE -> Listing.Loaded(container.sources.wikisourceReady())
                    BookSource.UNGLUE -> container.sources.unglue().let { next = it.next; Listing.Loaded(it.books, more = it.next != null) }
                    BookSource.OAPEN -> Listing.Loaded(emptyList())
                }
            }.getOrElse { Listing.Failed(failureMessage(source, it)) }
        }
    }

    /** Unglue.it's next page, added to the end. */
    fun loadMore() {
        val shown = listing.value as? Listing.Loaded ?: return
        val url = next ?: return
        if (job?.isActive == true) return
        job = viewModelScope.launch {
            catching { container.sources.unglue(url) }.onSuccess { page ->
                next = page.next
                val seen = shown.books.mapTo(HashSet()) { it.webUrl }
                listing.value = Listing.Loaded(shown.books + page.books.filter { it.webUrl !in seen }, more = page.next != null)
            }.onFailure { listing.value = shown.copy(more = false) }
        }
    }

    fun search(query: String) {
        if (query.isBlank()) return
        job?.cancel()
        listing.value = Listing.Loading
        job = viewModelScope.launch {
            listing.value = catching { Listing.Loaded(container.sources.searchOapen(query)) }
                .getOrElse { Listing.Failed(failureMessage(source, it)) }
        }
    }
}

/**
 * What to tell the reader when a library fails. Only a network error is "couldn't reach": anything
 * else (an answer Folio couldn't read) says so, and goes to the log so it can be found.
 */
internal fun failureMessage(source: BookSource, error: Throwable): String {
    if (error is java.io.IOException) return "Couldn't reach ${source.label}. Check your connection and try again."
    android.util.Log.w("Folio", "Couldn't read ${source.label}'s answer", error)
    return "Folio couldn't read ${source.label}'s answer. Try again later."
}

/** [runCatching] that lets cancellation through, so a replaced request never reports a failure. */
internal inline fun <T> catching(block: () -> T): Result<T> =
    runCatching(block).onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }

/** One library's books as a cover grid. OAPEN, with 24,000 books and no useful order, starts with a search. */
@Composable
fun SourceScreen(sourceId: String, navigator: Navigator) {
    val source = BookSource.byId(sourceId) ?: return run { LaunchedEffect(Unit) { navigator.back() } }
    val container = appContainer()
    val vm: SourceViewModel = viewModel(key = "source-$sourceId") { SourceViewModel(container, source) }
    val listing by vm.listing.collectAsStateWithLifecycle()
    var query by rememberSaveable { mutableStateOf("") }
    var searched by rememberSaveable { mutableStateOf(false) }
    val keyboard = LocalSoftwareKeyboardController.current

    LazyVerticalGrid(
        columns = GridCells.Adaptive(104.dp),
        modifier = Modifier.fillMaxSize().background(Folio.colors.background),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 40.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            Column(Modifier.statusBarsPadding()) {
                BackArrow(navigator)
                Text(source.label, style = Folio.type.largeTitle, color = Folio.colors.label)
                Text(source.tagline, style = Folio.type.subheadline, color = Folio.colors.secondaryLabel)
                if (source == BookSource.OAPEN) {
                    Spacer(Modifier.height(16.dp))
                    SearchBox(query, { query = it }, "Search open-access books") {
                        keyboard?.hide()
                        searched = true
                        vm.search(query)
                    }
                }
            }
        }
        when (val l = listing) {
            Listing.Loading -> item(span = { GridItemSpan(maxLineSpan) }) { Spinner() }
            is Listing.Failed -> item(span = { GridItemSpan(maxLineSpan) }) {
                Problem(l.message) { if (source == BookSource.OAPEN) vm.search(query) else vm.load() }
            }
            is Listing.Loaded -> {
                if (l.books.isEmpty()) {
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        Text(
                            if (source == BookSource.OAPEN && !searched) "Over 24,000 academic books from university presses, free under open licences. Search by title, author or subject."
                            else "No books found.",
                            style = Folio.type.subheadline,
                            color = Folio.colors.secondaryLabel,
                        )
                    }
                }
                items(l.books, key = { it.webUrl }, contentType = { "cover" }) { book ->
                    Column(Modifier.clickable { navigator.openOnlineBook(book) }) {
                        BookCover(book.coverUrl, book.title, book.author, Modifier.fillMaxWidth().sharedBook(book.coverKey()))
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
                if (l.more) {
                    item(span = { GridItemSpan(maxLineSpan) }, key = "more-${l.books.size}") {
                        LaunchedEffect(l.books.size) { vm.loadMore() }
                        Spinner()
                    }
                }
            }
        }
    }
}

class OnlineBookViewModel(private val container: AppContainer, initial: OnlineBook) : ViewModel() {
    val book = MutableStateFlow(initial)
    /** OAPEN books are looked up for their file first. */
    val resolving = MutableStateFlow(initial.source == BookSource.OAPEN && initial.fileUrl == null)
    /** null = not downloading, otherwise 0..1. */
    val progress = MutableStateFlow<Float?>(null)

    @OptIn(ExperimentalCoroutinesApi::class)
    val owned: StateFlow<LibraryBook?> = book
        .flatMapLatest { b -> b.fileUrl?.let { container.db.library().observeBySourceUrl(it) } ?: flowOf(null) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    init {
        if (resolving.value) {
            viewModelScope.launch {
                runCatching { container.sources.withOapenFiles(initial) }.onSuccess { book.value = it }
                resolving.value = false
            }
        }
    }

    fun get(onReady: (Long) -> Unit, onError: (String) -> Unit) {
        if (progress.value != null) return
        viewModelScope.launch {
            progress.value = 0f
            container.books.download(book.value) { progress.value = it }
                .onSuccess { onReady(it.id) }
                .onFailure { onError("Couldn't download: ${it.message}") }
            progress.value = null
        }
    }
}

@Composable
fun OnlineBookScreen(json: String, navigator: Navigator) {
    val initial = remember(json) { OnlineBook.fromJson(json) } ?: return run { LaunchedEffect(Unit) { navigator.back() } }
    val container = appContainer()
    val vm: OnlineBookViewModel = viewModel(key = "online-${initial.webUrl}") { OnlineBookViewModel(container, initial) }
    val book by vm.book.collectAsStateWithLifecycle()
    val resolving by vm.resolving.collectAsStateWithLifecycle()
    val progress by vm.progress.collectAsStateWithLifecycle()
    val owned by vm.owned.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var menu by remember { mutableStateOf(false) }
    val openWeb = { context.startActivity(Intent(Intent.ACTION_VIEW, book.webUrl.toUri())) }

    LazyColumn(Modifier.fillMaxSize().background(Folio.colors.background), contentPadding = PaddingValues(bottom = 48.dp)) {
        item {
            Box(Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(Folio.colors.groupedBackground, Folio.colors.background)))) {
                Column(Modifier.statusBarsPadding().fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        BackArrow(navigator, topPadding = false)
                        Spacer(Modifier.weight(1f))
                        Box {
                            MoreButton({ menu = true }, "Book options")
                            DropdownMenu(menu, onDismissRequest = { menu = false }) {
                                DropdownMenuItem(text = { Text("View on ${book.source.label}") }, onClick = { menu = false; openWeb() })
                            }
                        }
                    }
                    BookCover(
                        model = book.coverUrl,
                        title = book.title,
                        author = book.author,
                        elevation = 16.dp,
                        modifier = Modifier.padding(top = 8.dp).width(190.dp).sharedBook(book.coverKey()),
                    )
                    Spacer(Modifier.height(20.dp))
                    Text(book.title, style = Folio.type.title2, color = Folio.colors.label, textAlign = TextAlign.Center, modifier = Modifier.padding(horizontal = 32.dp))
                    if (book.author.isNotBlank()) {
                        Spacer(Modifier.height(4.dp))
                        Text(book.author, style = Folio.type.subheadline, color = Folio.colors.secondaryLabel, textAlign = TextAlign.Center, modifier = Modifier.padding(horizontal = 32.dp))
                    }
                    Spacer(Modifier.height(20.dp))
                    val canGet = book.fileUrl != null
                    val label = when {
                        resolving -> "Checking…"
                        progress != null -> if (progress!! > 0f) "Downloading ${(progress!! * 100).roundToInt()}%" else "Downloading…"
                        owned != null && owned!!.progression > 0 -> "Continue"
                        owned != null -> "Read"
                        canGet -> "Get"
                        else -> "Read on ${book.source.label}"
                    }
                    Text(
                        label,
                        style = Folio.type.headline,
                        color = Color.White,
                        textAlign = TextAlign.Center,
                        modifier = Modifier
                            .padding(horizontal = 24.dp)
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(50))
                            .background(Folio.colors.accent)
                            .clickable(enabled = !resolving) {
                                val open = { id: Long -> navigator.openReader(id, book.coverKey(), book.coverUrl) }
                                val o = owned
                                when {
                                    o != null -> open(o.id)
                                    canGet -> vm.get(onReady = open) { Toast.makeText(context, it, Toast.LENGTH_LONG).show() }
                                    else -> openWeb()
                                }
                            }
                            .padding(vertical = 14.dp),
                    )
                    Spacer(Modifier.height(24.dp))
                }
            }
        }
        book.summary?.let { summary ->
            item { SectionHeader("About") }
            item {
                Text(summary, style = Folio.type.body, color = Folio.colors.secondaryLabel, modifier = Modifier.padding(horizontal = 20.dp))
            }
        }
        item {
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                HorizontalDivider(color = Folio.colors.separator)
                Spacer(Modifier.height(12.dp))
                val details = listOfNotNull(
                    book.year,
                    book.license?.let { "Licence: $it" },
                    if (book.format == "pdf") "PDF" else null,
                ).joinToString(" · ")
                if (details.isNotEmpty()) Text(details, style = Folio.type.footnote, color = Folio.colors.secondaryLabel)
                Text(book.source.about, style = Folio.type.footnote, color = Folio.colors.tertiaryLabel)
                if (!resolving && book.fileUrl == null) {
                    Text(
                        "${book.source.label} has no download of this book, only its page.",
                        style = Folio.type.footnote,
                        color = Folio.colors.tertiaryLabel,
                    )
                }
            }
        }
    }
}

/** A row for a book from another library, as in Search results. */
@Composable
fun OnlineResultRow(book: OnlineBook, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 20.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BookCover(book.coverUrl, book.title, book.author, Modifier.width(52.dp).sharedBook(book.coverKey()), elevation = 3.dp)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(book.title, style = Folio.type.headline, color = Folio.colors.label, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (book.author.isNotBlank()) Text(book.author, style = Folio.type.subheadline, color = Folio.colors.secondaryLabel, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(listOfNotNull(book.source.label, book.year).joinToString(" · "), style = Folio.type.caption, color = Folio.colors.tertiaryLabel)
        }
    }
}

@Composable
internal fun BackArrow(navigator: Navigator, modifier: Modifier = Modifier, topPadding: Boolean = true) {
    Icon(
        Icons.AutoMirrored.Filled.ArrowBack,
        contentDescription = "Back",
        tint = Folio.colors.accent,
        modifier = modifier.padding(top = if (topPadding) 8.dp else 0.dp).size(44.dp).clip(CircleShape).clickable { navigator.back() }.padding(10.dp),
    )
}

@Composable
internal fun Spinner() {
    Box(Modifier.fillMaxWidth().padding(vertical = 28.dp), contentAlignment = Alignment.Center) {
        CircularProgressIndicator(color = Folio.colors.secondaryLabel, strokeWidth = 2.dp, modifier = Modifier.size(24.dp))
    }
}

@Composable
internal fun Problem(message: String, onRetry: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(vertical = 20.dp)) {
        Text(message, style = Folio.type.subheadline, color = Folio.colors.secondaryLabel)
        Text(
            "Try Again",
            style = Folio.type.body,
            color = Folio.colors.accent,
            modifier = Modifier.padding(top = 4.dp).clickable(onClick = onRetry).padding(vertical = 8.dp),
        )
    }
}

@Composable
private fun SearchBox(value: String, onChange: (String) -> Unit, placeholder: String, onSearch: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Folio.colors.card).padding(horizontal = 10.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Filled.Search, contentDescription = null, tint = Folio.colors.secondaryLabel, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(8.dp))
        Box(Modifier.weight(1f)) {
            if (value.isEmpty()) Text(placeholder, style = Folio.type.body, color = Folio.colors.secondaryLabel)
            BasicTextField(
                value = value,
                onValueChange = onChange,
                singleLine = true,
                textStyle = Folio.type.body.copy(color = Folio.colors.label),
                cursorBrush = SolidColor(Folio.colors.accent),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { onSearch() }),
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}
