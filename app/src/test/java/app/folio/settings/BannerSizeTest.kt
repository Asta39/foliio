package app.folio.settings

import org.junit.Assert.assertEquals
import org.junit.Test

class BannerSizeTest {
    @Test fun aPhoneCameraPhotoShrinksToTheLongEdge() {
        // 4032 × 3024, a typical 12 MP photo.
        assertEquals(2048f / 4032f, bannerScale(4032, 3024), 0.0001f)
        assertEquals(2048f / 4032f, bannerScale(3024, 4032), 0.0001f) // portrait: same long side
    }

    @Test fun smallPhotosAreNeverEnlarged() {
        assertEquals(1f, bannerScale(1200, 800))
        assertEquals(1f, bannerScale(2048, 1000))
    }

    @Test fun sampleSizeHalvesOnlyWhileTheLongEdgeStaysBigEnough() {
        assertEquals(1, bannerSampleSize(3000, 2000)) // halving would give 1500, under 2048
        assertEquals(2, bannerSampleSize(4096, 3072))
        assertEquals(4, bannerSampleSize(8192, 6144))
        assertEquals(1, bannerSampleSize(800, 600))
    }

    @Test fun degenerateSizesDoNotCrash() {
        assertEquals(1f, bannerScale(0, 0))
        assertEquals(1, bannerSampleSize(0, 0))
    }
}
