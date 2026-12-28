package app.folio.ui.insights

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import app.folio.AppContainer
import app.folio.data.user.SavedWord
import app.folio.ui.Navigator
import app.folio.ui.appContainer
import app.folio.ui.components.MoreButton
import app.folio.ui.theme.Folio
import app.folio.words.reviewed
import app.folio.words.stage
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class WordsViewModel(private val container: AppContainer) : ViewModel() {
    val words: StateFlow<List<SavedWord>?> = container.db.words().observeAll()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** The words left in this review, or null while not reviewing. */
    val review = MutableStateFlow<List<SavedWord>?>(null)

    fun startReview() = viewModelScope.launch {
        review.value = container.db.words().due(System.currentTimeMillis())
    }

    fun answer(word: SavedWord, knew: Boolean) = viewModelScope.launch {
        val next = reviewed(word, knew, System.currentTimeMillis())
        container.db.words().schedule(word.id, next.box, next.dueAt)
        review.value = review.value?.drop(1)
    }

    fun endReview() { review.value = null }
    fun delete(word: SavedWord) = viewModelScope.launch { container.db.words().delete(word.id) }
}

@Composable
fun WordsScreen(navigator: Navigator) {
    val container = appContainer()
    val vm: WordsViewModel = viewModel { WordsViewModel(container) }
    val words by vm.words.collectAsStateWithLifecycle()
    val review by vm.review.collectAsStateWithLifecycle()

    review?.let { left ->
        ReviewScreen(left, onAnswer = vm::answer, onDone = vm::endReview)
        return
    }

    InsightScreen("Word List", navigator, subtitle = "Words you looked up while reading") {
        val list = words ?: return@InsightScreen
        if (list.isEmpty()) {
            item { EmptyNote("Select a word in a book and choose Look Up. It's saved here so you can review it later.") }
            return@InsightScreen
        }
        val now = System.currentTimeMillis()
        val due = list.count { it.dueAt <= now && it.box < SavedWord.MAX_BOX }
        item(key = "review") {
            Text(
                if (due > 0) "Review $due ${if (due == 1) "Word" else "Words"}" else "Nothing to review today",
                style = Folio.type.headline,
                color = if (due > 0) Color.White else Folio.colors.secondaryLabel,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(50))
                    .background(if (due > 0) Folio.colors.accent else Folio.colors.card)
                    .clickable(enabled = due > 0, role = Role.Button) { vm.startReview() }
                    .padding(vertical = 13.dp),
            )
        }
        items(list, key = { it.id }) { w -> WordRow(w, onDelete = { vm.delete(w) }) }
    }
}

@Composable
private fun WordRow(word: SavedWord, onDelete: () -> Unit) {
    var menu by remember { mutableStateOf(false) }
    Card {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.Bottom) {
                    Text(word.word, style = Folio.type.headline, color = Folio.colors.label)
                    word.partOfSpeech?.let { Text("  $it", style = Folio.type.footnote.copy(fontStyle = FontStyle.Italic), color = Folio.colors.secondaryLabel) }
                }
                Text(word.definition, style = Folio.type.subheadline, color = Folio.colors.label, maxLines = 3, modifier = Modifier.padding(top = 2.dp))
                Text(
                    listOfNotNull(stage(word), word.bookTitle).joinToString(" · "),
                    style = Folio.type.footnote,
                    color = Folio.colors.tertiaryLabel,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
            Box {
                MoreButton({ menu = true }, "Options for ${word.word}", filled = false)
                DropdownMenu(menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(text = { Text("Remove from Word List", color = Folio.colors.accent) }, onClick = { menu = false; onDelete() })
                }
            }
        }
    }
}

/** One card at a time: the word, then its meaning on tap, then "Knew It" or "Still Learning". */
@Composable
private fun ReviewScreen(left: List<SavedWord>, onAnswer: (SavedWord, Boolean) -> Unit, onDone: () -> Unit) {
    androidx.activity.compose.BackHandler(onBack = onDone)
    val word = left.firstOrNull()
    var revealed by remember(word?.id) { mutableStateOf(false) }
    Column(
        Modifier.fillMaxWidth().background(Folio.colors.background).fillMaxSize().statusBarsPadding().padding(20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(if (word == null) "" else "${left.size} left", style = Folio.type.footnote, color = Folio.colors.secondaryLabel, modifier = Modifier.weight(1f))
            Text("Done", style = Folio.type.headline, color = Folio.colors.accent, modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable(onClick = onDone).padding(10.dp))
        }
        Spacer(Modifier.height(40.dp))
        if (word == null) {
            Text("All done for today", style = Folio.type.title2, color = Folio.colors.label)
            Spacer(Modifier.height(8.dp))
            Text("Words you knew come back later; the others come back tomorrow.", style = Folio.type.subheadline, color = Folio.colors.secondaryLabel, textAlign = TextAlign.Center)
            return@Column
        }
        Column(
            Modifier.fillMaxWidth().heightIn(min = 260.dp).clip(RoundedCornerShape(20.dp)).background(Folio.colors.card)
                .clickable(enabled = !revealed, role = Role.Button) { revealed = true }.padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Text(word.word, style = Folio.type.largeTitle, color = Folio.colors.label, textAlign = TextAlign.Center)
            Spacer(Modifier.height(16.dp))
            if (revealed) {
                word.partOfSpeech?.let { Text(it, style = Folio.type.subheadline.copy(fontStyle = FontStyle.Italic), color = Folio.colors.secondaryLabel) }
                Text(word.definition, style = Folio.type.body, color = Folio.colors.label, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 6.dp))
                word.bookTitle?.let { Text("From $it", style = Folio.type.footnote, color = Folio.colors.tertiaryLabel, modifier = Modifier.padding(top = 12.dp)) }
            } else {
                Text("Tap to see the meaning", style = Folio.type.subheadline, color = Folio.colors.tertiaryLabel)
            }
        }
        Spacer(Modifier.height(20.dp))
        if (revealed) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                AnswerButton("Still Learning", primary = false, Modifier.weight(1f)) { onAnswer(word, false) }
                AnswerButton("Knew It", primary = true, Modifier.weight(1f)) { onAnswer(word, true) }
            }
        }
    }
}

@Composable
private fun AnswerButton(text: String, primary: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Text(
        text,
        style = Folio.type.headline,
        color = if (primary) Color.White else Folio.colors.accent,
        textAlign = TextAlign.Center,
        modifier = modifier.clip(RoundedCornerShape(50)).background(if (primary) Folio.colors.accent else Folio.colors.card)
            .clickable(role = Role.Button, onClick = onClick).padding(vertical = 13.dp),
    )
}

