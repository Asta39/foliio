package app.folio.ui.theme

import org.junit.Assert.assertEquals
import org.junit.Test

class AdaptiveScaleTest {
    @Test
    fun phonesAtDefaultSizeAreNotScaled() {
        assertEquals(1f, layoutScale(411f), 0.001f)
        assertEquals(1f, layoutScale(360f), 0.001f) // smaller phones are never shrunk
    }

    @Test
    fun widePhonesScaleUpToFillTheScreen() {
        assertEquals(480f / 411f, layoutScale(480f), 0.001f)
        // 1080 px at density 292 (smallest display size) reports 592 dp: capped.
        assertEquals(MAX_SCALE, layoutScale(592f), 0.001f)
    }

    @Test
    fun tabletsKeepTheirSizeAndGetMoreColumnsInstead() {
        assertEquals(1f, layoutScale(600f), 0.001f)
        assertEquals(1f, layoutScale(800f), 0.001f)
    }
}
