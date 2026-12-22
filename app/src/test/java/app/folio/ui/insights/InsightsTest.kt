package app.folio.ui.insights

import app.folio.data.Backup
import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class InsightsTest {
    @Test fun authorMatchesOneOfSeveral() {
        assertTrue(writtenBy("Jane Austen, Anna Smith", "jane austen"))
        assertFalse(writtenBy("Jane Austenite", "Jane Austen"))
    }

    @Test fun backupEntriesCantEscapeTheFolder() {
        val root = File(System.getProperty("java.io.tmpdir"), "folio-restore-test").apply { mkdirs() }
        assertNotNull(Backup.safeTarget(root, "files/books/a.epub"))
        assertNull(Backup.safeTarget(root, "../evil.txt"))
        assertNull(Backup.safeTarget(root, "files/../../evil.txt"))
    }
}
