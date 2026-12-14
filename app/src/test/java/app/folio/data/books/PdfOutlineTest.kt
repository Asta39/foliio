package app.folio.data.books

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Fixtures come from tools/testdata/make_outline_pdfs.py; Apple's PDFKit reads them the same way. */
class PdfOutlineTest {
    private fun fixture(name: String) = File(requireNotNull(javaClass.getResource("/pdf/$name")).toURI())

    private val expected = listOf(
        OutlineItem("Preface", 0, 0),
        OutlineItem("Part One", 1, 0),
        OutlineItem("Chapter 1", 2, 1), // named destination, through the /Names tree
        OutlineItem("Chapter 2: (the \\ middle)", 3, 1), // escaped literal string
        OutlineItem("Épilogue", 5, 0), // UTF-16 title
    )

    @Test
    fun readsClassicCrossReferenceTable() {
        assertEquals(expected, PdfOutline.read(fixture("classic.pdf")))
    }

    @Test
    fun readsCompressedObjectsAndXrefStream() {
        assertEquals(expected, PdfOutline.read(fixture("compressed.pdf")))
    }

    @Test
    fun damagedFileGivesNoOutlineInsteadOfCrashing() {
        assertTrue(PdfOutline.read(fixture("not-a-pdf.pdf")).isEmpty())
    }

    @Test
    fun pdfDocEncodingHasTypographicMarks() {
        // 0x85 is an en dash, 0x8D/0x8E curly quotes; Latin-1 would turn these into control characters.
        val bytes = byteArrayOf(0x76, 0x31, 0x20, 0x85.toByte(), 0x20, 0x8D.toByte(), 0x41, 0x8E.toByte())
        assertEquals("v1 \u2013 \u201CA\u201D", PdfOutline.pdfDocEncoding(bytes))
    }

    @Test
    fun pngUpPredictorUndoesRowDifferences() {
        val rows = byteArrayOf(2, 1, 2, 2, 1, 1) // two rows of 2 columns, filter "Up"
        assertEquals(listOf<Byte>(1, 2, 2, 3), PdfOutline.unPng(rows, 2).toList())
    }
}
