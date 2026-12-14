package app.folio.reader

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import app.folio.data.books.PdfDocument
import app.folio.data.user.Bookmark
import app.folio.data.user.Highlight
import app.folio.ui.icons.FolioIcons
import app.folio.ui.theme.SerifDisplay
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.items
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import kotlin.math.roundToInt
import app.folio.ui.theme.Folio
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem

private enum class ContentsTab(val label: String) { Contents("Contents"), Pages("Pages"), Bookmarks("Bookmarks"), Highlights("Highlights") }

/**
 * Contents, bookmarks and highlights. PDFs also get page thumbnails, shown first when the file
 * has no contents list of its own (scans and most exported documents).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ContentsSheet(
    entries: List<ContentsEntry>?,
    document: PdfDocument?,
    currentPage: Int,
    currentHref: String?,
    bookmarks: List<Bookmark>,
    highlights: List<Highlight>,
    bookTitle: String,
    bookAuthor: String?,
    onPick: (ContentsEntry) -> Unit,
    onPickBookmark: (Bookmark) -> Unit,
    onDeleteBookmark: (Bookmark) -> Unit,
    onPickHighlight: (Highlight) -> Unit,
    onDismiss: () -> Unit,
) {
    val hasList = !entries.isNullOrEmpty()
    val tabs = if (document != null) {
        listOfNotNull(ContentsTab.Contents.takeIf { hasList }, ContentsTab.Pages, ContentsTab.Bookmarks, ContentsTab.Highlights)
    } else {
        listOf(ContentsTab.Contents, ContentsTab.Bookmarks, ContentsTab.Highlights)
    }
    var tab by remember { mutableStateOf(tabs.first()) }
    // A PDF's outline loads after the sheet can open: start on Pages if it turns out to have none.
    LaunchedEffect(entries) { if (tab !in tabs) tab = tabs.first() }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberBottomSheetState(SheetValue.Hidden, setOf(SheetValue.Hidden, SheetValue.Expanded)),
        containerColor = Folio.colors.groupedBackground,
    ) {
        Column(Modifier.fillMaxWidth().fillMaxHeight(0.85f).padding(horizontal = 20.dp)) {
            Segmented(tabs.map { it.label }, tabs.indexOf(tab).coerceAtLeast(0)) { tab = tabs[it] }
            Spacer(Modifier.height(12.dp))
            when (tab) {
                ContentsTab.Pages -> document?.let { PageGrid(it, currentPage) { page -> onPick(ContentsEntry("", 0, page = page)) } }
                ContentsTab.Bookmarks -> BookmarkList(bookmarks, isPdf = document != null, onPickBookmark, onDeleteBookmark)
                ContentsTab.Highlights -> HighlightList(highlights, bookTitle, bookAuthor, isPdf = document != null, onPickHighlight)
                ContentsTab.Contents -> when {
                    entries == null -> Text("Loading…", style = Folio.type.body, color = Folio.colors.secondaryLabel)
                    !hasList -> Text("This book has no contents list.", style = Folio.type.body, color = Folio.colors.secondaryLabel)
                    else -> ContentsList(entries, currentPage, currentHref, onPick)
                }
            }
        }
    }
}

@Composable
private fun ContentsList(entries: List<ContentsEntry>, currentPage: Int, currentHref: String?, onPick: (ContentsEntry) -> Unit) {
    // The entry you're in: the last one that starts at or before where you are.
    val currentIndex = entries.indexOfLast { e ->
        (e.page != null && e.page <= currentPage) ||
            (e.link != null && currentHref != null && e.link.url().removeFragment().toString() == currentHref)
    }
    val list = rememberLazyListState(initialFirstVisibleItemIndex = (currentIndex - 3).coerceAtLeast(0))
    // Bold marks the top level only when there are levels to tell apart.
    val nested = entries.any { it.level > 0 }
    LazyColumn(state = list, contentPadding = PaddingValues(bottom = 24.dp)) {
        itemsIndexed(entries) { i, e ->
            val isCurrent = i == currentIndex
            Row(
                Modifier
                    .fillMaxWidth()
                    .clickable(role = Role.Button) { onPick(e) }
                    .padding(start = (e.level * 16).dp, top = 12.dp, bottom = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    e.title,
                    style = if (nested && e.level == 0) Folio.type.body.copy(fontWeight = FontWeight.SemiBold) else Folio.type.body,
                    color = if (isCurrent) Folio.colors.accent else Folio.colors.label,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                e.page?.let {
                    Text("${it + 1}", style = Folio.type.subheadline, color = Folio.colors.secondaryLabel, modifier = Modifier.padding(start = 12.dp))
                }
            }
            Box(Modifier.fillMaxWidth().padding(start = (e.level * 16).dp).height(0.5.dp).background(Folio.colors.separator))
        }
    }
}

@Composable
private fun EmptyNote(title: String, detail: String) {
    Column(Modifier.fillMaxWidth().padding(top = 48.dp, start = 12.dp, end = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(title, style = Folio.type.headline, color = Folio.colors.label)
        Spacer(Modifier.height(6.dp))
        Text(detail, style = Folio.type.subheadline, color = Folio.colors.secondaryLabel, textAlign = TextAlign.Center)
    }
}

@Composable
private fun BookmarkList(bookmarks: List<Bookmark>, isPdf: Boolean, onPick: (Bookmark) -> Unit, onDelete: (Bookmark) -> Unit) {
    if (bookmarks.isEmpty()) {
        EmptyNote("No Bookmarks", "Tap the bookmark at the top of a page to save your place.")
        return
    }
    LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
        items(bookmarks, key = { it.id }) { b ->
            Row(
                Modifier.fillMaxWidth().clickable(role = Role.Button) { onPick(b) }.padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(FolioIcons.BookmarkFilled, contentDescription = null, tint = Folio.colors.accent, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(b.label, style = Folio.type.body, color = Folio.colors.label, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(
                        (if (isPdf) "" else "${(b.progression * 100).roundToInt()}% · ") + shortDate(b.createdAt),
                        style = Folio.type.footnote,
                        color = Folio.colors.secondaryLabel,
                    )
                }
                Icon(
                    Icons.Filled.Clear,
                    contentDescription = "Delete bookmark",
                    tint = Folio.colors.tertiaryLabel,
                    modifier = Modifier.size(44.dp).clip(CircleShape).clickable(role = Role.Button) { onDelete(b) }.padding(12.dp),
                )
            }
            Box(Modifier.fillMaxWidth().padding(start = 30.dp).height(0.5.dp).background(Folio.colors.separator))
        }
    }
}

@Composable
private fun HighlightList(highlights: List<Highlight>, title: String, author: String?, isPdf: Boolean, onPick: (Highlight) -> Unit) {
    if (highlights.isEmpty()) {
        EmptyNote(
            "No Highlights",
            if (isPdf && !PdfDocument.canSelect) "Highlighting PDFs needs Android 15 or later."
            else "Press and hold on a word, drag to select a passage, then tap Highlight or Note.",
        )
        return
    }
    val context = LocalContext.current
    val markdown = { HighlightExport.markdown(title, author, highlights) }
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/markdown")) { uri ->
        uri ?: return@rememberLauncherForActivityResult
        runCatching { context.contentResolver.openOutputStream(uri)?.use { it.write(markdown().toByteArray()) } }
            .onSuccess { android.widget.Toast.makeText(context, "Highlights saved", android.widget.Toast.LENGTH_SHORT).show() }
            .onFailure { android.widget.Toast.makeText(context, "Couldn't save the file", android.widget.Toast.LENGTH_SHORT).show() }
    }
    var exportMenu by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().padding(bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        val notes = highlights.count { !it.note.isNullOrBlank() }
        Text(
            "${highlights.size} highlight${if (highlights.size == 1) "" else "s"}" + if (notes > 0) ", $notes note${if (notes == 1) "" else "s"}" else "",
            style = Folio.type.footnote,
            color = Folio.colors.secondaryLabel,
            modifier = Modifier.weight(1f),
        )
        Box {
            Row(
                Modifier.clip(RoundedCornerShape(50)).clickable(role = Role.Button) { exportMenu = true }
                    .semantics { contentDescription = "Export highlights" }.padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(FolioIcons.Share, contentDescription = null, tint = Folio.colors.accent, modifier = Modifier.size(17.dp))
                Spacer(Modifier.width(5.dp))
                Text("Export", style = Folio.type.subheadline.copy(fontWeight = FontWeight.SemiBold), color = Folio.colors.accent)
            }
            DropdownMenu(exportMenu, onDismissRequest = { exportMenu = false }) {
                DropdownMenuItem(text = { Text("Share…") }, onClick = {
                    exportMenu = false
                    val send = android.content.Intent(android.content.Intent.ACTION_SEND)
                        .setType("text/plain")
                        .putExtra(android.content.Intent.EXTRA_SUBJECT, "$title – Highlights")
                        .putExtra(android.content.Intent.EXTRA_TEXT, markdown())
                    context.startActivity(android.content.Intent.createChooser(send, "Export highlights"))
                })
                DropdownMenuItem(text = { Text("Save as File…") }, onClick = {
                    exportMenu = false
                    save.launch(HighlightExport.fileName(title))
                })
                DropdownMenuItem(text = { Text("Copy All") }, onClick = {
                    exportMenu = false
                    copyText(context, markdown())
                })
            }
        }
    }
    LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
        items(highlights, key = { it.id }) { h ->
            Row(Modifier.fillMaxWidth().clickable(role = Role.Button) { onPick(h) }.padding(vertical = 12.dp).height(IntrinsicSize.Min)) {
                Box(Modifier.width(4.dp).fillMaxHeight().clip(RoundedCornerShape(2.dp)).background(Color(h.color)))
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        listOfNotNull(h.chapter, shortDate(h.createdAt)).joinToString(" · "),
                        style = Folio.type.caption,
                        color = Folio.colors.secondaryLabel,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(3.dp))
                    Text(h.text, style = Folio.type.body.copy(fontFamily = SerifDisplay), color = Folio.colors.label, maxLines = 4, overflow = TextOverflow.Ellipsis)
                    h.note?.let {
                        Spacer(Modifier.height(6.dp))
                        Row(verticalAlignment = Alignment.Top) {
                            Icon(FolioIcons.Note, contentDescription = "Note", tint = Folio.colors.secondaryLabel, modifier = Modifier.size(15.dp).padding(top = 2.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(it, style = Folio.type.subheadline, color = Folio.colors.secondaryLabel, maxLines = 4, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
            Box(Modifier.fillMaxWidth().padding(start = 16.dp).height(0.5.dp).background(Folio.colors.separator))
        }
    }
}

private fun shortDate(millis: Long): String =
    java.text.DateFormat.getDateInstance(java.text.DateFormat.MEDIUM).format(java.util.Date(millis))

/**
 * Opened by tapping a highlight, or right after "Note" on a selection: change its colour,
 * write a note, copy, share or delete it.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HighlightSheet(
    highlight: Highlight,
    editNote: Boolean,
    onColor: (Int) -> Unit,
    onNote: (String) -> Unit,
    onDelete: () -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    var note by remember(highlight.id) { mutableStateOf(highlight.note.orEmpty()) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(editNote) { if (editNote) focus.requestFocus() }
    ModalBottomSheet(
        onDismissRequest = { onNote(note); onDismiss() },
        sheetState = rememberBottomSheetState(SheetValue.Hidden, setOf(SheetValue.Hidden, SheetValue.Expanded)),
        containerColor = Folio.colors.groupedBackground,
    ) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 24.dp).imePadding()) {
            Row(Modifier.height(IntrinsicSize.Min)) {
                Box(Modifier.width(4.dp).fillMaxHeight().clip(RoundedCornerShape(2.dp)).background(Color(highlight.color)))
                Spacer(Modifier.width(12.dp))
                Text(
                    highlight.text,
                    style = Folio.type.body.copy(fontFamily = SerifDisplay),
                    color = Folio.colors.label,
                    maxLines = 6,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.height(18.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                HighlightColors.forEach { c ->
                    val selected = c == highlight.color
                    Box(
                        Modifier
                            .size(34.dp)
                            .clip(CircleShape)
                            .background(Color(c))
                            .border(if (selected) 3.dp else 0.dp, if (selected) Folio.colors.label else Color.Transparent, CircleShape)
                            .clickable(role = Role.RadioButton) { onColor(c) }
                            .semantics { contentDescription = "Colour ${HighlightColors.indexOf(c) + 1}" },
                    )
                }
            }
            Spacer(Modifier.height(18.dp))
            Box(
                Modifier.fillMaxWidth().heightIn(min = 96.dp).clip(RoundedCornerShape(12.dp)).background(Folio.colors.label.copy(alpha = 0.07f)).padding(14.dp),
            ) {
                if (note.isEmpty()) Text("Add a note…", style = Folio.type.body, color = Folio.colors.tertiaryLabel)
                BasicTextField(
                    value = note,
                    onValueChange = { note = it },
                    textStyle = Folio.type.body.copy(color = Folio.colors.label),
                    cursorBrush = SolidColor(Folio.colors.accent),
                    modifier = Modifier.fillMaxWidth().focusRequester(focus),
                )
            }
            Spacer(Modifier.height(14.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                SheetAction("Copy", Modifier.weight(1f)) { copyText(context, highlight.text) }
                SheetAction("Share", Modifier.weight(1f)) { shareText(context, highlight.text, note) }
                SheetAction("Delete", Modifier.weight(1f), destructive = true) { onDelete() }
            }
            Spacer(Modifier.height(10.dp))
            Text(
                "Done",
                style = Folio.type.headline,
                color = Color.White,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(Folio.colors.accent)
                    .clickable(role = Role.Button) { onNote(note); onDismiss() }
                    .padding(vertical = 13.dp),
            )
        }
    }
}

@Composable
private fun SheetAction(label: String, modifier: Modifier, destructive: Boolean = false, onClick: () -> Unit) {
    Text(
        label,
        style = Folio.type.body.copy(fontWeight = FontWeight.SemiBold),
        color = if (destructive) Color(0xFFFF3B30) else Folio.colors.accent,
        textAlign = TextAlign.Center,
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(Folio.colors.label.copy(alpha = 0.07f))
            .clickable(role = Role.Button, onClick = onClick)
            .padding(vertical = 12.dp),
    )
}

fun copyText(context: android.content.Context, text: String) {
    val clipboard = context.getSystemService(android.content.ClipboardManager::class.java)
    clipboard.setPrimaryClip(android.content.ClipData.newPlainText("Passage", text))
}

fun shareText(context: android.content.Context, text: String, note: String? = null) {
    val body = "\u201C${text.trim()}\u201D" + (note?.takeIf { it.isNotBlank() }?.let { "\n\n$it" } ?: "")
    val send = android.content.Intent(android.content.Intent.ACTION_SEND).setType("text/plain").putExtra(android.content.Intent.EXTRA_TEXT, body)
    context.startActivity(android.content.Intent.createChooser(send, null))
}

@Composable
private fun Segmented(options: List<String>, selected: Int, onSelect: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(Folio.colors.background).padding(3.dp)) {
        options.forEachIndexed { i, label ->
            Text(
                label,
                style = Folio.type.subheadline.copy(fontWeight = if (i == selected) FontWeight.SemiBold else FontWeight.Normal),
                color = Folio.colors.label,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(8.dp))
                    .background(if (i == selected) Folio.colors.card else Color.Transparent)
                    .clickable(role = Role.Tab) { onSelect(i) }
                    .padding(vertical = 8.dp),
            )
        }
    }
}

@Composable
private fun PageGrid(document: PdfDocument, currentPage: Int, onPick: (Int) -> Unit) {
    val grid = rememberLazyGridState(initialFirstVisibleItemIndex = currentPage)
    LazyVerticalGrid(
        columns = GridCells.Adaptive(96.dp),
        state = grid,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        contentPadding = PaddingValues(bottom = 24.dp),
    ) {
        items(document.pageCount, key = { it }) { index ->
            var thumb by remember { mutableStateOf<Bitmap?>(null) }
            LaunchedEffect(index) { thumb = document.render(index, THUMB_PX) }
            Column(
                Modifier.clickable(role = Role.Button) { onPick(index) }.semantics { contentDescription = "Page ${index + 1}" },
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                val t = thumb
                Box(
                    Modifier
                        .fillMaxWidth()
                        .aspectRatio(t?.let { it.width / it.height.toFloat() } ?: 0.707f)
                        .background(Color.White)
                        .then(if (index == currentPage) Modifier.border(2.dp, Folio.colors.accent) else Modifier),
                ) {
                    if (t != null) Image(t.asImageBitmap(), null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    "${index + 1}",
                    style = Folio.type.caption,
                    color = if (index == currentPage) Folio.colors.accent else Folio.colors.secondaryLabel,
                )
            }
        }
    }
}

private const val THUMB_PX = 240

/** The search field that replaces the top bar while searching. */
@Composable
fun PdfSearchBar(
    query: String,
    placeholder: String,
    onQuery: (String) -> Unit,
    onFocus: () -> Unit,
    onDone: () -> Unit,
    ink: Color,
    field: Color,
    modifier: Modifier = Modifier,
) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    Row(modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Row(
            Modifier.weight(1f).height(40.dp).clip(RoundedCornerShape(10.dp)).background(field).padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Filled.Search, contentDescription = null, tint = ink.copy(alpha = 0.6f), modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                if (query.isEmpty()) Text(placeholder, style = Folio.type.body, color = ink.copy(alpha = 0.45f))
                BasicTextField(
                    value = query,
                    onValueChange = onQuery,
                    singleLine = true,
                    textStyle = Folio.type.body.copy(color = ink),
                    cursorBrush = SolidColor(Folio.colors.accent),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { onFocus() }),
                    modifier = Modifier.fillMaxWidth().focusRequester(focus).onFocusChanged { if (it.isFocused) onFocus() },
                )
            }
            if (query.isNotEmpty()) {
                Icon(
                    Icons.Filled.Clear,
                    contentDescription = "Clear search",
                    tint = ink.copy(alpha = 0.5f),
                    modifier = Modifier.size(28.dp).clip(CircleShape).clickable { onQuery("") }.padding(5.dp),
                )
            }
        }
        Text(
            "Done",
            style = Folio.type.body.copy(fontWeight = FontWeight.SemiBold),
            color = Folio.colors.accent,
            modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable(role = Role.Button, onClick = onDone).padding(horizontal = 10.dp, vertical = 8.dp),
        )
    }
}

/** The list of hits under the search field. */
@Composable
fun PdfSearchResults(search: BookSearch, ink: Color, background: Color, onPick: (Int) -> Unit, modifier: Modifier = Modifier) {
    val keyboard = LocalSoftwareKeyboardController.current
    Column(modifier.fillMaxSize().background(background).imePadding()) {
        val status = when {
            search.query.trim().length < 2 -> "Type at least two letters."
            search.running && search.results.isEmpty() -> "Searching…"
            search.results.isEmpty() -> "No results"
            search.running -> "${search.results.size} results so far…"
            search.results.size == 1 -> "1 result"
            else -> "${search.results.size} results"
        }
        Text(status, style = Folio.type.footnote, color = ink.copy(alpha = 0.6f), modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp))
        LazyColumn(contentPadding = PaddingValues(bottom = 32.dp)) {
            itemsIndexed(search.results) { i, m ->
                Column(
                    Modifier
                        .fillMaxWidth()
                        .clickable(role = Role.Button) { keyboard?.hide(); onPick(i) }
                        .padding(horizontal = 20.dp, vertical = 10.dp),
                ) {
                    Text(m.label, style = Folio.type.caption, color = ink.copy(alpha = 0.55f))
                    Spacer(Modifier.height(2.dp))
                    Text(
                        buildAnnotatedString {
                            append(m.before)
                            withStyle(SpanStyle(fontWeight = FontWeight.Bold, color = Folio.colors.accent)) { append(m.match) }
                            append(m.after)
                        },
                        style = Folio.type.subheadline,
                        color = ink,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Box(Modifier.fillMaxWidth().padding(start = 20.dp).height(0.5.dp).background(ink.copy(alpha = 0.12f)))
            }
        }
    }
}

/** "‹ 3 of 17 ›" under the page while a search hit is shown. */
@Composable
fun ResultStepper(search: BookSearch, ink: Color, backing: Color, onStep: (Int) -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier.clip(CircleShape).background(backing).padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            Icons.AutoMirrored.Filled.KeyboardArrowLeft,
            contentDescription = "Previous result",
            tint = ink.copy(alpha = if (search.selected > 0) 0.9f else 0.3f),
            modifier = Modifier.size(44.dp).clip(CircleShape).clickable(enabled = search.selected > 0) { onStep(search.selected - 1) }.padding(10.dp),
        )
        Text("${search.selected + 1} of ${search.results.size}", style = Folio.type.footnote, color = ink.copy(alpha = 0.8f))
        Icon(
            Icons.AutoMirrored.Filled.KeyboardArrowRight,
            contentDescription = "Next result",
            tint = ink.copy(alpha = if (search.selected < search.results.size - 1) 0.9f else 0.3f),
            modifier = Modifier
                .size(44.dp)
                .clip(CircleShape)
                .clickable(enabled = search.selected < search.results.size - 1) { onStep(search.selected + 1) }
                .padding(10.dp),
        )
    }
}
