package app.folio.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AppUpdatesTest {
    private fun release(tag: String, apk: String? = "folio-$tag.apk", draft: Boolean = false, pre: Boolean = false, body: String = "") =
        """{"tag_name":"$tag","draft":$draft,"prerelease":$pre,"body":"$body","html_url":"https://github.com/Asta39/foliio/releases/tag/$tag",
            "assets":[${apk?.let { """{"name":"$it","size":28000000,"browser_download_url":"https://github.com/Asta39/foliio/releases/download/$tag/$it"}""" } ?: ""}]}"""

    @Test fun skipsTheCatalogSnapshotDraftsPreReleasesAndReleasesWithoutAnApk() {
        val json = "[" + listOf(
            """{"tag_name":"catalog-latest","draft":false,"prerelease":false,"assets":[{"name":"catalog.sqlite.gz","size":1,"browser_download_url":"x"}]}""",
            release("v0.4.0", draft = true),
            release("v0.3.0", pre = true),
            release("v0.2.5", apk = null),
            release("v0.2.0"),
        ).joinToString(",") + "]"
        val releases = AppUpdates.parse(json)
        assertEquals(listOf("0.2.0"), releases.map { it.version })
        assertEquals("https://github.com/Asta39/foliio/releases/download/v0.2.0/folio-v0.2.0.apk", releases.single().apkUrl)
        assertEquals(28_000_000L, releases.single().apkSize)
    }

    @Test fun picksTheNewestReleaseNewerThanThisOne() {
        val releases = AppUpdates.parse("[" + listOf(release("v0.9.0"), release("v0.10.0"), release("0.2.0")).joinToString(",") + "]")
        assertEquals("0.10.0", AppUpdates.newest(releases, "0.1.0")?.version)
        assertNull(AppUpdates.newest(releases, "0.10.0"))
        assertNull(AppUpdates.newest(emptyList(), "0.1.0"))
    }

    @Test fun prefersAUniversalApk() {
        val json = """[{"tag_name":"v1.0.0","assets":[
            {"name":"folio-arm64-v8a.apk","size":1,"browser_download_url":"arm"},
            {"name":"folio-1.0.0.apk","size":2,"browser_download_url":"universal"}]}]"""
        assertEquals("universal", AppUpdates.parse(json).single().apkUrl)
    }

    @Test fun comparesVersionsNumerically() {
        assertTrue(AppUpdates.isNewer("0.10.0", "0.9.2"))
        assertTrue(AppUpdates.isNewer("v1.0", "0.9.9"))
        assertTrue(AppUpdates.isNewer("0.1.1", "0.1.0"))
        assertFalse(AppUpdates.isNewer("0.1.0", "0.1.0"))
        assertFalse(AppUpdates.isNewer("0.1", "0.1.0"))
        assertFalse(AppUpdates.isNewer("0.0.9", "0.1.0"))
    }

    @Test fun releaseNotesBecomePlainText() {
        assertEquals(
            "What's new\n• Free libraries\n• A cover wash",
            AppUpdates.plainNotes("## What's new\n\n- **Free** libraries\n* A `cover` wash"),
        )
        assertEquals("one two…", AppUpdates.plainNotes("one two three", max = 10))
    }
}
