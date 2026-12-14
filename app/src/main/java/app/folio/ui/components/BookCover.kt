package app.folio.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.folio.ui.theme.Folio
import app.folio.ui.theme.SerifDisplay
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import coil3.compose.AsyncImage
import coil3.compose.LocalPlatformContext
import coil3.memory.MemoryCache
import coil3.request.ImageRequest
import java.io.File

/** Covers sit on a 2:3 page, like a printed book. */
const val COVER_ASPECT = 2f / 3f

/**
 * A book cover the way Apple Books draws them: small corner radius, a soft shadow,
 * and a faint spine highlight on the left edge. Books without a cover get a generated one.
 *
 * @param model a local file path, an http(s) URL, or null.
 */
@Composable
fun BookCover(
    model: String?,
    title: String,
    author: String,
    modifier: Modifier = Modifier,
    elevation: Dp = 6.dp,
    corner: Dp = 4.dp,
) {
    val shape = RoundedCornerShape(corner)
    Box(
        modifier
            .aspectRatio(COVER_ASPECT)
            .shadow(elevation, shape, ambientColor = Folio.colors.coverShadow, spotColor = Folio.colors.coverShadow)
            .clip(shape)
            .drawWithCache {
                // Spine: light catch then a soft crease, over the first few percent of the width.
                // Built once per size, not on every frame.
                val spine = Brush.horizontalGradient(
                    0f to Color.White.copy(alpha = 0.18f),
                    0.025f to Color.Black.copy(alpha = 0.10f),
                    0.06f to Color.Transparent,
                    endX = size.width,
                )
                onDrawWithContent {
                    drawContent()
                    drawRect(spine)
                }
            },
    ) {
        if (model == null) {
            GeneratedCover(title, author)
        } else {
            val context = LocalPlatformContext.current
            val request = remember(model) {
                // One cache key for every size of a cover, so a cover already on screen somewhere
                // (a shelf, a book page) shows at once when it opens larger, while the sharper copy loads.
                val key = MemoryCache.Key(model)
                ImageRequest.Builder(context)
                    .data(if (model.startsWith("/")) File(model) else model)
                    .memoryCacheKey(key)
                    .placeholderMemoryCacheKey(key)
                    .build()
            }
            var failed by remember(model) { mutableStateOf(false) }
            if (failed) {
                GeneratedCover(title, author)
            } else {
                // AsyncImage, not SubcomposeAsyncImage: a second composition per cover makes long
                // shelves and grids drop frames. While loading, a cached copy of this cover (any size)
                // shows through placeholderMemoryCacheKey; failing that, a plain card shows, not the
                // generated cover, which would flash a different-looking book first.
                AsyncImage(
                    model = request,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    onError = { failed = true },
                    modifier = Modifier.fillMaxSize().background(Folio.colors.groupedBackground),
                )
            }
        }
    }
}

private val coverPalette = listOf(
    Color(0xFF3B4A5A), Color(0xFF6B3E3E), Color(0xFF2F5249), Color(0xFF5B4B73),
    Color(0xFF7A5C2E), Color(0xFF2E4A6B), Color(0xFF6B2E4A), Color(0xFF41553A),
)

@Composable
private fun GeneratedCover(title: String, author: String) {
    val base = coverPalette[(title.hashCode() and Int.MAX_VALUE) % coverPalette.size]
    Box(
        Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(base, base.copy(alpha = 0.85f).compositeOverBlack()))),
    ) {
        Column(
            Modifier.fillMaxSize().padding(horizontal = 10.dp, vertical = 14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Spacer(Modifier.weight(0.25f))
            Text(
                title,
                color = Color.White,
                fontFamily = SerifDisplay,
                fontWeight = FontWeight.SemiBold,
                fontSize = 15.sp,
                lineHeight = 18.sp,
                textAlign = TextAlign.Center,
                maxLines = 4,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(8.dp))
            Box(Modifier.fillMaxWidth(0.25f).height(1.dp).background(Color.White.copy(alpha = 0.5f)))
            Spacer(Modifier.weight(1f))
            Text(
                author.uppercase(),
                color = Color.White.copy(alpha = 0.8f),
                fontSize = 9.sp,
                letterSpacing = 1.sp,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

private fun Color.compositeOverBlack(): Color = Color(red * alpha, green * alpha, blue * alpha, 1f)
