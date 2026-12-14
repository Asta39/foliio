package app.folio.ui.theme

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The reader's scroll fix (src/main/readium-css/folio-scroll-offset.js) repeats [layoutScale] in
 * JavaScript, because Readium converts its scroll offsets with the density AdaptiveScale enlarged.
 * If the two disagree, Read Aloud and search jump to the wrong place again.
 */
class AdaptiveScaleScriptTest {
    private val script = File("src/main/readium-css/folio-scroll-offset.js").readText()

    /** The script's scale for a window [w] × [h] dp, evaluated the way the script does it. */
    private fun scriptScale(w: Float, h: Float): Float {
        val m = Regex("""s=m>=(\d+)\?1:Math\.min\(Math\.max\(m/(\d+(?:\.\d+)?),1\),(\d+(?:\.\d+)?)\)""").find(script)
            ?: error("Scale formula not found in folio-scroll-offset.js")
        val (tablet, design, max) = m.destructured
        val shortest = minOf(w, h)
        return if (shortest >= tablet.toFloat()) 1f else (shortest / design.toFloat()).coerceIn(1f, max.toFloat())
    }

    @Test fun scriptScaleMatchesTheApp() {
        for ((w, h) in listOf(360f to 780f, 411f to 891f, 480f to 1040f, 592f to 1310f, 599f to 900f, 600f to 960f, 800f to 1280f)) {
            assertEquals("window $w × $h", layoutScale(minOf(w, h)), scriptScale(w, h), 0.0001f)
        }
    }

    @Test fun everyOffsetIsDividedByTheScale() {
        assertTrue(script.contains("return y/s"))
        assertTrue(script.contains("h*0.24)/s"))
    }
}
