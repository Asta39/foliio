package app.folio.data.books

import app.folio.data.user.LibraryBook
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NeedsRepairTest {
    private val gutenberg = LibraryBook(
        title = "Frankenstein", author = "Mary Shelley", filePath = "/data/user/0/app.folio/files/books/pg84.epub",
        coverPath = "/data/user/0/app.folio/files/covers/pg84.jpg", source = "gutenberg", catalogId = 84, addedAt = 0,
    )
    private val imported = gutenberg.copy(source = "import", catalogId = null, filePath = "/x/books/0b1c.epub")

    @Test fun completeBooksNeedNothing() {
        assertFalse(needsRepair(gutenberg, fileHere = true, coverHere = true))
        assertFalse(needsRepair(imported, fileHere = true, coverHere = true))
    }

    @Test fun missingGutenbergBookCanBeDownloadedAgain() {
        assertTrue(needsRepair(gutenberg, fileHere = false, coverHere = false))
    }

    @Test fun missingBookFromAnotherLibraryCanBeDownloadedAgain() {
        val wikisource = imported.copy(source = "wikisource", sourceUrl = "https://ws-export.wmcloud.org/?format=epub&lang=en&page=Emma")
        assertTrue(needsRepair(wikisource, fileHere = false, coverHere = false))
        assertFalse(needsRepair(wikisource, fileHere = true, coverHere = true))
    }

    @Test fun missingImportCantBeFetched() {
        assertFalse(needsRepair(imported, fileHere = false, coverHere = false))
    }

    @Test fun missingCoverIsRemadeFromTheFile() {
        assertTrue(needsRepair(imported, fileHere = true, coverHere = false))
    }
}
