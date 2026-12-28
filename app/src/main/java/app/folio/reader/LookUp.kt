package app.folio.reader

import android.app.SearchManager
import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.unit.dp
import androidx.core.text.HtmlCompat
import app.folio.data.Http
import app.folio.ui.theme.Folio
import app.folio.ui.theme.SerifDisplay
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

/** One part of speech for a word: "Noun" with its senses, most common first. */
data class WordSense(val partOfSpeech: String, val definitions: List<Definition>)

data class Definition(val text: String, val example: String?)

/**
 * Definitions from English Wiktionary (CC BY-SA), fetched when the reader taps Look Up.
 * Only the selected word is sent, nothing about the book or the reader.
 */
object Wiktionary {
    sealed interface Result {
        data class Found(val word: String, val senses: List<WordSense>) : Result
        data object NotFound : Result
        data object Offline : Result
    }

    suspend fun define(selection: String): Result = withContext(Dispatchers.IO) {
        val word = lookUpTerm(selection) ?: return@withContext Result.NotFound
        // Exact form first ("Paris", "I"), then lower case for a capitalised first word of a sentence.
        for (term in listOf(word, word.lowercase()).distinct()) {
            val body = try { fetch(term) } catch (_: IOException) { return@withContext Result.Offline } ?: continue
            val senses = parseDefinitions(body)
            if (senses.isNotEmpty()) return@withContext Result.Found(term, senses)
        }
        Result.NotFound
    }

    /** The page body, or null when Wiktionary has no entry. */
    private fun fetch(term: String): String? {
        val path = URLEncoder.encode(term.replace(' ', '_'), "UTF-8").replace("+", "%20")
        val connection = (URL("https://en.wiktionary.org/api/rest_v1/page/definition/$path").openConnection() as HttpURLConnection).apply {
            setRequestProperty("User-Agent", Http.userAgent)
            connectTimeout = 10_000
            readTimeout = 15_000
        }
        return try {
            when (connection.responseCode) {
                in 200..299 -> connection.inputStream.bufferedReader().use { it.readText() }
                404 -> null
                else -> throw IOException("HTTP ${connection.responseCode}")
            }
        } finally {
            connection.disconnect()
        }
    }

    /** English senses only, at most four per part of speech, with markup removed. */
    fun parseDefinitions(json: String): List<WordSense> {
        val english = JSONObject(json).optJSONArray("en") ?: return emptyList()
        return (0 until english.length()).mapNotNull { i ->
            val entry = english.getJSONObject(i)
            val defs = entry.optJSONArray("definitions") ?: return@mapNotNull null
            val list = (0 until defs.length()).mapNotNull { j ->
                val d = defs.getJSONObject(j)
                val text = cleanDefinition(htmlToText(d.optString("definition")))
                if (text.isEmpty()) return@mapNotNull null
                val example = d.optJSONArray("examples")?.optString(0)?.let { cleanDefinition(htmlToText(it)) }?.takeIf { it.isNotEmpty() }
                Definition(text, example)
            }.take(4)
            if (list.isEmpty()) null else WordSense(entry.optString("partOfSpeech"), list)
        }
    }

    private fun htmlToText(html: String): String =
        HtmlCompat.fromHtml(html, HtmlCompat.FROM_HTML_MODE_COMPACT).toString()
}

/**
 * The word to look up from a selection: trimmed of the quotes and punctuation that a long-press
 * catches ("lantern," or “Home”), with possessive 's dropped. Phrases up to four words are kept
 * whole, since Wiktionary has entries like "in spite of"; anything longer is not a look-up.
 */
fun lookUpTerm(selection: String): String? {
    val words = selection.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
    if (words.isEmpty() || words.size > 4) return null
    val term = words.joinToString(" ")
        .trim { !it.isLetterOrDigit() }
        .replace(Regex("[’']s$"), "")
    return term.takeIf { it.isNotEmpty() }
}

/** Collapses whitespace and drops leftover empty brackets from removed usage labels. */
fun cleanDefinition(text: String): String =
    text.replace(Regex("\\(\\s*\\)"), "").replace(Regex("\\s+"), " ").trim()

/** An Apple-style Look Up card: the word, its senses, and ways to look further. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LookUpSheet(selection: String, onDismiss: () -> Unit, onFound: (word: String, sense: WordSense) -> Unit = { _, _ -> }) {
    val context = LocalContext.current
    var result by remember(selection) { mutableStateOf<Wiktionary.Result?>(null) }
    LaunchedEffect(selection) {
        val r = Wiktionary.define(selection)
        result = r
        // Every word found goes on the Word List, for review later.
        if (r is Wiktionary.Result.Found) r.senses.firstOrNull()?.let { onFound(r.word, it) }
    }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberBottomSheetState(SheetValue.Hidden, setOf(SheetValue.Hidden, SheetValue.Expanded)),
        containerColor = Folio.colors.groupedBackground,
    ) {
        Column(Modifier.fillMaxWidth().heightIn(max = 560.dp).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 28.dp)) {
            val shownWord = (result as? Wiktionary.Result.Found)?.word ?: lookUpTerm(selection) ?: selection.trim()
            Text(shownWord, style = Folio.type.title2.copy(fontFamily = SerifDisplay), color = Folio.colors.label)
            Spacer(Modifier.height(14.dp))

            when (val r = result) {
                null -> Box(Modifier.fillMaxWidth().padding(vertical = 28.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(Modifier.width(24.dp), strokeWidth = 2.dp, color = Folio.colors.secondaryLabel)
                }
                is Wiktionary.Result.Found -> Column(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Folio.colors.card).padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    r.senses.forEach { sense ->
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(sense.partOfSpeech.lowercase(), style = Folio.type.subheadline.copy(fontStyle = FontStyle.Italic), color = Folio.colors.secondaryLabel)
                            sense.definitions.forEachIndexed { i, d ->
                                Row {
                                    Text("${i + 1}", style = Folio.type.body, color = Folio.colors.secondaryLabel, modifier = Modifier.width(22.dp))
                                    Column {
                                        Text(d.text, style = Folio.type.body, color = Folio.colors.label)
                                        d.example?.let { Text(it, style = Folio.type.subheadline.copy(fontStyle = FontStyle.Italic), color = Folio.colors.secondaryLabel, modifier = Modifier.padding(top = 2.dp)) }
                                    }
                                }
                            }
                        }
                    }
                }
                Wiktionary.Result.NotFound -> Message("No definition found.")
                Wiktionary.Result.Offline -> Message("Definitions need an internet connection.")
            }

            Spacer(Modifier.height(14.dp))
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Folio.colors.card)) {
                LinkRow("Search the Web") {
                    val search = Intent(Intent.ACTION_WEB_SEARCH).putExtra(SearchManager.QUERY, shownWord)
                    runCatching { context.startActivity(search) }
                }
            }
            if (result is Wiktionary.Result.Found) {
                Text(
                    "Saved to your Word List · From Wiktionary, the free dictionary · CC BY-SA 4.0",
                    style = Folio.type.footnote,
                    color = Folio.colors.secondaryLabel,
                    modifier = Modifier.padding(top = 10.dp, start = 4.dp),
                )
            }
        }
    }
}

@Composable
private fun Message(text: String) {
    Text(text, style = Folio.type.body, color = Folio.colors.secondaryLabel, modifier = Modifier.padding(vertical = 12.dp, horizontal = 4.dp))
}

@Composable
private fun LinkRow(label: String, onClick: () -> Unit) {
    Text(
        label,
        style = Folio.type.body,
        color = Folio.colors.accent,
        modifier = Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick).padding(horizontal = 16.dp, vertical = 13.dp),
    )
}
