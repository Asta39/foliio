package app.folio.reader

import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.folio.data.books.PdfDocument
import app.folio.ui.theme.Folio

/**
 * Turns a PDF page's text layer into paragraphs that wrap to the screen: words split across a
 * line with a hyphen are joined, lines inside a paragraph run together, and a short line that ends
 * a sentence (or a blank line) closes the paragraph.
 */
fun reflowPdfText(raw: String): List<String> {
    val lines = raw.replace("\r\n", "\n").replace('\r', '\n').split('\n').map { it.trim() }
    val typical = lines.filter { it.isNotEmpty() }.map { it.length }.sorted().let { if (it.isEmpty()) 0 else it[it.size * 3 / 4] }
    val paragraphs = mutableListOf<String>()
    val current = StringBuilder()
    fun close() { if (current.isNotBlank()) paragraphs += current.toString().replace(Regex("\\s+"), " ").trim(); current.clear() }
    for (line in lines) {
        if (line.isEmpty()) { close(); continue }
        when {
            current.isEmpty() -> current.append(line)
            // "exam-" + "ple" -> "example", but keep real hyphens like "well-known" on one line.
            current.endsWith("-") && line.first().isLowerCase() -> current.setLength(current.length - 1).also { current.append(line) }
            else -> current.append(' ').append(line)
        }
        val endsSentence = line.last() in ".!?:”\"'’"
        if (endsSentence && typical > 0 && line.length < typical * 0.8) close()
    }
    close()
    return paragraphs
}

/** PDF pages as plain text in the reader's theme, for small print on a phone. */
@RequiresApi(Build.VERSION_CODES.VANILLA_ICE_CREAM)
@Composable
fun PdfTextPages(
    document: PdfDocument,
    startPage: Int,
    theme: ReaderTheme,
    font: ReaderFont,
    fontScale: Double,
    onPageChanged: (Int) -> Unit,
    onToggleChrome: () -> Unit,
) {
    val list = rememberLazyListState(initialFirstVisibleItemIndex = startPage)
    LaunchedEffect(list) { snapshotFlow { list.firstVisibleItemIndex }.collect(onPageChanged) }
    val ink = Color(theme.text)
    // A PDF's text has no font of its own here, so Book means the reading serif.
    val family = (if (font == ReaderFont.Book) ReaderFont.Literata else font).composeFamily() ?: FontFamily.Serif
    LazyColumn(
        state = list,
        modifier = Modifier.fillMaxSize().background(Color(theme.background))
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onToggleChrome),
        contentPadding = PaddingValues(start = 24.dp, end = 24.dp, top = 72.dp, bottom = 96.dp),
    ) {
        items(document.pageCount) { index ->
            var paragraphs by remember(index) { mutableStateOf<List<String>?>(null) }
            LaunchedEffect(index) { paragraphs = reflowPdfText(document.pageText(index)) }
            Column(Modifier.fillMaxWidth().padding(bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Page ${index + 1}", style = Folio.type.footnote, color = ink.copy(alpha = 0.45f))
                when (val p = paragraphs) {
                    null -> Text("…", color = ink.copy(alpha = 0.4f))
                    emptyList<String>() -> Text("No text on this page. It may be a scan or a picture.", style = Folio.type.subheadline, color = ink.copy(alpha = 0.55f))
                    else -> SelectionContainer {
                        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            p.forEach { Text(it, color = ink, fontFamily = family, fontSize = (18 * fontScale).sp, lineHeight = (27 * fontScale).sp) }
                        }
                    }
                }
            }
        }
    }
}
