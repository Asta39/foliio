package app.folio.data.voice

import app.folio.reader.PiperTtsPreferences
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.readium.r2.shared.util.Language

class FolioVoicesTest {
    private fun zip(vararg entries: Pair<String, String>): ByteArrayInputStream {
        val bytes = ByteArrayOutputStream()
        ZipOutputStream(bytes).use { out ->
            entries.forEach { (name, text) ->
                out.putNextEntry(ZipEntry(name))
                out.write(text.toByteArray())
                out.closeEntry()
            }
        }
        return ByteArrayInputStream(bytes.toByteArray())
    }

    private fun tempFolder(): File = Files.createTempDirectory("folio-voices").toFile().apply { deleteOnExit() }

    @Test fun anEnglishVoiceReadsEnglishBooksHoweverTheySayIt() {
        listOf("en", "en-GB", "en_US", "EN", "eng").forEach {
            assertTrue(it, FolioVoices.speaks(FolioVoice.American, it))
        }
    }

    @Test fun anEnglishVoiceLeavesOtherLanguagesToThePhone() {
        listOf("fr", "de-DE", "es", "enm").forEach {
            assertFalse(it, FolioVoices.speaks(FolioVoice.British, it))
        }
    }

    @Test fun aBookThatDoesNotSayItsLanguageGetsTheChosenVoice() {
        assertTrue(FolioVoices.speaks(FolioVoice.American, null))
        assertTrue(FolioVoices.speaks(FolioVoice.American, ""))
    }

    @Test fun voiceIdsAreUniqueAndFoundAgain() {
        assertEquals(FolioVoice.entries.size, FolioVoice.entries.map { it.id }.toSet().size)
        FolioVoice.entries.forEach { assertEquals(it, FolioVoice.byId(it.id)) }
        assertNull(FolioVoice.byId("en_US-gone-medium"))
        assertNull(FolioVoice.byId(null))
    }

    @Test fun everyDownloadHasASizeAndAWholeChecksum() {
        val hex = Regex("[0-9a-f]{64}")
        FolioVoice.entries.forEach {
            assertTrue(it.id, it.bytes > 1_000_000)
            assertTrue(it.id, hex.matches(it.sha256))
        }
        assertTrue(hex.matches(EspeakData.SHA256))
    }

    @Test fun aZipUnpacksIntoItsFolders() {
        val target = tempFolder()
        FolioVoices.unzip(zip("phontab" to "a 1", "lang/gmw/en" to "english"), target)
        assertEquals("a 1", File(target, "phontab").readText())
        assertEquals("english", File(target, "lang/gmw/en").readText())
    }

    @Test fun aZipCannotWriteOutsideItsFolder() {
        val target = File(tempFolder(), "voice")
        assertThrows(IllegalStateException::class.java) {
            FolioVoices.unzip(zip("../escaped.txt" to "no"), target)
        }
        assertFalse(File(target.parentFile, "escaped.txt").exists())
    }

    @Test fun theChecksumIsSha256InLowercaseHex() {
        val file = File(tempFolder(), "abc.txt").apply { writeText("abc") }
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", FolioVoices.sha256(file))
    }

    @Test fun newerSpeechSettingsWinAndMissingOnesAreKept() {
        val base = PiperTtsPreferences(language = Language("en"), speed = 1.0)
        assertEquals(PiperTtsPreferences(Language("en"), 1.5), base + PiperTtsPreferences(speed = 1.5))
        assertEquals(base, base + PiperTtsPreferences())
    }
}
