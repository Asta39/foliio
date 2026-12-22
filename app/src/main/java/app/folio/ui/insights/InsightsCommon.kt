package app.folio.ui.insights

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.folio.ui.Navigator
import app.folio.ui.sources.BackArrow
import app.folio.ui.theme.Folio

/** A pushed screen: back arrow, large title, then a scrolling column. */
@Composable
internal fun InsightScreen(title: String, navigator: Navigator, subtitle: String? = null, content: LazyListScope.() -> Unit) {
    LazyColumn(
        Modifier.fillMaxSize().background(Folio.colors.background),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 48.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item(key = "title") {
            Column(Modifier.statusBarsPadding().padding(bottom = 4.dp)) {
                BackArrow(navigator)
                Text(title, style = Folio.type.largeTitle, color = Folio.colors.label)
                subtitle?.let { Text(it, style = Folio.type.subheadline, color = Folio.colors.secondaryLabel) }
            }
        }
        content()
    }
}

/** A rounded card on the grouped background. */
@Composable
internal fun Card(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Column(modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Folio.colors.card).padding(16.dp)) { content() }
}

@Composable
internal fun EmptyNote(text: String) {
    Text(
        text,
        style = Folio.type.subheadline,
        color = Folio.colors.secondaryLabel,
        textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth().padding(top = 60.dp, start = 12.dp, end = 12.dp),
    )
}
