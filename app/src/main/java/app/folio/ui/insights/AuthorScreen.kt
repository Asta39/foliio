package app.folio.ui.insights

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.ui.layout.layout
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import app.folio.AppContainer
import app.folio.data.catalog.CatalogBook
import app.folio.data.user.LibraryBook
import app.folio.ui.Navigator
import app.folio.ui.appContainer
import app.folio.ui.components.CoverShelf
import app.folio.ui.theme.Folio
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** Whether a book's author line names this author ("Jane Austen" in "Jane Austen, Anna Smith"). */
internal fun writtenBy(authorLine: String, author: String): Boolean =
    authorLine.split(',', '&', ';').any { it.trim().equals(author.trim(), ignoreCase = true) }

class AuthorViewModel(container: AppContainer, private val author: String) : ViewModel() {
    val inLibrary: StateFlow<List<LibraryBook>> = container.db.library().observeRecent()
        .map { books -> books.filter { writtenBy(it.author, author) } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** Null while the catalog is being searched. */
    val catalog = MutableStateFlow<List<CatalogBook>?>(null)

    init {
        viewModelScope.launch {
            catalog.value = runCatching { container.catalog.search(author, limit = 120) }.getOrDefault(emptyList())
                .filter { writtenBy(it.author, author) }
        }
    }
}

/** Everything by one author: what's in the library, then the rest of the free catalog. */
@Composable
fun AuthorScreen(author: String, navigator: Navigator) {
    val container = appContainer()
    val vm: AuthorViewModel = viewModel(key = "author-$author") { AuthorViewModel(container, author) }
    val inLibrary by vm.inLibrary.collectAsStateWithLifecycle()
    val catalog by vm.catalog.collectAsStateWithLifecycle()
    val ownedCatalogIds = inLibrary.mapNotNull { it.catalogId }.toSet()

    InsightScreen(author, navigator) {
        if (inLibrary.isNotEmpty()) {
            item(key = "lib-head") { Heading("In Your Library") }
            inLibrary.forEach { b ->
                item(key = "lib-${b.id}") {
                    Card(Modifier.fillMaxWidth()) {
                        androidx.compose.material3.Text(
                            b.title,
                            style = Folio.type.body,
                            color = Folio.colors.label,
                            modifier = Modifier.fillMaxWidth().clickable { navigator.openReader(b.id, cover = b.coverPath) },
                        )
                    }
                }
            }
        }
        val more = catalog?.filter { it.id !in ownedCatalogIds }
        when {
            more == null -> Unit
            more.isNotEmpty() -> {
                item(key = "cat-head") { Heading(if (inLibrary.isEmpty()) "Free to Read" else "More by $author") }
                item(key = "cat") {
                    // The shelf brings its own side inset; pull it out to the screen edges.
                    androidx.compose.foundation.layout.Box(Modifier.layout { m, c ->
                        val p = m.measure(c.copy(maxWidth = c.maxWidth + 40.dp.roundToPx()))
                        layout(c.maxWidth, p.height) { p.place(-20.dp.roundToPx(), 0) }
                    }) {
                        CoverShelf(more, onOpen = { navigator.openCatalogBook(it.id) }, caption = { null })
                    }
                }
            }
            inLibrary.isEmpty() -> item { EmptyNote("No free books by $author in the catalog.") }
        }
    }
}

