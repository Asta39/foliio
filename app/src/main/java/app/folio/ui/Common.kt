package app.folio.ui

import android.graphics.BitmapFactory
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.produceState
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.palette.graphics.Palette
import app.folio.AppContainer
import app.folio.FolioApp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
fun appContainer(): AppContainer = (LocalContext.current.applicationContext as FolioApp).container

/**
 * A muted colour drawn from a cover, for tinting cards behind it (like the Continue card).
 * Falls back to [fallback] until the cover has been read, or when there's no cover.
 */
@Composable
fun rememberCoverTint(coverPath: String?, fallback: Color): State<Color> =
    produceState(fallback, coverPath) {
        if (coverPath == null) return@produceState
        value = withContext(Dispatchers.Default) {
            val bitmap = BitmapFactory.decodeFile(coverPath, BitmapFactory.Options().apply { inSampleSize = 4 })
                ?: return@withContext fallback
            val palette = Palette.from(bitmap).maximumColorCount(12).generate()
            val swatch = palette.darkMutedSwatch ?: palette.mutedSwatch ?: palette.dominantSwatch
            swatch?.let { Color(it.rgb) } ?: fallback
        }
    }
