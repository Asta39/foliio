package app.folio.ui.insights

import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import app.folio.AppContainer
import app.folio.data.user.Highlight
import app.folio.data.user.LibraryBook
import app.folio.ui.Navigator
import app.folio.ui.appContainer
import app.folio.ui.theme.Folio
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn

data class BookHighlights(val book: LibraryBook, val highlights: List<Highlight>)

class HighlightsViewModel(container: AppContainer) : ViewModel() {
    /** Highlights grouped by book, the book highlighted most recently first. */
    val groups: StateFlow<List<BookHighlights>?> = combine(
        container.db.annotations().observeAllHighlights(),
        container.db.library().observeRecent(),
    ) { highlights, books ->
        val byId = books.associateBy { it.id }
        highlights.groupBy { it.bookId }
            .mapNotNull { (id, list) -> byId[id]?.let { BookHighlights(it, list.sortedBy { h -> h.progression }) } }
            .sortedByDescending { g -> g.highlights.maxOf { it.createdAt } }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
}

/** Matches a highlight's text, its note or its book's title. */
internal fun BookHighlights.matching(query: String): BookHighlights? {
    val q = query.trim()
    if (q.isEmpty()) return this
    if (book.title.contains(q, ignoreCase = true) || book.author.contains(q, ignoreCase = true)) return this
    val hits = highlights.filter { it.text.contains(q, ignoreCase = true) || it.note.orEmpty().contains(q, ignoreCase = true) }
    return if (hits.isEmpty()) null else copy(highlights = hits)
}

@Composable
fun HighlightsScreen(navigator: Navigator) {
    val container = appContainer()
    val vm: HighlightsViewModel = viewModel { HighlightsViewModel(container) }
    val groups by vm.groups.collectAsStateWithLifecycle()
    var query by rememberSaveable { mutableStateOf("") }
    val context = LocalContext.current

    InsightScreen("Highlights & Notes", navigator) {
        val all = groups ?: return@InsightScreen
        if (all.isEmpty()) {
            item { EmptyNote("Select text in a book and choose Highlight. Everything you mark shows up here.") }
            return@InsightScreen
        }
        item(key = "search") {
            Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(Folio.colors.card).padding(12.dp)) {
                if (query.isEmpty()) Text("Search highlights and notes", style = Folio.type.body, color = Folio.colors.tertiaryLabel)
                BasicTextField(
                    query, { query = it }, singleLine = true,
                    textStyle = Folio.type.body.copy(color = Folio.colors.label),
                    cursorBrush = SolidColor(Folio.colors.accent),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
        val shown = all.mapNotNull { it.matching(query) }
        if (shown.isEmpty()) item { EmptyNote("Nothing matches “$query”.") }
        shown.forEach { group ->
            item(key = "book-${group.book.id}") {
                Heading(group.book.title)
                Text(group.book.author, style = Folio.type.footnote, color = Folio.colors.secondaryLabel)
            }
            items(group.highlights, key = { "h-${it.id}" }) { h ->
                Card(Modifier.clickable { navigator.openReader(group.book.id, cover = group.book.coverPath) }) {
                    Row(Modifier.height(androidx.compose.foundation.layout.IntrinsicSize.Min)) {
                        Box(Modifier.width(3.dp).fillMaxHeight().clip(RoundedCornerShape(2.dp)).background(Color(h.color)))
                        androidx.compose.foundation.layout.Column(Modifier.padding(start = 12.dp).weight(1f)) {
                            Text(h.text, style = Folio.type.body, color = Folio.colors.label)
                            h.note?.takeIf { it.isNotBlank() }?.let {
                                Text(it, style = Folio.type.subheadline.copy(fontStyle = FontStyle.Italic), color = Folio.colors.secondaryLabel, modifier = Modifier.padding(top = 6.dp))
                            }
                            Row(Modifier.padding(top = 8.dp)) {
                                h.chapter?.let { Text(it, style = Folio.type.footnote, color = Folio.colors.tertiaryLabel, maxLines = 1, modifier = Modifier.weight(1f)) }
                                    ?: Box(Modifier.weight(1f))
                                Text(
                                    "Share",
                                    style = Folio.type.footnote,
                                    color = Folio.colors.accent,
                                    modifier = Modifier.clip(RoundedCornerShape(6.dp)).clickable(role = Role.Button) {
                                        val text = "“${h.text.trim()}”\n— ${group.book.title}, ${group.book.author}"
                                        context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), "Share Highlight"))
                                    }.padding(horizontal = 6.dp, vertical = 2.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

