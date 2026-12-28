package app.folio.ui.insights

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import app.folio.AppContainer
import app.folio.goals.YearCard
import app.folio.goals.yearInReading
import app.folio.stats.ReadingStats
import app.folio.stats.formatMinutes
import app.folio.stats.readingStats
import app.folio.ui.Navigator
import app.folio.ui.appContainer
import app.folio.ui.theme.Folio
import java.time.format.TextStyle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class StatsViewModel(private val container: AppContainer) : ViewModel() {
    val stats: StateFlow<ReadingStats?> = combine(
        container.goals.events.filterNotNull(),
        container.db.library().observeRecent(),
        container.db.annotations().observeAllHighlights(),
        container.goals.today,
    ) { events, library, highlights, today ->
        readingStats(events, library, highlights, today)
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** Shares the same Year in Reading picture the Home card makes. */
    fun shareYear(context: android.content.Context) = viewModelScope.launch {
        val events = container.goals.events.value ?: return@launch
        val year = yearInReading(events, container.goals.settings.value, container.goals.today.value.year, container.goals.breaks.value)
        val books = container.db.library().all()
        val uri = kotlinx.coroutines.withContext(Dispatchers.IO) { YearCard.render(context, year, books) } ?: return@launch
        val send = android.content.Intent(android.content.Intent.ACTION_SEND)
            .setType("image/png")
            .putExtra(android.content.Intent.EXTRA_STREAM, uri)
            .addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
        context.startActivity(android.content.Intent.createChooser(send, "Share Your Year"))
    }
}

@Composable
fun StatsScreen(navigator: Navigator) {
    val container = appContainer()
    val vm: StatsViewModel = viewModel { StatsViewModel(container) }
    val stats by vm.stats.collectAsStateWithLifecycle()
    val context = LocalContext.current

    InsightScreen("Reading Stats", navigator) {
        val s = stats ?: return@InsightScreen
        if (s.isEmpty) {
            item { EmptyNote("Your stats fill in as you read. Open a book and they'll start here.") }
            return@InsightScreen
        }
        item(key = "week") { WeekChart(s) }
        item(key = "tiles") {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Tile(formatMinutes(s.minutesLast30), "Last 30 days", Modifier.weight(1f))
                Tile(s.averageOnReadingDays?.let { formatMinutes(it) } ?: "—", "Average reading day", Modifier.weight(1f))
            }
        }

        item(key = "year-head") { Heading("${s.year} So Far") }
        item(key = "year-tiles") {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Tile("${s.booksThisYear}", if (s.booksThisYear == 1) "Book finished" else "Books finished", Modifier.weight(1f))
                Tile(formatMinutes(s.minutesThisYear), "Reading time", Modifier.weight(1f))
                Tile("${s.daysReadThisYear}", "Days read", Modifier.weight(1f))
            }
        }
        if (s.topBooks.isNotEmpty()) {
            item(key = "top-books") {
                Card {
                    Label("Most Read")
                    s.topBooks.forEach { b ->
                        Row(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable { navigator.openReader(b.book.id, cover = b.book.coverPath) }.padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(b.book.title, style = Folio.type.body, color = Folio.colors.label, maxLines = 1, modifier = Modifier.weight(1f))
                            Text(formatMinutes(b.minutes), style = Folio.type.footnote, color = Folio.colors.secondaryLabel)
                        }
                    }
                }
            }
        }
        if (s.topAuthors.isNotEmpty()) {
            item(key = "top-authors") {
                Card {
                    Label("Top Authors")
                    s.topAuthors.forEach { a ->
                        Row(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable { navigator.openAuthor(a.author) }.padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(a.author, style = Folio.type.body, color = Folio.colors.label, maxLines = 1, modifier = Modifier.weight(1f))
                            Text(
                                if (a.finished > 0) "${a.finished} finished" else formatMinutes(a.minutes),
                                style = Folio.type.footnote,
                                color = Folio.colors.secondaryLabel,
                            )
                        }
                    }
                }
            }
        }
        s.favouriteQuote?.let { q ->
            item(key = "quote") {
                Card {
                    Label("A Passage From Your Year")
                    Text("“${q.text}”", style = Folio.type.body.copy(fontStyle = FontStyle.Italic), color = Folio.colors.label)
                    q.book?.let { Text("— ${it.title}", style = Folio.type.footnote, color = Folio.colors.secondaryLabel, modifier = Modifier.padding(top = 6.dp)) }
                }
            }
        }
        item(key = "share") {
            Text(
                "Share Your Year",
                style = Folio.type.headline,
                color = Folio.colors.accent,
                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Folio.colors.card).clickable { vm.shareYear(context) }.padding(16.dp),
            )
        }
    }
}

@Composable
private fun WeekChart(s: ReadingStats) {
    val max = s.lastSevenDays.maxOf { it.minutes }.coerceAtLeast(1.0)
    val total = s.lastSevenDays.sumOf { it.minutes }
    // Read from the configuration, so the day names follow a change of language.
    val locale = LocalConfiguration.current.locales[0]
    Card {
        Label("Last 7 Days")
        Text(formatMinutes(total), style = Folio.type.title2, color = Folio.colors.label)
        Spacer(Modifier.height(12.dp))
        Row(
            Modifier.fillMaxWidth().height(120.dp).semantics {
                contentDescription = s.lastSevenDays.joinToString { "${it.day.dayOfWeek.getDisplayName(TextStyle.FULL, locale)} ${formatMinutes(it.minutes)}" }
            },
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.Bottom,
        ) {
            s.lastSevenDays.forEachIndexed { i, d ->
                Column(Modifier.weight(1f).fillMaxHeight().clearAndSetSemantics {}, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Bottom) {
                    val fraction = (d.minutes / max).toFloat().coerceIn(0.02f, 1f)
                    Box(Modifier.width(18.dp).weight(1f, fill = false).fillMaxHeight(fraction).clip(RoundedCornerShape(4.dp))
                        .background(if (i == s.lastSevenDays.lastIndex) Folio.colors.accent else Folio.colors.accent.copy(alpha = 0.45f)))
                    Spacer(Modifier.height(6.dp))
                    Text(d.day.dayOfWeek.getDisplayName(TextStyle.NARROW, locale), style = Folio.type.footnote, color = Folio.colors.secondaryLabel)
                }
            }
        }
    }
}

@Composable
private fun Tile(value: String, label: String, modifier: Modifier) {
    Column(modifier.clip(RoundedCornerShape(14.dp)).background(Folio.colors.card).padding(14.dp)) {
        Text(value, style = Folio.type.title3, color = Folio.colors.label, maxLines = 1)
        Text(label, style = Folio.type.footnote, color = Folio.colors.secondaryLabel)
    }
}

@Composable
internal fun Heading(text: String) {
    Text(text, style = Folio.type.title3, color = Folio.colors.label, modifier = Modifier.padding(top = 12.dp))
}

@Composable
internal fun Label(text: String) {
    Text(text.uppercase(), style = Folio.type.badge, color = Folio.colors.secondaryLabel, modifier = Modifier.padding(bottom = 6.dp))
}
