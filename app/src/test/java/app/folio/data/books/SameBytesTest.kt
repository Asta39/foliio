package app.folio.data.books

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class SameBytesTest {
    @get:Rule val folder = TemporaryFolder()

    private fun file(name: String, bytes: ByteArray) = folder.newFile(name).apply { writeBytes(bytes) }

    @Test fun identicalFilesMatch() {
        val data = ByteArray(200_000) { (it * 31).toByte() } // spans several buffers
        assertTrue(sameBytes(file("a", data), file("b", data.copyOf())))
    }

    @Test fun oneByteDifferentLateInTheFileDoesNot() {
        val data = ByteArray(200_000) { (it * 7).toByte() }
        val other = data.copyOf().also { it[199_998] = (it[199_998] + 1).toByte() }
        assertFalse(sameBytes(file("a", data), file("b", other)))
    }

    @Test fun differentSizesDoNot() {
        assertFalse(sameBytes(file("a", byteArrayOf(1, 2, 3)), file("b", byteArrayOf(1, 2))))
    }

    @Test fun emptyFilesMatch() {
        assertTrue(sameBytes(file("a", ByteArray(0)), file("b", ByteArray(0))))
    }
}
