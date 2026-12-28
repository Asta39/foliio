package app.folio.ui.library

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import app.folio.AppContainer
import app.folio.data.user.LibraryBook
import app.folio.data.user.BookCollection
import app.folio.data.user.CollectionEntry
import androidx.room.withTransaction
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import kotlinx.coroutines.flow.map
import app.folio.ui.Navigator
import app.folio.ui.appContainer
import app.folio.ui.components.BookCover
import app.folio.ui.components.COVER_ASPECT
import app.folio.ui.components.LargeTitle
import app.folio.ui.components.MoreButton
import app.folio.ui.components.sharedBook
import app.folio.ui.theme.Folio
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

enum class LibrarySort(val label: String) { Recent("Recent"), Title("Title"), Author("Author") }

class LibraryViewModel(private val container: AppContainer) : ViewModel() {
    val sort = MutableStateFlow(LibrarySort.Recent)
    val importing = MutableStateFlow(false)
    /** The collection being shown, or null for every book. */
    val selected = MutableStateFlow<Long?>(null)

    val collections: StateFlow<List<BookCollection>> = container.db.collections().observeAll()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** Book id -> the collections it's in. */
    val membership: StateFlow<Map<Long, Set<Long>>> = container.db.collections().observeEntries()
        .map { entries -> entries.groupBy({ it.bookId }, { it.collectionId }).mapValues { it.value.toSet() } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())

    /** A book the reader just removed: hidden at once, deleted only once the Undo bar has gone. */
    val pendingRemoval = MutableStateFlow<LibraryBook?>(null)
    private var removalJob: kotlinx.coroutines.Job? = null

    private val visible = combine(container.db.library().observeRecent(), pendingRemoval) { list, gone ->
        if (gone == null) list else list.filter { it.id != gone.id }
    }

    val books: StateFlow<List<LibraryBook>> = combine(visible, sort, selected, membership) { list, s, sel, members ->
        val shown = if (sel == null) list else list.filter { sel in members[it.id].orEmpty() }
        when (s) {
            LibrarySort.Recent -> shown
            LibrarySort.Title -> shown.sortedBy { it.title.lowercase().removePrefix("the ") }
            LibrarySort.Author -> shown.sortedBy { it.author.substringAfterLast(' ').lowercase() }
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** Makes a collection, optionally with a first book in it, and shows it. */
    fun createCollection(name: String, firstBook: LibraryBook? = null) = viewModelScope.launch {
        val now = System.currentTimeMillis()
        val id = container.db.collections().insert(BookCollection(name = name.trim(), createdAt = now))
        firstBook?.let { container.db.collections().add(CollectionEntry(id, it.id, now)) }
        if (firstBook == null) selected.value = id
    }

    fun renameCollection(id: Long, name: String) = viewModelScope.launch { container.db.collections().rename(id, name.trim()) }

    /** Deletes the collection only; its books stay in the library. */
    fun deleteCollection(id: Long) = viewModelScope.launch {
        container.db.withTransaction {
            container.db.collections().clear(id)
            container.db.collections().deleteCollection(id)
        }
        if (selected.value == id) selected.value = null
    }

    fun setInCollection(book: LibraryBook, collectionId: Long, inside: Boolean) = viewModelScope.launch {
        if (inside) {
            container.db.collections().add(CollectionEntry(collectionId, book.id, System.currentTimeMillis()))
        } else {
            container.db.collections().remove(collectionId, book.id)
        }
    }

    fun import(uri: android.net.Uri, onError: (String) -> Unit) = viewModelScope.launch {
        importing.value = true
        container.books.import(uri)
            .onSuccess { if (it.alreadyInLibrary) onError("“${it.book.title}” is already in your library.") }
            .onFailure { onError(it.message ?: "Couldn't add this book") }
        importing.value = false
    }

    fun markFinished(book: LibraryBook) = viewModelScope.launch {
        if (container.books.markFinished(book)) container.goals.celebrate(book)
    }
    /**
     * Hides the book and offers Undo for a few seconds before deleting it. Removing a second book
     * finishes the first removal straight away. If the app is closed first, the book simply stays.
     */
    fun remove(book: LibraryBook) {
        commitRemoval()
        pendingRemoval.value = book
        removalJob = viewModelScope.launch {
            kotlinx.coroutines.delay(UNDO_WINDOW_MS)
            commitRemoval()
        }
    }

    fun undoRemove() {
        removalJob?.cancel()
        removalJob = null
        pendingRemoval.value = null
    }

    private fun commitRemoval() {
        removalJob?.cancel()
        removalJob = null
        val book = pendingRemoval.value ?: return
        pendingRemoval.value = null
        // The app scope, so leaving the Library doesn't cancel a delete the reader already let go.
        container.appScope.launch { container.books.remove(book) }
    }

    override fun onCleared() {
        // Leaving the screen: the Undo bar is gone, so the removal stands.
        commitRemoval()
    }

    companion object { const val UNDO_WINDOW_MS = 5_000L }
}

@Composable
fun LibraryScreen(navigator: Navigator, onBrowse: () -> Unit) {
    val container = appContainer()
    val vm: LibraryViewModel = viewModel { LibraryViewModel(container) }
    val books by vm.books.collectAsStateWithLifecycle()
    val sort by vm.sort.collectAsStateWithLifecycle()
    val importing by vm.importing.collectAsStateWithLifecycle()
    val collections by vm.collections.collectAsStateWithLifecycle()
    val membership by vm.membership.collectAsStateWithLifecycle()
    val selected by vm.selected.collectAsStateWithLifecycle()
    val pendingRemoval by vm.pendingRemoval.collectAsStateWithLifecycle()
    val current = collections.firstOrNull { it.id == selected }
    val context = LocalContext.current
    var menu by remember { mutableStateOf(false) }
    /** Which name dialog is open: a new collection (for a book, or none), or renaming one. */
    var naming by remember { mutableStateOf<NameDialog?>(null) }
    var choosingFor by remember { mutableStateOf<LibraryBook?>(null) }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.import(uri) { Toast.makeText(context, it, Toast.LENGTH_LONG).show() }
    }
    val openPicker = { picker.launch(arrayOf("application/epub+zip", "application/pdf")) }

    Box(Modifier.fillMaxSize()) {
    LazyVerticalGrid(
        columns = GridCells.Adaptive(150.dp),
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 120.dp),
        horizontalArrangement = Arrangement.spacedBy(20.dp),
        verticalArrangement = Arrangement.spacedBy(24.dp),
    ) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            LargeTitle(current?.name ?: "Library", inset = false) {
                if (importing) CircularProgressIndicator(Modifier.padding(10.dp).height(22.dp), strokeWidth = 2.dp)
                Box {
                    MoreButton({ menu = true }, "Library options")
                    DropdownMenu(menu, onDismissRequest = { menu = false }) {
                        DropdownMenuItem(text = { Text("Add Book or PDF from Files…") }, onClick = { menu = false; openPicker() })
                        DropdownMenuItem(text = { Text("New Collection…") }, onClick = { menu = false; naming = NameDialog.New(null) })
                        HorizontalDivider()
                        DropdownMenuItem(text = { Text("Highlights & Notes") }, onClick = { menu = false; navigator.openHighlights() })
                        DropdownMenuItem(text = { Text("Word List") }, onClick = { menu = false; navigator.openWords() })
                        DropdownMenuItem(text = { Text("Reading Stats") }, onClick = { menu = false; navigator.openStats() })
                        if (current != null) {
                            DropdownMenuItem(text = { Text("Rename Collection…") }, onClick = { menu = false; naming = NameDialog.Rename(current) })
                            DropdownMenuItem(
                                text = { Text("Delete Collection", color = Folio.colors.accent) },
                                onClick = { menu = false; vm.deleteCollection(current.id) },
                            )
                        }
                        HorizontalDivider()
                        LibrarySort.entries.forEach { option ->
                            DropdownMenuItem(
                                text = { Text(if (option == sort) "✓  ${option.label}" else "     ${option.label}") },
                                onClick = { menu = false; vm.sort.value = option },
                            )
                        }
                    }
                }
            }
        }

        item(span = { GridItemSpan(maxLineSpan) }) {
            CollectionChips(collections, selected, onSelect = { vm.selected.value = it }, onNew = { naming = NameDialog.New(null) })
        }

        if (books.isEmpty()) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                if (current != null) {
                    Text(
                        "No books in this collection yet. Use a book's ••• menu to add it.",
                        style = Folio.type.subheadline,
                        color = Folio.colors.secondaryLabel,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth().padding(top = 60.dp, start = 24.dp, end = 24.dp),
                    )
                } else {
                    EmptyLibrary(onImport = openPicker, onBrowse = onBrowse)
                }
            }
        }

        items(books, key = { it.id }, contentType = { "book" }) { book ->
            LibraryCell(
                book = book,
                current = current,
                onOpen = { navigator.openReader(book.id, cover = book.coverPath) },
                onAddToCollection = { choosingFor = book },
                onRemoveFromCurrent = { current?.let { vm.setInCollection(book, it.id, inside = false) } },
                onMarkFinished = { vm.markFinished(book) },
                onRemove = { vm.remove(book) },
            )
        }
    }

    pendingRemoval?.let { book ->
        UndoBar(
            text = "Removed “${book.title}”",
            onUndo = vm::undoRemove,
            modifier = Modifier.align(Alignment.BottomCenter).padding(start = 16.dp, end = 16.dp, bottom = 104.dp),
        )
    }
    }

    choosingFor?.let { book ->
        CollectionPicker(
            book = book,
            collections = collections,
            memberOf = membership[book.id].orEmpty(),
            onToggle = { id, inside -> vm.setInCollection(book, id, inside) },
            onNew = { choosingFor = null; naming = NameDialog.New(book) },
            onDismiss = { choosingFor = null },
        )
    }

    naming?.let { dialog ->
        NameCollectionDialog(
            title = if (dialog is NameDialog.Rename) "Rename Collection" else "New Collection",
            initial = (dialog as? NameDialog.Rename)?.collection?.name.orEmpty(),
            onSave = { name ->
                when (dialog) {
                    is NameDialog.New -> vm.createCollection(name, dialog.firstBook)
                    is NameDialog.Rename -> vm.renameCollection(dialog.collection.id, name)
                }
                naming = null
            },
            onDismiss = { naming = null },
        )
    }
}

/** The bar that offers to bring a removed book back. */
@Composable
private fun UndoBar(text: String, onUndo: () -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(Folio.colors.label)
            .semantics { liveRegion = androidx.compose.ui.semantics.LiveRegionMode.Polite }
            .padding(start = 16.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text, style = Folio.type.subheadline, color = Folio.colors.groupedBackground, maxLines = 1, modifier = Modifier.weight(1f))
        Text(
            "Undo",
            style = Folio.type.headline,
            color = Folio.colors.accent,
            modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable(role = Role.Button, onClick = onUndo).padding(horizontal = 12.dp, vertical = 10.dp),
        )
    }
}

private sealed interface NameDialog {
    data class New(val firstBook: LibraryBook?) : NameDialog
    data class Rename(val collection: BookCollection) : NameDialog
}

/** "All Books", one chip per collection, and a chip to make a new one. */
@Composable
private fun CollectionChips(collections: List<BookCollection>, selected: Long?, onSelect: (Long?) -> Unit, onNew: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Chip("All Books", selected == null) { onSelect(null) }
        collections.forEach { c -> Chip(c.name, selected == c.id) { onSelect(c.id) } }
        Chip("+ New Collection", false, quiet = true, onClick = onNew)
    }
}

@Composable
private fun Chip(label: String, selected: Boolean, quiet: Boolean = false, onClick: () -> Unit) {
    Text(
        label,
        style = Folio.type.subheadline.copy(fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal),
        color = when {
            selected -> Color.White
            quiet -> Folio.colors.accent
            else -> Folio.colors.label
        },
        maxLines = 1,
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(if (selected) Folio.colors.accent else Folio.colors.card)
            .clickable(role = Role.Tab, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp),
    )
}

@Composable
private fun CollectionPicker(
    book: LibraryBook,
    collections: List<BookCollection>,
    memberOf: Set<Long>,
    onToggle: (Long, Boolean) -> Unit,
    onNew: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Folio.colors.groupedBackground,
        title = { Text("Add to Collection", style = Folio.type.headline, color = Folio.colors.label) },
        text = {
            Column {
                Text(book.title, style = Folio.type.footnote, color = Folio.colors.secondaryLabel, maxLines = 1)
                Spacer(Modifier.height(8.dp))
                collections.forEach { c ->
                    val inside = c.id in memberOf
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable(role = Role.Checkbox) { onToggle(c.id, !inside) }.padding(vertical = 12.dp, horizontal = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(c.name, style = Folio.type.body, color = Folio.colors.label, modifier = Modifier.weight(1f))
                        if (inside) Text("✓", style = Folio.type.headline, color = Folio.colors.accent)
                    }
                }
                Text(
                    "New Collection…",
                    style = Folio.type.body,
                    color = Folio.colors.accent,
                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable(role = Role.Button, onClick = onNew).padding(vertical = 12.dp, horizontal = 4.dp),
                )
            }
        },
        confirmButton = { Text("Done", style = Folio.type.headline, color = Folio.colors.accent, modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable(onClick = onDismiss).padding(10.dp)) },
    )
}

@Composable
private fun NameCollectionDialog(title: String, initial: String, onSave: (String) -> Unit, onDismiss: () -> Unit) {
    var name by remember { mutableStateOf(initial) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Folio.colors.groupedBackground,
        title = { Text(title, style = Folio.type.headline, color = Folio.colors.label) },
        text = {
            Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(Folio.colors.card).padding(horizontal = 12.dp, vertical = 12.dp)) {
                if (name.isEmpty()) Text("Name", style = Folio.type.body, color = Folio.colors.tertiaryLabel)
                BasicTextField(
                    value = name,
                    onValueChange = { name = it.take(60) },
                    singleLine = true,
                    textStyle = Folio.type.body.copy(color = Folio.colors.label),
                    cursorBrush = SolidColor(Folio.colors.accent),
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { if (name.isNotBlank()) onSave(name) }),
                    modifier = Modifier.fillMaxWidth().focusRequester(focus),
                )
            }
        },
        dismissButton = { Text("Cancel", style = Folio.type.body, color = Folio.colors.accent, modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable(onClick = onDismiss).padding(10.dp)) },
        confirmButton = {
            Text(
                "Save",
                style = Folio.type.headline,
                color = if (name.isNotBlank()) Folio.colors.accent else Folio.colors.tertiaryLabel,
                modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable(enabled = name.isNotBlank()) { onSave(name) }.padding(10.dp),
            )
        },
    )
}

@Composable
private fun LibraryCell(
    book: LibraryBook,
    current: BookCollection?,
    onOpen: () -> Unit,
    onAddToCollection: () -> Unit,
    onRemoveFromCurrent: () -> Unit,
    onMarkFinished: () -> Unit,
    onRemove: () -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    Column {
        // Covers of different shapes sit on a common baseline, like books on a shelf.
        Box(Modifier.fillMaxWidth().aspectRatio(COVER_ASPECT), contentAlignment = Alignment.BottomCenter) {
            BookCover(
                book.coverPath,
                book.title,
                book.author,
                modifier = Modifier
                    .fillMaxWidth()
                    .sharedBook("book-${book.id}")
                    .clickable(onClick = onOpen)
                    .semantics { contentDescription = "${book.title} by ${book.author}" },
            )
        }
        Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            StatusLine(book, Modifier.weight(1f))
            Box {
                MoreButton({ menu = true }, "Options for ${book.title}", filled = false)
                DropdownMenu(menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(text = { Text("Add to Collection…") }, onClick = { menu = false; onAddToCollection() })
                    if (current != null) {
                        DropdownMenuItem(text = { Text("Remove from ${current.name}") }, onClick = { menu = false; onRemoveFromCurrent() })
                    }
                    if (book.finishedAt == null) {
                        DropdownMenuItem(text = { Text("Mark as Finished") }, onClick = { menu = false; onMarkFinished() })
                    }
                    DropdownMenuItem(text = { Text("Remove from Library", color = Folio.colors.accent) }, onClick = { menu = false; onRemove() })
                }
            }
        }
    }
}

/** "NEW" badge, reading progress, or "FINISHED" — the one line of text under each cover. */
@Composable
private fun StatusLine(book: LibraryBook, modifier: Modifier) {
    when {
        book.finishedAt != null -> Text("FINISHED", style = Folio.type.badge, color = Folio.colors.secondaryLabel, modifier = modifier)
        book.lastOpenedAt == null -> Box(modifier) {
            Text(
                "NEW",
                style = Folio.type.badge,
                color = androidx.compose.ui.graphics.Color.White,
                modifier = Modifier
                    .clip(RoundedCornerShape(4.dp))
                    .background(Folio.colors.accent)
                    .padding(horizontal = 6.dp, vertical = 2.dp),
            )
        }
        else -> Text("${(book.progression * 100).roundToInt()}%", style = Folio.type.footnote, color = Folio.colors.secondaryLabel, modifier = modifier)
    }
}

@Composable
private fun EmptyLibrary(onImport: () -> Unit, onBrowse: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().padding(top = 80.dp, start = 24.dp, end = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("Your library is empty", style = Folio.type.title3, color = Folio.colors.label)
        Spacer(Modifier.height(8.dp))
        Text(
            "Get free classics from Home, or add EPUB and PDF files you already have.",
            style = Folio.type.subheadline,
            color = Folio.colors.secondaryLabel,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(24.dp))
        PillButton("Browse Free Books", onBrowse, primary = true)
        Spacer(Modifier.height(10.dp))
        PillButton("Add from Files", onImport, primary = false)
    }
}

@Composable
fun PillButton(text: String, onClick: () -> Unit, primary: Boolean, modifier: Modifier = Modifier) {
    Text(
        text,
        style = Folio.type.headline,
        color = if (primary) androidx.compose.ui.graphics.Color.White else Folio.colors.accent,
        textAlign = TextAlign.Center,
        modifier = modifier
            .clip(RoundedCornerShape(50))
            .background(if (primary) Folio.colors.accent else Folio.colors.card)
            .clickable(onClick = onClick)
            .padding(horizontal = 28.dp, vertical = 13.dp),
    )
}
