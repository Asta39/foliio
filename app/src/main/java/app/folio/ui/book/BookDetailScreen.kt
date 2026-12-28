package app.folio.ui.book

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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import app.folio.AppContainer
import app.folio.data.catalog.Audiobook
import app.folio.data.catalog.CatalogBook
import app.folio.data.user.EventType
import app.folio.data.user.LibraryBook
import app.folio.recommend.Recommender
import app.folio.ui.Navigator
import app.folio.ui.appContainer
import app.folio.ui.components.BookCover
import app.folio.ui.components.CoverShelf
import app.folio.ui.components.MoreButton
import app.folio.ui.components.SectionHeader
import app.folio.ui.components.sharedBook
import app.folio.ui.theme.Folio
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

class BookDetailViewModel(private val container: AppContainer, private val catalogId: Int) : ViewModel() {
    val book = MutableStateFlow<CatalogBook?>(null)
    val audiobook = MutableStateFlow<Audiobook?>(null)
    val similar = MutableStateFlow<List<CatalogBook>>(emptyList())
    /** null = not downloading, otherwise 0..1. */
    val progress = MutableStateFlow<Float?>(null)

    val owned: StateFlow<LibraryBook?> = container.db.library().observeByCatalogId(catalogId)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    val wantToRead: StateFlow<Boolean> = container.db.events().observeCatalogIdsWith(EventType.WANT_TO_READ)
        .map { catalogId in it }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    init {
        viewModelScope.launch {
            val b = container.catalog.book(catalogId) ?: return@launch
            book.value = b
            if (b.hasAudio) audiobook.value = container.catalog.audiobookFor(b.id)
            similar.value = container.homeFeed.moreLikeThis(b)
        }
    }

    fun get(onReady: (Long) -> Unit, onError: (String) -> Unit) {
        val b = book.value ?: return
        if (progress.value != null) return
        viewModelScope.launch {
            progress.value = 0f
            container.books.download(b) { progress.value = it }
                .onSuccess { onReady(it.id) }
                .onFailure { onError("Couldn't download: ${it.message}") }
            progress.value = null
        }
    }

    fun toggleWantToRead() = viewModelScope.launch {
        if (wantToRead.value) {
            container.db.events().deleteFor(EventType.WANT_TO_READ, catalogId)
        } else {
            container.books.record(EventType.WANT_TO_READ, catalogId)
        }
    }

    fun moreLikeThis() = viewModelScope.launch { container.books.record(EventType.MORE_LIKE_THIS, catalogId) }
    fun notInterested() = viewModelScope.launch { container.books.record(EventType.NOT_INTERESTED, catalogId) }
}

@Composable
fun BookDetailScreen(catalogId: Int, navigator: Navigator) {
    val container = appContainer()
    val vm: BookDetailViewModel = viewModel(key = "book-$catalogId") { BookDetailViewModel(container, catalogId) }
    val book by vm.book.collectAsStateWithLifecycle()
    val owned by vm.owned.collectAsStateWithLifecycle()
    val want by vm.wantToRead.collectAsStateWithLifecycle()
    val progress by vm.progress.collectAsStateWithLifecycle()
    val audiobook by vm.audiobook.collectAsStateWithLifecycle()
    val similar by vm.similar.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var menu by remember { mutableStateOf(false) }

    val openUrl = { url: String -> context.startActivity(Intent(Intent.ACTION_VIEW, url.toUri())) }

    LazyColumn(
        Modifier.fillMaxSize().background(Folio.colors.background),
        contentPadding = PaddingValues(bottom = 48.dp),
    ) {
        item {
            Box(
                Modifier
                    .fillMaxWidth()
                    .background(Brush.verticalGradient(listOf(Folio.colors.groupedBackground, Folio.colors.background))),
            ) {
                Column(Modifier.statusBarsPadding().fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Back",
                            tint = Folio.colors.accent,
                            modifier = Modifier.size(44.dp).clip(CircleShape).clickable { navigator.back() }.padding(10.dp),
                        )
                        Spacer(Modifier.weight(1f))
                        Box {
                            MoreButton({ menu = true }, "Book options")
                            DropdownMenu(menu, onDismissRequest = { menu = false }) {
                                DropdownMenuItem(text = { Text("More Like This") }, onClick = {
                                    menu = false; vm.moreLikeThis()
                                    Toast.makeText(context, "You'll see more books like this", Toast.LENGTH_SHORT).show()
                                })
                                DropdownMenuItem(text = { Text("Not Interested") }, onClick = {
                                    menu = false; vm.notInterested()
                                    Toast.makeText(context, "You'll see fewer books like this", Toast.LENGTH_SHORT).show()
                                    navigator.back()
                                })
                                book?.let { b ->
                                    DropdownMenuItem(text = { Text("View on Project Gutenberg") }, onClick = { menu = false; openUrl(b.webUrl) })
                                }
                            }
                        }
                    }
                    val b = book
                    BookCover(
                        model = b?.coverUrl,
                        title = b?.title ?: "",
                        author = b?.author ?: "",
                        elevation = 16.dp,
                        modifier = Modifier.padding(top = 8.dp).width(190.dp).sharedBook("cat-$catalogId"),
                    )
                    Spacer(Modifier.height(20.dp))
                    if (b != null) {
                        Text(b.title, style = Folio.type.title2, color = Folio.colors.label, textAlign = TextAlign.Center, modifier = Modifier.padding(horizontal = 32.dp))
                        Spacer(Modifier.height(4.dp))
                        // Tap the author for everything else by them.
                        Text(
                            b.author,
                            style = Folio.type.subheadline,
                            color = Folio.colors.accent,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.clip(androidx.compose.foundation.shape.RoundedCornerShape(6.dp))
                                .clickable(role = androidx.compose.ui.semantics.Role.Button) { navigator.openAuthor(b.author.split(',').first()) }
                                .padding(horizontal = 6.dp, vertical = 2.dp),
                        )
                    }
                    Spacer(Modifier.height(20.dp))
                    Row(Modifier.padding(horizontal = 24.dp), verticalAlignment = Alignment.CenterVertically) {
                        val label = when {
                            progress != null -> "Downloading ${(progress!! * 100).roundToInt()}%"
                            owned != null && (owned!!.progression > 0) -> "Continue"
                            owned != null -> "Read"
                            else -> "Get"
                        }
                        Text(
                            label,
                            style = Folio.type.headline,
                            color = Color.White,
                            textAlign = TextAlign.Center,
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(50))
                                .background(Folio.colors.accent)
                                .clickable {
                                    val o = owned
                                    // Grow the reader out of this page's cover.
                                    val open = { id: Long -> navigator.openReader(id, "cat-$catalogId", b?.coverUrl) }
                                    if (o != null) {
                                        open(o.id)
                                    } else {
                                        vm.get(onReady = open) { Toast.makeText(context, it, Toast.LENGTH_LONG).show() }
                                    }
                                }
                                .padding(vertical = 14.dp),
                        )
                        Spacer(Modifier.width(12.dp))
                        Box(
                            Modifier
                                .size(50.dp)
                                .clip(CircleShape)
                                .background(Folio.colors.card)
                                .clickable { vm.toggleWantToRead() },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                if (want) Icons.Filled.Check else Icons.Filled.Add,
                                contentDescription = if (want) "Remove from Want to Read" else "Add to Want to Read",
                                tint = Folio.colors.accent,
                            )
                        }
                    }
                    Spacer(Modifier.height(24.dp))
                }
            }
        }

        val b = book ?: return@LazyColumn

        audiobook?.let { a ->
            item {
                InfoRow(
                    title = "Audiobook",
                    detail = "Read by LibriVox volunteers · ${a.totalSeconds / 3600} h ${(a.totalSeconds % 3600) / 60} min",
                    onClick = { navigator.openListen(catalogId) },
                )
            }
        }

        if (b.subjects.isNotEmpty()) {
            item { SectionHeader("About") }
            item {
                Text(
                    b.subjects.joinToString(" · ") { Recommender.tagLabel("s:$it") }.ifBlank { "" },
                    style = Folio.type.body,
                    color = Folio.colors.secondaryLabel,
                    modifier = Modifier.padding(horizontal = 20.dp),
                )
            }
        }

        if (similar.isNotEmpty()) {
            item { SectionHeader("More Like This") }
            item { CoverShelf(similar, onOpen = { navigator.openCatalogBook(it.id) }) }
        }

        item {
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                HorizontalDivider(color = Folio.colors.separator)
                Spacer(Modifier.height(12.dp))
                Text(
                    "From Project Gutenberg. Public domain in the United States; check the copyright law where you live before downloading.",
                    style = Folio.type.footnote,
                    color = Folio.colors.tertiaryLabel,
                )
            }
        }
    }
}

@Composable
private fun InfoRow(title: String, detail: String, onClick: () -> Unit) {
    Row(
        Modifier
            .padding(horizontal = 20.dp, vertical = 6.dp)
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(Folio.colors.card)
            .clickable(onClick = onClick)
            .padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = Folio.type.headline, color = Folio.colors.label)
            Text(detail, style = Folio.type.footnote, color = Folio.colors.secondaryLabel)
        }
        Text("Listen", style = Folio.type.subheadline, color = Folio.colors.accent)
    }
}
