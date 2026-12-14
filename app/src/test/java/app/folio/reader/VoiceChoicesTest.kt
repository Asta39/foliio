package app.folio.reader

import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VoiceChoicesTest {
    private val us = Locale.US
    private val gb = Locale.UK
    private fun v(name: String, locale: Locale, net: Boolean = false, installed: Boolean = true) = VoiceInfo(name, locale, net, installed)

    private val voices = listOf(
        v("en-us-x-iol-local", us), v("en-us-x-iol-network", us, net = true),
        v("en-us-x-tpd-network", us, net = true),
        v("en-gb-x-gba-local", gb), v("en-gb-x-rjs-local", gb, installed = false),
        v("fr-fr-x-frc-local", Locale.FRANCE),
        v("de-de-x-deb-local", Locale.GERMANY),
    )

    @Test fun aVoiceOnThePhoneAndOnlineIsListedOnceAsTheOnPhoneOne() {
        val iol = voiceChoices(voices, "en", us).filter { it.name.startsWith("en-us-x-iol") }
        assertEquals(listOf("en-us-x-iol-local"), iol.map { it.name })
        assertFalse(iol.single().needsInternet)
    }

    @Test fun anOnlineOnlyVoiceSaysSo() {
        assertTrue(voiceChoices(voices, "en", us).single { it.name == "en-us-x-tpd-network" }.needsInternet)
    }

    @Test fun thePhonesRegionComesFirstAndVoicesAreNumberedWithinARegion() {
        val ukPhone = voiceChoices(voices, "en", gb)
        assertEquals("English (United Kingdom)", ukPhone.first().region)
        assertEquals(listOf("Voice 1", "Voice 2"), ukPhone.filter { it.region == "English (United Kingdom)" }.map { it.label })
        assertEquals("English (United States) · Voice 2", voiceChoices(voices, "en", us)[1].title)
    }

    @Test fun voicesNotDownloadedAreMarkedAndNumberedLast() {
        val gbVoices = voiceChoices(voices + v("en-gb-x-aaa-local", gb, installed = false), "en", us).filter { it.region == "English (United Kingdom)" }
        assertEquals(listOf("en-gb-x-gba-local", "en-gb-x-aaa-local", "en-gb-x-rjs-local"), gbVoices.map { it.name })
        assertEquals(listOf(true, false, false), gbVoices.map { it.installed })
    }

    @Test fun languagesPutThePhonesFirst() {
        assertEquals(listOf("en", "fr", "de"), voiceLanguages(voices, Locale.US)) // French, German
        assertEquals(listOf("fr", "de", "en"), voiceLanguages(voices, Locale.FRANCE)) // then by name in French: allemand, anglais
        assertEquals(listOf("de", "en", "fr"), voiceLanguages(voices, Locale.GERMANY)) // Englisch, Französisch
    }

    @Test fun samplesAreInTheVoicesLanguage() {
        assertEquals("This is how your books will sound.", voiceSample("en"))
        assertEquals("Svenska", voiceSample("sv").replaceFirstChar { it.uppercase() })
    }

    @Test fun scrollModeHasNarrowerMargins() {
        Margins.entries.forEach { m ->
            assertEquals(m.value, m.factor(scroll = false), 1e-9)
            assertEquals(m.value * SCROLL_MARGINS, m.factor(scroll = true), 1e-9)
        }
    }
}
