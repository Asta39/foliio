package app.folio.reader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LookUpTermTest {
    @Test fun punctuationAndQuotesAreTrimmed() {
        assertEquals("lantern", lookUpTerm("lantern,"))
        assertEquals("Home", lookUpTerm("“Home”"))
        assertEquals("harbour", lookUpTerm(" harbour. "))
    }

    @Test fun possessivesAreDropped() {
        assertEquals("keeper", lookUpTerm("keeper’s"))
        assertEquals("keeper", lookUpTerm("keeper's"))
    }

    @Test fun shortPhrasesStayWhole() {
        assertEquals("in spite of", lookUpTerm("in  spite\nof"))
    }

    @Test fun longPassagesAreNotLookedUp() {
        assertNull(lookUpTerm("every evening the keeper climbed"))
        assertNull(lookUpTerm("  "))
        assertNull(lookUpTerm("—"))
    }

    @Test fun cleanupRemovesEmptyLabelsAndSpaces() {
        assertEquals("A smaller cupola.", cleanDefinition(" ( )  A smaller\n cupola. "))
    }
}
