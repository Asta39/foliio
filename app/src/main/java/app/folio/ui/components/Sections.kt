package app.folio.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.folio.data.catalog.CatalogBook
import app.folio.ui.icons.FolioIcons
import app.folio.ui.theme.Folio

/** Large serif title at the top of a tab, with optional trailing action. */
@Composable
fun LargeTitle(text: String, modifier: Modifier = Modifier, inset: Boolean = true, trailing: @Composable () -> Unit = {}) {
    Row(
        modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(start = if (inset) 20.dp else 0.dp, end = if (inset) 12.dp else 0.dp, top = 12.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text,
            style = Folio.type.largeTitle,
            color = Folio.colors.label,
            modifier = Modifier.weight(1f).semantics { heading() },
        )
        trailing()
    }
}

/** Round "…" button used for menus, 44dp touch target. */
@Composable
fun MoreButton(onClick: () -> Unit, contentDescription: String, modifier: Modifier = Modifier, filled: Boolean = true) {
    Box(
        modifier
            .size(44.dp)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .size(30.dp)
                .background(if (filled) Folio.colors.card else androidx.compose.ui.graphics.Color.Transparent, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(FolioIcons.MoreHorizontal, contentDescription, tint = Folio.colors.label, modifier = Modifier.size(18.dp))
        }
    }
}

/** Section header: bold title with a chevron, Apple Books style. */
@Composable
fun SectionHeader(title: String, subtitle: String? = null, onClick: (() -> Unit)? = null) {
    Column(
        Modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(start = 20.dp, end = 20.dp, top = 28.dp, bottom = 10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, style = Folio.type.title2, color = Folio.colors.label, modifier = Modifier.semantics { heading() })
            if (onClick != null) {
                Icon(
                    Icons.AutoMirrored.Filled.KeyboardArrowRight,
                    contentDescription = null,
                    tint = Folio.colors.secondaryLabel,
                )
            }
        }
        if (subtitle != null) {
            Text(subtitle, style = Folio.type.subheadline, color = Folio.colors.secondaryLabel)
        }
    }
}

/** A horizontal shelf of covers with title and an optional caption under each. */
@Composable
fun CoverShelf(
    books: List<CatalogBook>,
    onOpen: (CatalogBook) -> Unit,
    caption: (CatalogBook) -> String? = { it.author },
    coverWidth: androidx.compose.ui.unit.Dp = 120.dp,
) {
    LazyRow(
        contentPadding = PaddingValues(horizontal = 20.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        items(books, key = { it.id }, contentType = { "cover" }) { book ->
            Column(
                Modifier
                    .width(coverWidth)
                    .clickable { onOpen(book) },
            ) {
                BookCover(
                    model = book.coverUrl,
                    title = book.title,
                    author = book.author,
                    modifier = Modifier.fillMaxWidth().sharedBook("cat-${book.id}"),
                )
                Spacer(Modifier.height(8.dp))
                Text(book.title, style = Folio.type.footnote, color = Folio.colors.label, maxLines = 1, overflow = TextOverflow.Ellipsis)
                caption(book)?.let {
                    Text(it, style = Folio.type.caption, color = Folio.colors.secondaryLabel, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}
