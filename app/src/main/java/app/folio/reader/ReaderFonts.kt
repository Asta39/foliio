package app.folio.reader

import android.content.res.AssetManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontStyle as ComposeFontStyle
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight as ComposeFontWeight
import kotlinx.collections.immutable.persistentListOf
import org.readium.navigator.web.common.FontFamilyDeclarations
import org.readium.navigator.web.common.FontStyle
import org.readium.navigator.web.reflowable.ReflowableWebConfiguration
import org.readium.r2.navigator.preferences.FontFamily

/**
 * The reader's typefaces. Book leaves the publisher's own fonts alone; the others ship with Folio
 * in assets/fonts as variable fonts (one upright and one italic file each), under the SIL Open
 * Font License. Each family's licence sits next to its files, as the licence requires.
 *
 * The phone's own serif and sans were the choices before these; they varied from phone to phone
 * and were rarely made for long reading.
 */
enum class ReaderFont(
    /** Saved in preferences, so never reuse or renumber. 1 and 2 used to be the phone's serif and sans. */
    val id: Int,
    val label: String,
    /** The CSS family the page asks for; null keeps the book's own fonts. */
    val family: String? = null,
    /** File name under assets/fonts, without "-Italic" or the extension. */
    internal val file: String? = null,
    /** The weights the variable font covers. */
    internal val weights: IntRange = 400..400,
) {
    Book(0, "Book"),
    Literata(1, "Literata", "Literata", "Literata", 200..900),
    SourceSerif(3, "Source Serif", "Source Serif 4", "SourceSerif4", 200..900),
    Inter(2, "Inter", "Inter", "Inter", 100..900);

    internal val upright get() = file?.let { "$FONT_FOLDER/$it.ttf" }
    internal val italic get() = file?.let { "$FONT_FOLDER/$it-Italic.ttf" }

    companion object {
        fun byId(id: Int): ReaderFont = entries.firstOrNull { it.id == id } ?: Book
    }
}

private const val FONT_FOLDER = "fonts"

/**
 * Tells Readium where the bundled fonts are, so a book page can use them.
 *
 * @param inUse the font the book opens with. Its upright file is preloaded, so the first page is
 *   laid out once, in the right font, rather than again when the font arrives. The others load
 *   when the reader picks them in the Aa sheet.
 */
internal fun readerWebConfiguration(inUse: ReaderFont) = ReflowableWebConfiguration(
    servedAssets = persistentListOf("$FONT_FOLDER/.*"),
    fontFamilyDeclarations = FontFamilyDeclarations {
        ReaderFont.entries.forEach { font ->
            val family = font.family ?: return@forEach
            addFontFamilyDeclaration(FontFamily(family)) {
                addFontFace {
                    addSource(font.upright!!, preload = font == inUse)
                    setFontStyle(FontStyle.NORMAL)
                    setFontWeight(font.weights)
                }
                addFontFace {
                    addSource(font.italic!!)
                    setFontStyle(FontStyle.ITALIC)
                    setFontWeight(font.weights)
                }
            }
        }
    },
)

/**
 * The same font for Compose text: the font's name in the Aa sheet, and a PDF's text view.
 * Null for [ReaderFont.Book], which has no font of its own.
 */
@Composable
fun ReaderFont.composeFamily(): androidx.compose.ui.text.font.FontFamily? {
    val assets = LocalContext.current.assets
    return remember(this, assets) { composeFamily(assets) }
}

private fun ReaderFont.composeFamily(assets: AssetManager): androidx.compose.ui.text.font.FontFamily? {
    val upright = upright ?: return null
    val italic = italic ?: return null
    // One variable file serves every weight: without a face per weight Compose fakes the bold.
    val faces = listOf(ComposeFontWeight.Normal, ComposeFontWeight.SemiBold, ComposeFontWeight.Bold).flatMap { weight ->
        val wght = FontVariation.Settings(FontVariation.weight(weight.weight))
        listOf(
            Font(upright, assets, weight, ComposeFontStyle.Normal, wght),
            Font(italic, assets, weight, ComposeFontStyle.Italic, wght),
        )
    }
    return androidx.compose.ui.text.font.FontFamily(faces)
}
