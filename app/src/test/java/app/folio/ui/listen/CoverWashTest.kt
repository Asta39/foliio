package app.folio.ui.listen

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CoverWashTest {
    private fun solid(rgb: Int, n: Int = 100) = IntArray(n) { 0xFF000000.toInt() or rgb }

    /** Contrast of the label colour on [rgb] once veiled by [veil] (the same blend the screen does). */
    private fun contrastAfter(rgb: Int, veil: Float, dark: Boolean): Double {
        fun ch(shift: Int): Double {
            val c = (rgb shr shift and 0xFF) / 255.0
            return if (dark) c * (1 - veil) else c + (1 - c) * veil
        }
        val l = luminance(ch(16), ch(8), ch(0))
        return if (dark) 1.05 / (l + 0.05) else (l + 0.05) / 0.05
    }

    @Test fun darkCoverInDarkModeNeedsOnlyTheFloor() {
        assertEquals(0.22f, veilFor(solid(0x1A2B3C), dark = true), 0f)
    }

    @Test fun brightCoverInDarkModeIsVeiledUntilWhiteTextReads() {
        val veil = veilFor(solid(0xF2E6C8), dark = true)
        assertTrue(veil > 0.22f)
        assertTrue(contrastAfter(0xF2E6C8, veil, dark = true) >= 5.5)
        // And no more than it takes.
        assertTrue(contrastAfter(0xF2E6C8, veil - 0.02f, dark = true) < 5.5)
    }

    @Test fun darkCoverInLightModeIsVeiledUntilBlackTextReads() {
        val veil = veilFor(solid(0x2A1F5C), dark = false)
        assertTrue(contrastAfter(0x2A1F5C, veil, dark = false) >= 5.5)
    }

    @Test fun aFewOddPixelsDontDecideIt() {
        // 95% dark blue with a few bright specks: the specks don't force a heavy veil.
        val pixels = solid(0x102040, 100).also { for (i in 0 until 5) it[i] = 0xFFFFFFFF.toInt() }
        assertEquals(0.22f, veilFor(pixels, dark = true), 0f)
    }

    @Test fun saturateLeavesGreyAloneAndLiftsColour() {
        val grey = solid(0x808080, 1)
        saturate(grey, 1.35f)
        assertEquals(0xFF808080.toInt(), grey[0])
        val red = solid(0xB06060, 1)
        saturate(red, 1.35f)
        val r = red[0] shr 16 and 0xFF
        val g = red[0] shr 8 and 0xFF
        assertTrue(r > 0xB0 && g < 0x60)
    }
}
